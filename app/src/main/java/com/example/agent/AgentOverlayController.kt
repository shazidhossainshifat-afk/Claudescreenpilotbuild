package com.example.agent

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

private const val TAG = "AgentOverlay"

/**
 * Lightweight TYPE_ACCESSIBILITY_OVERLAY status pill shown only while ScreenPilot
 * is actively executing a task across apps, providing an instant Stop affordance
 * without requesting SYSTEM_ALERT_WINDOW.
 */
class AgentOverlayController(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootView: LinearLayout? = null
    private var statusText: TextView? = null
    private var stepText: TextView? = null
    private var onStopCallback: (() -> Unit)? = null

    fun show(status: String, stepLabel: String, onStop: () -> Unit) {
        onStopCallback = onStop
        try {
            if (rootView == null) {
                buildAndAttachView()
            }
            statusText?.text = status
            stepText?.text = stepLabel
        } catch (e: Exception) {
            Log.e(TAG, "Unable to show accessibility overlay pill", e)
        }
    }

    fun update(status: String, stepLabel: String) {
        statusText?.text = status
        stepText?.text = stepLabel
    }

    fun hide() {
        val view = rootView ?: return
        try {
            windowManager.removeView(view)
        } catch (e: Exception) {
            Log.w(TAG, "Error removing overlay pill", e)
        } finally {
            rootView = null
            statusText = null
            stepText = null
            onStopCallback = null
        }
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        context.resources.displayMetrics
    ).toInt()

    private fun buildAndAttachView() {
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(28).toFloat()
                setColor(Color.parseColor("#E6101624"))
                setStroke(dp(1), Color.parseColor("#8000D4B6"))
            }
            elevation = dp(10).toFloat()
        }

        val dot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#00D4B6"))
            }
        }
        container.addView(dot, LinearLayout.LayoutParams(dp(8), dp(8)).apply {
            marginEnd = dp(10)
        })

        val textColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        val title = TextView(context).apply {
            setTextColor(Color.parseColor("#F0F5FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
        }
        val subtitle = TextView(context).apply {
            setTextColor(Color.parseColor("#98A7C2"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 1
        }
        textColumn.addView(title)
        textColumn.addView(subtitle)

        container.addView(textColumn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            marginEnd = dp(12)
        })

        val stopBtn = TextView(context).apply {
            text = "STOP"
            setTextColor(Color.parseColor("#FFF0F3"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            minWidth = dp(48)
            minHeight = dp(48)
            setPadding(dp(12), 0, dp(12), 0)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20).toFloat()
                setColor(Color.parseColor("#CCFF5C77"))
            }
            contentDescription = "Stop ScreenPilot AI Agent"
            setOnClickListener {
                onStopCallback?.invoke()
            }
        }
        container.addView(stopBtn)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(44)
        }

        windowManager.addView(container, params)
        rootView = container
        statusText = title
        stepText = subtitle
    }
}
