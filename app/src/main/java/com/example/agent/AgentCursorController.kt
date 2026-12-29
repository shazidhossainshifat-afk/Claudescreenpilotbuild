package com.example.agent

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import kotlin.coroutines.resume
import kotlin.math.hypot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

private const val TAG = "AgentCursor"
private const val WINDOW_DP = 96
private const val IDLE_HIDE_MS = 5000L

/**
 * A visible mouse-style cursor that travels to wherever the agent taps or swipes.
 * It is a small TYPE_ACCESSIBILITY_OVERLAY window that never takes touches, so
 * the agent's own gestures pass straight through it.
 */
class AgentCursorController(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density
    private val size = (WINDOW_DP * density).toInt()

    private var view: CursorView? = null
    private var params: WindowManager.LayoutParams? = null
    private var mover: ValueAnimator? = null
    private var x = -1f
    private var y = -1f
    private val hideLater = Runnable { hideNow() }

    /** Glides to the point and returns once the cursor has arrived. */
    suspend fun moveTo(targetX: Float, targetY: Float) = withContext(Dispatchers.Main) {
        if (!attach()) return@withContext
        val distance = hypot(targetX - x, targetY - y)
        if (distance < 2f) return@withContext
        val duration = (260L + (distance / density * 0.7f).toLong()).coerceAtMost(750L)
        suspendCancellableCoroutine { cont ->
            val animator = animate(targetX, targetY, duration, curved = true)
            animator.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (cont.isActive) cont.resume(Unit)
                }
            })
            cont.invokeOnCancellation { view?.post { animator.cancel() } }
            animator.start()
        }
    }

    /** Ripple at the current position, shown just before the real tap. */
    suspend fun click() {
        withContext(Dispatchers.Main) { view?.ripple() }
        delay(140L)
    }

    /** Follows a swipe gesture; returns immediately so the gesture runs alongside. */
    suspend fun drag(endX: Float, endY: Float, durationMs: Long) = withContext(Dispatchers.Main) {
        if (attach()) animate(endX, endY, durationMs, curved = false).start()
    }

    /** Keeps the cursor out of the screenshot that is sent to the AI. */
    suspend fun <T> hiddenDuring(block: suspend () -> T): T {
        val wasShown = withContext(Dispatchers.Main) {
            view?.let { it.alpha = 0f; true } ?: false
        }
        if (wasShown) delay(80L)
        try {
            return block()
        } finally {
            view?.post { view?.alpha = 1f }
        }
    }

    /** Must be called on the main thread. */
    fun hideNow() {
        val current = view ?: return
        current.removeCallbacks(hideLater)
        mover?.cancel()
        current.stopRipple()
        try {
            windowManager.removeView(current)
        } catch (e: Exception) {
            Log.w(TAG, "Error removing cursor", e)
        }
        view = null
        params = null
    }

    private fun animate(toX: Float, toY: Float, durationMs: Long, curved: Boolean): ValueAnimator {
        mover?.cancel()
        val fromX = x
        val fromY = y
        // A slight arc looks more like a hand than a straight line.
        val bend = if (curved) 0.12f else 0f
        val controlX = (fromX + toX) / 2f - (toY - fromY) * bend
        val controlY = (fromY + toY) / 2f + (toX - fromX) * bend
        return ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = if (curved) AccelerateDecelerateInterpolator() else LinearInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                val u = 1f - t
                place(
                    u * u * fromX + 2f * u * t * controlX + t * t * toX,
                    u * u * fromY + 2f * u * t * controlY + t * t * toY
                )
            }
            mover = this
        }
    }

    private fun place(newX: Float, newY: Float) {
        x = newX
        y = newY
        val current = view ?: return
        val layout = params ?: return
        layout.x = (newX - size / 2f).toInt()
        layout.y = (newY - size / 2f).toInt()
        try {
            windowManager.updateViewLayout(current, layout)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to move cursor", e)
        }
    }

    private fun attach(): Boolean {
        view?.let {
            it.removeCallbacks(hideLater)
            it.postDelayed(hideLater, IDLE_HIDE_MS)
            return true
        }
        val metrics = context.resources.displayMetrics
        if (x < 0f) {
            x = metrics.widthPixels / 2f
            y = metrics.heightPixels * 0.6f
        }
        val layout = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            this.x = (this@AgentCursorController.x - size / 2f).toInt()
            this.y = (this@AgentCursorController.y - size / 2f).toInt()
            // Use real screen coordinates, including the status bar and notch areas.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        return try {
            val cursor = CursorView(context)
            windowManager.addView(cursor, layout)
            cursor.postDelayed(hideLater, IDLE_HIDE_MS)
            view = cursor
            params = layout
            true
        } catch (e: Exception) {
            Log.e(TAG, "Unable to show cursor", e)
            false
        }
    }

    /** The arrow tip sits exactly at the centre of the view. */
    private class CursorView(context: Context) : View(context) {
        private val d = resources.displayMetrics.density
        private var rippleProgress = -1f
        private var rippleAnimator: ValueAnimator? = null

        private val arrow = Path().apply {
            moveTo(0f, 0f)
            lineTo(0f, 27f * d)
            lineTo(7f * d, 21f * d)
            lineTo(12f * d, 32f * d)
            lineTo(18f * d, 29f * d)
            lineTo(13f * d, 19f * d)
            lineTo(22f * d, 18f * d)
            close()
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 20f * d, 32f * d,
                Color.parseColor("#00F0D0"), Color.parseColor("#7C5CFF"),
                Shader.TileMode.CLAMP
            )
        }
        private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f * d
            strokeJoin = Paint.Join.ROUND
            color = Color.WHITE
        }
        private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#55000000")
        }
        private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                0f, 0f, 26f * d,
                Color.parseColor("#6600D4B6"), Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
        }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f * d
            color = Color.parseColor("#00D4B6")
        }

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }

        fun ripple() {
            rippleAnimator?.cancel()
            rippleAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 420L
                addUpdateListener {
                    rippleProgress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun stopRipple() {
            rippleAnimator?.cancel()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.translate(width / 2f, height / 2f)
            canvas.drawCircle(0f, 0f, 26f * d, glow)
            val p = rippleProgress
            if (p in 0f..0.99f) {
                ring.alpha = ((1f - p) * 255).toInt()
                canvas.drawCircle(0f, 0f, (8f + 36f * p) * d, ring)
            }
            // The arrow dips a little while clicking.
            val press = if (p in 0f..0.35f) 0.86f else 1f
            canvas.scale(press, press)
            canvas.save()
            canvas.translate(2f * d, 3f * d)
            canvas.drawPath(arrow, shadow)
            canvas.restore()
            canvas.drawPath(arrow, fill)
            canvas.drawPath(arrow, outline)
        }
    }
}
