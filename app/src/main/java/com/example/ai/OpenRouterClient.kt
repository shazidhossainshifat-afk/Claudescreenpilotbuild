package com.example.ai

import android.util.Base64
import android.util.Log
import com.example.agent.OPENROUTER_DEFAULT_MODEL_ID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

private const val TAG = "OpenRouterClient"
private const val OPENROUTER_BASE_URL = "https://openrouter.ai/api/v1"
private const val CONNECT_TIMEOUT_MS = 15_000
private const val READ_TIMEOUT_MS = 75_000

open class OpenRouterApiException(
    message: String,
    val statusCode: Int = 0,
    val isInvalidKey: Boolean = false
) : Exception(message)

data class OpenRouterGenerationResult(
    val jsonText: String,
    val modelId: String
)

/**
 * Calls OpenRouter's OpenAI-compatible Chat Completions API using the user's own
 * OpenRouter API key (stored locally on device) and strictly targeting the single
 * default router model: openrouter/free.
 */
class OpenRouterClient {

    suspend fun verifyApiKey(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(
                OpenRouterApiException("Please enter your OpenRouter API key first.")
            )
        }

        var conn: HttpURLConnection? = null
        try {
            val url = URL("$OPENROUTER_BASE_URL/auth/key")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Authorization", "Bearer $cleanKey")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("HTTP-Referer", "https://screenpilot.app")
                setRequestProperty("X-Title", "ScreenPilot")
            }

            val code = conn.responseCode
            val body = readStream(if (code in 200..299) conn.inputStream else conn.errorStream)

            if (code !in 200..299) {
                val apiMsg = extractErrorMessage(body, "HTTP $code")
                val invalidKey = code == 401 || code == 403 ||
                    apiMsg.contains("invalid", ignoreCase = true) ||
                    apiMsg.contains("unauthorized", ignoreCase = true) ||
                    apiMsg.contains("api key", ignoreCase = true)
                return@withContext Result.failure(
                    OpenRouterApiException(
                        message = if (invalidKey) "Invalid OpenRouter API key: $apiMsg" else "Could not verify OpenRouter key ($code): $apiMsg",
                        statusCode = code,
                        isInvalidKey = invalidKey
                    )
                )
            }

            val label = runCatching {
                val data = JSONObject(body).optJSONObject("data")
                data?.optString("label", "")?.trim().orEmpty()
            }.getOrDefault("")

