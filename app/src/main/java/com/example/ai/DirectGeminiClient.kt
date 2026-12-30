package com.example.ai

import android.util.Base64
import android.util.Log
import com.example.agent.DiscoveredGeminiModel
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
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "DirectGeminiClient"
private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
private const val CONNECT_TIMEOUT_MS = 15_000
private const val READ_TIMEOUT_MS = 75_000

private val EXCLUDED_MODEL_TOKENS = listOf(
    "tts", "image", "imagen", "veo", "embedding", "aqa",
    "robotics", "computer-use", "live", "native-audio", "audio",
    "deep-research", "bisheng", "lyria", "learnlm", "medgemma"
)

data class DirectGenerationResult(
    val jsonText: String,
    val modelId: String,
    val switchedFromModelId: String? = null
)

data class DiscoveredModelCatalog(
    val agentModels: List<DiscoveredGeminiModel>,
    val ttsModelIds: List<String>
)

open class DirectGeminiApiException(
    message: String,
    val statusCode: Int = 0,
    val isInvalidKey: Boolean = false
) : Exception(message)

/**
 * Calls the official Gemini REST API directly using the end user's own API key
 * (entered at runtime in Controls and stored locally on device). Avoids Firebase
 * App Check restrictions on standalone sideloaded APKs and supports live model
 * discovery plus automatic quota/rate-limit rotation across free Gemini models.
 */
class DirectGeminiClient {

    private val modelCooldownsMs = ConcurrentHashMap<String, Long>()

    fun getCooldownRemainingSeconds(modelId: String): Long {
        val until = modelCooldownsMs[modelId] ?: return 0L
        val remaining = until - System.currentTimeMillis()
        if (remaining <= 0L) {
            modelCooldownsMs.remove(modelId)
            return 0L
        }
        return (remaining + 999L) / 1000L
    }

    fun getActiveCooldowns(): Set<String> {
        val now = System.currentTimeMillis()
        val active = mutableSetOf<String>()
        modelCooldownsMs.entries.removeIf { it.value <= now }
        active.addAll(modelCooldownsMs.keys)
        return active
    }

    fun clearCooldowns() {
        modelCooldownsMs.clear()
    }

    suspend fun fetchFreeModels(apiKey: String): Result<List<DiscoveredGeminiModel>> =
        fetchModelCatalog(apiKey).map { it.agentModels }

