package com.example.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.example.agent.AgentAction
import com.example.agent.AgentStepLog
import com.example.agent.AssistantMood
import com.example.agent.PlannerDecision
import com.example.agent.ScreenSnapshot
import com.example.agent.SystemGlobalAction
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

private const val LOCAL_URL = "http://127.0.0.1:$LOCAL_PORT/v1/chat/completions"
private const val MODEL_LABEL = "GUI-Owl 1.5 2B (offline)"
private const val MAX_STEPS = 15
private const val IMAGE_LONG_SIDE = 896

class LocalModelException(message: String) : Exception(message)

/** Asks the llama.cpp server on this phone for the next step. */
class LocalAgentPlanner {

    fun decide(goal: String, snapshot: ScreenSnapshot, history: List<AgentStepLog>): PlannerDecision {
        if (history.size >= MAX_STEPS) {
            return done("I stopped after $MAX_STEPS steps without finishing the task.")
        }
        val last = history.takeLast(3)
        if (last.size == 3 && last.map { it.actionLabel }.distinct().size == 1) {
            return done("I am stuck repeating the same step, so I stopped.")
        }
        val jpeg = snapshot.screenshotJpeg
            ?: throw LocalModelException("Offline mode needs a screenshot. Android 11 or newer is required.")

        val prompt = buildString {
            appendLine("Task: $goal")
            if (history.isNotEmpty()) {
                appendLine("Actions already done:")
                history.takeLast(6).forEach {
                    appendLine("- ${it.actionLabel}: ${if (it.success) "done" else "failed, " + it.resultMessage}")
                }
            }
            append("The screenshot shows the phone now. Give the next action.")
        }

        LocalModel.ensureRunning()
        val reply = complete(prompt, jpeg)
        val call = GuiOwlProtocol.parse(reply)
        if (call == null) {
            if (history.lastOrNull()?.actionType == "unparsed") {
                return done(reply.trim().take(300).ifBlank { "The offline model did not give a usable step." })
            }
            return decision("", AgentAction.Wait(label = "Unreadable answer, trying again"), "unparsed")
        }

        fun px(v: Int) = v * snapshot.width / 1000
        fun py(v: Int) = v * snapshot.height / 1000

        return when (call.action) {
            "click", "tap", "left_click", "long_press" -> {
                val x = px(call.x ?: return retry(call.thought))
                val y = py(call.y ?: return retry(call.thought))
                // The smallest element under the finger tells what is really being tapped.
                val hits = snapshot.elements
                    .filter { x in it.left..it.right && y in it.top..it.bottom }
                    .sortedBy { (it.right - it.left).toLong() * (it.bottom - it.top) }
                val node = hits.firstOrNull { it.text.isNotBlank() || it.contentDesc.isNotBlank() }
                    ?: hits.firstOrNull()
                val name = node?.bestLabel?.take(40) ?: "($x, $y)"
                val sensitive = node != null &&
                    GuiOwlProtocol.needsApproval("${node.text} ${node.contentDesc} ${node.viewIdHint}")
                decision(call.thought, AgentAction.Tap(x = x, y = y, label = "Tap $name"), "tap", sensitive)
            }

            "swipe" -> {
                val sx = px(call.x ?: 500)
                val sy = py(call.y ?: 720)
                val ex = px(call.x2 ?: 500)
                val ey = py(call.y2 ?: 300)
                decision(call.thought, AgentAction.Swipe(sx, sy, ex, ey, label = "Swipe"), "swipe")
            }

            "type" -> decision(
                call.thought,
                AgentAction.TypeText(text = call.text, label = "Type \"${call.text.take(28)}\""),
                "type_text"
            )

            "open", "open_app" -> decision(
                call.thought,
                AgentAction.LaunchApp(appName = call.app.ifBlank { call.text }),
                "launch_app"
            )

            "key" -> when (call.key) {
                "home" -> decision(call.thought, AgentAction.Global(SystemGlobalAction.HOME, "Press home"), "global")
                "back" -> decision(call.thought, AgentAction.Global(SystemGlobalAction.BACK, "Press back"), "global")
                else -> retry(call.thought)
            }

            "wait" -> decision(call.thought, AgentAction.Wait(), "wait")

            "answer", "terminate" -> done(call.text.ifBlank { call.thought.ifBlank { "Done." } })

            else -> retry(call.thought)
        }
    }

    private fun retry(thought: String) =
        decision(thought, AgentAction.Wait(label = "Unsupported step, trying again"), "unparsed")

    private fun done(message: String) =
        decision(message, AgentAction.Done(summary = message), "done", reply = message)

    private fun decision(
        thought: String,
        action: AgentAction,
        type: String,
        sensitive: Boolean = false,
        reply: String = ""
    ) = PlannerDecision(
        thought = thought.ifBlank { action.label },
        action = action,
        isSensitive = sensitive,
        modelUsed = MODEL_LABEL,
        rawActionType = type,
        reply = reply,
        mood = AssistantMood.HAPPY
    )

    private fun complete(prompt: String, jpeg: ByteArray): String {
        val image = "data:image/jpeg;base64," + Base64.encodeToString(shrink(jpeg), Base64.NO_WRAP)
        val content = JSONArray()
            .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", image)))
            .put(JSONObject().put("type", "text").put("text", prompt))
        val payload = JSONObject()
            .put("temperature", 0.0)
            .put("max_tokens", 256)
            .put("cache_prompt", true)
            .put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", GuiOwlProtocol.SYSTEM_PROMPT))
                    .put(JSONObject().put("role", "user").put("content", content))
            )

        val conn = URL(LOCAL_URL).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 5_000
            // A slow phone can need several minutes for one screen.
            conn.readTimeout = 600_000
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(payload.toString().toByteArray()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw LocalModelException("Offline model error $code: ${body.take(160)}")
            }
            return JSONObject(body).getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").optString("content")
        } catch (_: ConnectException) {
            throw LocalModelException("The offline model stopped, probably because the phone ran low on memory. Try again.")
        } catch (_: SocketTimeoutException) {
            throw LocalModelException("The offline model took too long to answer.")
        } finally {
            conn.disconnect()
        }
    }

    /** Fewer pixels means fewer image tokens, which matters a lot on a slow CPU. */
    private fun shrink(jpeg: ByteArray): ByteArray {
        val source = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return jpeg
        val longSide = maxOf(source.width, source.height)
        if (longSide <= IMAGE_LONG_SIDE) return jpeg
        val scale = IMAGE_LONG_SIDE.toFloat() / longSide
        val small = Bitmap.createScaledBitmap(
            source, (source.width * scale).toInt(), (source.height * scale).toInt(), true
        )
        val out = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 80, out)
        return out.toByteArray()
    }
}