            val msg = if (label.isNotBlank()) {
                "Connected ($label) • $OPENROUTER_DEFAULT_MODEL_ID ready"
            } else {
                "Connected • $OPENROUTER_DEFAULT_MODEL_ID ready"
            }
            Result.success(msg)
        } catch (_: UnknownHostException) {
            Result.failure(OpenRouterApiException("No internet connection. Check your network and try again."))
        } catch (_: SocketTimeoutException) {
            Result.failure(OpenRouterApiException("Timed out connecting to OpenRouter. Try again."))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to verify OpenRouter API key", e)
            Result.failure(OpenRouterApiException(e.localizedMessage ?: "Failed to verify OpenRouter API key."))
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun generateDecisionJson(
        apiKey: String,
        systemPrompt: String,
        promptText: String,
        screenshotJpeg: ByteArray?
    ): OpenRouterGenerationResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            throw OpenRouterApiException("Please paste your OpenRouter API key in Controls.")
        }

        val hasImage = screenshotJpeg != null && screenshotJpeg.isNotEmpty()
        val attempts = buildList {
            add(true to hasImage)
            add(false to hasImage)
            if (hasImage) {
                add(false to false)
            }
        }.distinct()

        var lastError: Exception? = null
        for ((useJsonFormat, includeImage) in attempts) {
            try {
                return@withContext callChatCompletions(
                    apiKey = cleanKey,
                    systemPrompt = systemPrompt,
                    promptText = promptText,
                    screenshotJpeg = if (includeImage) screenshotJpeg else null,
                    useJsonObjectFormat = useJsonFormat
                )
            } catch (e: OpenRouterApiException) {
                if (e.isInvalidKey || e.statusCode == 402 || e.statusCode == 429) {
                    throw e
                }
                lastError = e
                val msgLower = e.message.orEmpty().lowercase()
                val canRetryVariant = e.statusCode == 400 ||
                    e.statusCode == 422 ||
                    "response_format" in msgLower ||
                    "image" in msgLower ||
                    "vision" in msgLower ||
                    "empty" in msgLower
                if (!canRetryVariant) {
                    throw e
                }
                Log.w(TAG, "OpenRouter variant failed (jsonFormat=$useJsonFormat, image=$includeImage): ${e.message}")
            }
        }

        throw lastError ?: OpenRouterApiException("OpenRouter request failed.")
    }

    private fun callChatCompletions(
        apiKey: String,
        systemPrompt: String,
        promptText: String,
        screenshotJpeg: ByteArray?,
        useJsonObjectFormat: Boolean
    ): OpenRouterGenerationResult {
        val payload = JSONObject().apply {
            put("model", OPENROUTER_DEFAULT_MODEL_ID)
            put("temperature", 0.3)
            put("max_tokens", 8192)
            if (useJsonObjectFormat) {
                put("response_format", JSONObject().put("type", "json_object"))
            }

            val messages = JSONArray()
            messages.put(
                JSONObject()
                    .put("role", "system")
                    .put("content", systemPrompt)
            )

            val userMsg = JSONObject().put("role", "user")
            if (screenshotJpeg != null && screenshotJpeg.isNotEmpty()) {
                val base64 = Base64.encodeToString(screenshotJpeg, Base64.NO_WRAP)
                val contentArray = JSONArray()
                    .put(
                        JSONObject()
                            .put("type", "text")
                            .put("text", promptText)
                    )
                    .put(
                        JSONObject()
                            .put("type", "image_url")
                            .put(
                                "image_url",
                                JSONObject().put("url", "data:image/jpeg;base64,$base64")
                            )
                    )
                userMsg.put("content", contentArray)
            } else {
                userMsg.put("content", promptText)
            }
            messages.put(userMsg)
            put("messages", messages)
        }

        var conn: HttpURLConnection? = null
        try {
            val url = URL("$OPENROUTER_BASE_URL/chat/completions")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Authorization", "Bearer $apiKey")
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("HTTP-Referer", "https://screenpilot.app")
                setRequestProperty("X-Title", "ScreenPilot")
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }

            val code = conn.responseCode
            val body = readStream(if (code in 200..299) conn.inputStream else conn.errorStream)

            if (code !in 200..299) {
                val apiMsg = extractErrorMessage(body, "HTTP $code")
                val invalidKey = code == 401 || code == 403 ||
                    apiMsg.contains("invalid api key", ignoreCase = true) ||
                    apiMsg.contains("user not found", ignoreCase = true)
                throw OpenRouterApiException(
                    message = if (invalidKey) {
                        "Invalid OpenRouter API key: $apiMsg"
                    } else if (code == 429) {
                        "OpenRouter free rate limit reached (429). Please wait a moment and try again."
                    } else {
                        "OpenRouter error ($code): $apiMsg"
                    },
                    statusCode = code,
                    isInvalidKey = invalidKey
                )
            }

            val root = JSONObject(body)
            val resolvedModel = root.optString("model", OPENROUTER_DEFAULT_MODEL_ID)
                .ifBlank { OPENROUTER_DEFAULT_MODEL_ID }
            val choices = root.optJSONArray("choices")
            val messageObj = choices?.optJSONObject(0)?.optJSONObject("message")
            val text = extractContentText(messageObj?.opt("content"))

            if (text.isBlank()) {
                throw OpenRouterApiException("OpenRouter returned an empty response.", statusCode = 500)
            }

            return OpenRouterGenerationResult(
                jsonText = text,
                modelId = if (resolvedModel == OPENROUTER_DEFAULT_MODEL_ID) {
                    OPENROUTER_DEFAULT_MODEL_ID
                } else {
                    "$OPENROUTER_DEFAULT_MODEL_ID → ${resolvedModel.substringAfterLast('/')}"
                }
            )
        } finally {
            conn?.disconnect()
        }
    }

    private fun extractContentText(rawContent: Any?): String {
        return when (rawContent) {
            is String -> rawContent.trim()
            is JSONArray -> buildString {
                for (i in 0 until rawContent.length()) {
                    val part = rawContent.optJSONObject(i) ?: continue
                    val partText = part.optString("text", "")
                    if (partText.isNotEmpty()) append(partText)
                }
            }.trim()
            else -> ""
        }
    }

    private fun readStream(stream: java.io.InputStream?): String {
        if (stream == null) return ""
        return try {
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        } catch (_: Exception) {
            ""
        }
    }

    private fun extractErrorMessage(body: String, fallback: String): String {
        return try {
            val root = JSONObject(body)
            root.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                ?: root.optString("message").takeIf { it.isNotBlank() }
                ?: fallback
        } catch (_: Exception) {
            fallback
        }
    }
}