    suspend fun fetchModelCatalog(apiKey: String): Result<DiscoveredModelCatalog> =
        withContext(Dispatchers.IO) {
            val cleanKey = apiKey.trim()
            if (cleanKey.isEmpty()) {
                return@withContext Result.failure(
                    DirectGeminiApiException("Please enter your Gemini API key first.")
                )
            }

            var conn: HttpURLConnection? = null
            try {
                val url = URL("$BASE_URL/models?pageSize=100")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("x-goog-api-key", cleanKey)
                    setRequestProperty("Accept", "application/json")
                }

                val code = conn.responseCode
                val body = readStream(if (code in 200..299) conn.inputStream else conn.errorStream)

                if (code !in 200..299) {
                    val apiMsg = extractErrorMessage(body, "HTTP $code")
                    val invalidKey = code == 400 || code == 401 || code == 403 ||
                        apiMsg.contains("API_KEY_INVALID", ignoreCase = true) ||
                        apiMsg.contains("API key", ignoreCase = true)
                    return@withContext Result.failure(
                        DirectGeminiApiException(
                            message = if (invalidKey) "Invalid Gemini API key: $apiMsg" else "Could not load models ($code): $apiMsg",
                            statusCode = code,
                            isInvalidKey = invalidKey
                        )
                    )
                }

                val root = JSONObject(body)
                val modelsArray = root.optJSONArray("models") ?: JSONArray()
                val discoveredAgent = mutableListOf<DiscoveredGeminiModel>()
                val discoveredTts = mutableListOf<String>()

                for (i in 0 until modelsArray.length()) {
                    val obj = modelsArray.optJSONObject(i) ?: continue
                    val rawName = obj.optString("name", "")
                    val modelId = rawName.removePrefix("models/").trim()

                    if (isSuitableTtsModel(modelId, obj)) {
                        discoveredTts.add(modelId)
                        continue
                    }

                    if (!isSuitableAgentModel(modelId, obj)) continue

                    val displayName = obj.optString("displayName", modelId).trim()
                    val description = obj.optString("description", "").trim()
                    val inputLimit = obj.optInt("inputTokenLimit", 0)
                    val tierHint = when {
                        modelId.contains("flash-lite", ignoreCase = true) -> "Fast • Free tier"
                        modelId.contains("flash", ignoreCase = true) -> "Balanced • Free tier"
                        modelId.contains("hydrogen", ignoreCase = true) -> "Smart • Free tier"
                        modelId.contains("pro", ignoreCase = true) -> "High quality"
                        else -> "Compatible"
                    }

                    discoveredAgent.add(
                        DiscoveredGeminiModel(
                            id = modelId,
                            displayName = displayName.ifBlank { modelId },
                            description = description.take(120),
                            tierHint = tierHint,
                            inputTokenLimit = inputLimit
                        )
                    )
                }

                val sortedAgent = discoveredAgent
                    .distinctBy { it.id }
                    .sortedWith(compareBy({ modelPriority(it.id) }, { it.id }))

                val sortedTts = discoveredTts
                    .distinct()
                    .sortedWith(compareBy({ ttsModelPriority(it) }, { it }))

                if (sortedAgent.isEmpty()) {
                    Result.failure(
                        DirectGeminiApiException("No compatible Gemini generateContent models were returned for this API key.")
                    )
                } else {
                    Result.success(
                        DiscoveredModelCatalog(
                            agentModels = sortedAgent,
                            ttsModelIds = sortedTts
                        )
                    )
                }
            } catch (e: UnknownHostException) {
                Result.failure(DirectGeminiApiException("No internet connection. Check your network and try again."))
            } catch (e: SocketTimeoutException) {
                Result.failure(DirectGeminiApiException("Timed out connecting to Gemini API. Try again."))
            } catch (e: Exception) {
                Log.e(TAG, "Failed to fetch Gemini models", e)
                Result.failure(DirectGeminiApiException(e.localizedMessage ?: "Failed to load Gemini models."))
            } finally {
                conn?.disconnect()
            }
        }

    suspend fun generateDecisionJson(
        apiKey: String,
        preferredModelId: String,
        availableModels: List<DiscoveredGeminiModel>,
        autoRotate: Boolean,
        systemPrompt: String,
        promptText: String,
        screenshotJpeg: ByteArray?,
        onModelSwitched: (newModelId: String, reason: String) -> Unit = { _, _ -> }
    ): DirectGenerationResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val orderedCandidates = buildCandidateQueue(preferredModelId, availableModels, autoRotate)
        if (orderedCandidates.isEmpty()) {
            throw DirectGeminiApiException("No Gemini model selected. Open Controls and tap Load Free Models.")
        }

        val now = System.currentTimeMillis()
        val activeQueue = orderedCandidates.filter { (modelCooldownsMs[it] ?: 0L) <= now }
            .ifEmpty {
                // Every model is temporarily cooling down; try the one whose cooldown expires soonest.
                orderedCandidates.sortedBy { modelCooldownsMs[it] ?: 0L }
            }

        val initialPreferred = activeQueue.first()
        var lastError: Exception? = null
        var attemptedAnySwitch = false

        for (index in activeQueue.indices) {
            val modelId = activeQueue[index]
            try {
                val jsonText = callGenerateContent(
                    apiKey = cleanKey,
                    modelId = modelId,
                    systemPrompt = systemPrompt,
                    promptText = promptText,
                    screenshotJpeg = screenshotJpeg,
                    useResponseSchema = true
                )
                return@withContext DirectGenerationResult(
                    jsonText = jsonText,
                    modelId = modelId,
                    switchedFromModelId = if (modelId != preferredModelId && preferredModelId.isNotBlank()) {
                        preferredModelId
                    } else if (attemptedAnySwitch && modelId != initialPreferred) {
                        initialPreferred
                    } else {
                        null
                    }
                )
            } catch (e: DirectGeminiApiException) {
                if (e.isInvalidKey) {
                    throw e
                }
                lastError = e
                val shouldRotate = autoRotate && (
                    e.statusCode == 429 ||
                        e.statusCode == 503 ||
                        e.statusCode == 504 ||
                        e.statusCode == 404 ||
                        e.statusCode == 500 ||
                        e.message.orEmpty().contains("quota", ignoreCase = true) ||
                        e.message.orEmpty().contains("rate limit", ignoreCase = true) ||
                        e.message.orEmpty().contains("resource_exhausted", ignoreCase = true) ||
                        e.message.orEmpty().contains("overloaded", ignoreCase = true)
                    )

                if (shouldRotate && index < activeQueue.lastIndex) {
                    val cooldownMs = when {
                        e.statusCode == 404 -> 60 * 60_000L // 1 hour if model unavailable
                        e.statusCode == 429 -> if (e.message.orEmpty().contains("day", ignoreCase = true)) 15 * 60_000L else 60_000L
                        else -> 30_000L
                    }
                    modelCooldownsMs[modelId] = System.currentTimeMillis() + cooldownMs
                    val nextModelId = activeQueue[index + 1]
                    attemptedAnySwitch = true
                    val reason = when (e.statusCode) {
                        429 -> "Limit reached"
                        503, 504 -> "Overloaded"
                        404 -> "Unavailable"
                        else -> "Error ${e.statusCode}"
                    }
                    Log.w(TAG, "$modelId ($reason) -> switching automatically to $nextModelId")
                    onModelSwitched(nextModelId, reason)
                    continue
                }
                throw e
            } catch (e: SocketTimeoutException) {
                lastError = e
                if (autoRotate && index < activeQueue.lastIndex) {
                    modelCooldownsMs[modelId] = System.currentTimeMillis() + 25_000L
                    val nextModelId = activeQueue[index + 1]
                    attemptedAnySwitch = true
                    Log.w(TAG, "$modelId timed out -> switching to $nextModelId")
                    onModelSwitched(nextModelId, "Timed out")
                    continue
                }
                throw DirectGeminiApiException("Request timed out while contacting Gemini ($modelId).")
            } catch (e: UnknownHostException) {
                throw DirectGeminiApiException("No internet connection. Check your network and retry.")
            }
        }

        throw lastError ?: DirectGeminiApiException("All free Gemini models are currently unavailable. Please wait a minute and retry.")
    }

    private fun buildCandidateQueue(
        preferredModelId: String,
        availableModels: List<DiscoveredGeminiModel>,
        autoRotate: Boolean
    ): List<String> {
        val allIds = availableModels.map { it.id }.ifEmpty {
            listOf("gemini-2.5-flash-lite", "gemini-2.5-flash", "gemini-2.0-flash")
        }
        val cleanPref = preferredModelId.trim()
        if (!autoRotate) {
            return listOf(cleanPref.ifBlank { allIds.first() })
        }
        return buildList {
            if (cleanPref.isNotBlank()) add(cleanPref)
            allIds.forEach { if (it !in this) add(it) }
        }
    }

    private fun callGenerateContent(
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        promptText: String,
        screenshotJpeg: ByteArray?,
        useResponseSchema: Boolean
    ): String {
        val parts = JSONArray().apply {
            if (screenshotJpeg != null && screenshotJpeg.isNotEmpty()) {
                put(
                    JSONObject().put(
                        "inlineData",
                        JSONObject()
                            .put("mimeType", "image/jpeg")
                            .put("data", Base64.encodeToString(screenshotJpeg, Base64.NO_WRAP))
                    )
                )
            }
            put(JSONObject().put("text", promptText))
        }

        val genConfig = JSONObject().apply {
            put("responseMimeType", "application/json")
            put("temperature", 0.2)
            put("maxOutputTokens", 16384)
            if (useResponseSchema) {
                put("responseSchema", buildActionJsonSchema())
            }
        }

        val payload = JSONObject().apply {
            put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemPrompt))
                )
            )
            put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", parts)
                )
            )
            put("generationConfig", genConfig)
        }

        var conn: HttpURLConnection? = null
        try {
            val url = URL("$BASE_URL/models/$modelId:generateContent")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("x-goog-api-key", apiKey)
                setRequestProperty("Accept", "application/json")
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }

            val code = conn.responseCode
            val body = readStream(if (code in 200..299) conn.inputStream else conn.errorStream)

            if (code !in 200..299) {
                val apiMsg = extractErrorMessage(body, "HTTP $code")
                // Some models reject strict JSON schema fields; retry once with JSON MIME type only.
                if (code == 400 && useResponseSchema && (
                        apiMsg.contains("schema", ignoreCase = true) ||
                            apiMsg.contains("response_schema", ignoreCase = true) ||
                            apiMsg.contains("unsupported", ignoreCase = true)
                        )
                ) {
                    return callGenerateContent(
                        apiKey = apiKey,
                        modelId = modelId,
                        systemPrompt = systemPrompt,
                        promptText = promptText,
                        screenshotJpeg = screenshotJpeg,
                        useResponseSchema = false
                    )
                }

                val invalidKey = code == 401 || (code == 400 && apiMsg.contains("API_KEY_INVALID", ignoreCase = true)) ||
                    (code == 403 && apiMsg.contains("API key", ignoreCase = true))
                throw DirectGeminiApiException(
                    message = if (invalidKey) "Invalid Gemini API key: $apiMsg" else "$modelId error ($code): $apiMsg",
                    statusCode = code,
                    isInvalidKey = invalidKey
                )
            }

            val root = JSONObject(body)
            val candidates = root.optJSONArray("candidates") ?: throw DirectGeminiApiException(
                "Gemini returned no candidates ($modelId).",
                statusCode = code
            )
            if (candidates.length() == 0) {
                throw DirectGeminiApiException("Gemini returned an empty response ($modelId).", statusCode = code)
            }
            val contentParts = candidates.getJSONObject(0)
                .optJSONObject("content")
                ?.optJSONArray("parts")
                ?: throw DirectGeminiApiException("Gemini returned no content parts ($modelId).", statusCode = code)

            val textBuilder = StringBuilder()
            for (i in 0 until contentParts.length()) {
                val p = contentParts.optJSONObject(i) ?: continue
                if (p.optBoolean("thought", false)) continue
                val t = p.optString("text", "")
                if (t.isNotEmpty()) textBuilder.append(t)
            }

            val text = textBuilder.toString().trim()
            if (text.isEmpty()) {
                throw DirectGeminiApiException("Gemini returned blank JSON ($modelId).", statusCode = code)
            }
            return text
        } finally {
            conn?.disconnect()
        }
    }

    private fun buildActionJsonSchema(): JSONObject = JSONObject().apply {
        put("type", "OBJECT")
        put(
            "properties",
            JSONObject()
                .put("thought", JSONObject().put("type", "STRING"))
                .put(
                    "action",
                    JSONObject()
                        .put("type", "STRING")
                        .put(
                            "enum",
                            JSONArray(
                                listOf(
                                    "tap", "type_text", "scroll", "swipe",
                                    "global", "launch_app", "file", "wait", "ask_user", "done"
                                )
                            )
                        )
                )
                .put("targetId", JSONObject().put("type", "INTEGER"))
                .put("x", JSONObject().put("type", "INTEGER"))
                .put("y", JSONObject().put("type", "INTEGER"))
                .put("startX", JSONObject().put("type", "INTEGER"))
                .put("startY", JSONObject().put("type", "INTEGER"))
                .put("endX", JSONObject().put("type", "INTEGER"))
                .put("endY", JSONObject().put("type", "INTEGER"))
                .put("text", JSONObject().put("type", "STRING"))
                .put("pressEnter", JSONObject().put("type", "BOOLEAN"))
                .put(
                    "direction",
                    JSONObject()
                        .put("type", "STRING")
                        .put("enum", JSONArray(listOf("up", "down", "left", "right")))
                )
                .put(
                    "globalAction",
                    JSONObject()
                        .put("type", "STRING")
                        .put("enum", JSONArray(listOf("home", "back", "recents", "notifications", "quick_settings")))
                )
                .put("appName", JSONObject().put("type", "STRING"))
                .put(
                    "fileOp",
                    JSONObject()
                        .put("type", "STRING")
                        .put("enum", JSONArray(listOf("list", "read", "write", "append", "mkdir", "copy", "move", "delete")))
                )
                .put("path", JSONObject().put("type", "STRING"))
                .put("destPath", JSONObject().put("type", "STRING"))
                .put("label", JSONObject().put("type", "STRING"))
                .put("question", JSONObject().put("type", "STRING"))
                .put("summary", JSONObject().put("type", "STRING"))
                .put("reply", JSONObject().put("type", "STRING"))
                .put(
                    "mood",
                    JSONObject()
                        .put("type", "STRING")
                        .put("enum", JSONArray(listOf("happy", "excited", "listening", "proud")))
                )
                .put("isSensitive", JSONObject().put("type", "BOOLEAN"))
        )
        put("required", JSONArray(listOf("thought", "action")))
    }

    private fun isSuitableAgentModel(modelId: String, obj: JSONObject): Boolean {
        val lower = modelId.lowercase()
        if (!lower.startsWith("gemini")) return false
        if (EXCLUDED_MODEL_TOKENS.any { it in lower }) return false
        val methods = obj.optJSONArray("supportedGenerationMethods") ?: return false
        for (i in 0 until methods.length()) {
            if (methods.optString(i) == "generateContent") return true
        }
        return false
    }

    private fun isSuitableTtsModel(modelId: String, obj: JSONObject): Boolean {
        val lower = modelId.lowercase()
        if (!lower.startsWith("gemini")) return false
        if ("tts" !in lower) return false
        val methods = obj.optJSONArray("supportedGenerationMethods") ?: return false
        for (i in 0 until methods.length()) {
            if (methods.optString(i) == "generateContent") return true
        }
        return false
    }

    private fun ttsModelPriority(modelId: String): Int {
        val lower = modelId.lowercase()
        return when {
            lower == "gemini-3.8-flash-lite-tts" -> 0
            "flash-lite" in lower && "tts" in lower -> 1
            lower == "gemini-3.8-flash-tts" -> 2
            "3.8" in lower && "flash" in lower -> 3
            "3.1" in lower && "flash" in lower -> 4
            "2.5" in lower && "flash" in lower -> 5
            "flash" in lower -> 6
            "pro" in lower -> 8
            else -> 10
        }
    }

    private fun modelPriority(modelId: String): Int {
        val lower = modelId.lowercase()
        return when {
            "hydrogen" in lower -> 0
            "3.5-flash-lite" in lower -> 1
            "flash-lite" in lower -> 2
            "3.8-flash" in lower || "3.0-flash" in lower -> 3
            "2.5-flash" in lower -> 4
            "flash" in lower -> 5
            "2.5-pro" in lower -> 7
            "pro" in lower -> 8
            else -> 10
        }
    }

    private fun readStream(stream: java.io.InputStream?): String {
        if (stream == null) return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }

    private fun extractErrorMessage(body: String, fallback: String): String {
        return try {
            val errObj = JSONObject(body).optJSONObject("error")
            errObj?.optString("message", fallback)?.ifBlank { fallback } ?: fallback
        } catch (_: Exception) {
            body.take(180).ifBlank { fallback }
        }
    }
}
