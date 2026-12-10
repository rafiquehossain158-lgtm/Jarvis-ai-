package com.example.ai

import android.util.Log
import com.example.data.db.ChatMessageEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Streams Gemini replies straight from the Gemini API using the user's own API keys
 * (saved in Settings). It rotates through every saved key and a few free models, so when
 * one key or model hits its quota the next one is used automatically.
 */
object ApiKeyGeminiStream {

    private const val TAG = "ApiKeyGeminiStream"

    // Known-good model first (the one the app already used), then whatever else this key can use.
    private val preferredModels = listOf("gemini-3.5-flash-lite")
    private val fallbackModels = listOf("gemini-2.5-flash-lite", "gemini-2.5-flash")
    private val skipWords = listOf(
        "image", "tts", "live", "audio", "native", "robotics", "computer", "embedding", "exp", "vision"
    )
    private val modelCache = HashMap<String, List<String>>()

    // If the Google Search tool is refused (e.g. no free search quota), skip it for a while.
    @Volatile private var searchBlockedUntil = 0L

    private class AttemptFailure(val code: Int, message: String) : Exception(message)

    fun stream(
        rawKeys: String,
        systemInstruction: String,
        history: List<ChatMessageEntity>,
        userPrompt: String
    ): Flow<AiStreamEvent> = flow {
        // FINAL BILLING SAFETY: Gemini cloud is fully blocked (see PaidApiGuard).
        PaidApiGuard.geminiCloudBlockReason(preferredModels.first())?.let { throw IllegalStateException(it) }
        val keys = rawKeys
            .split(",", "\n", ";")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (keys.isEmpty()) {
            throw IllegalStateException("No Gemini API key saved.")
        }

        val contents = buildContents(history, userPrompt)
        var lastError = "unknown error"
        val failures = ArrayList<String>()

        for (key in keys) {
            var keyInvalid = false
            val models = candidateModels(key)
            for (model in models) {
                if (keyInvalid) break
                val attempts = if (System.currentTimeMillis() < searchBlockedUntil) {
                    listOf(false)
                } else {
                    listOf(true, false)
                }
                for (useSearch in attempts) {
                    val accumulated = StringBuilder()
                    try {
                        streamOnce(key, model, systemInstruction, contents, useSearch) { piece ->
                            accumulated.append(piece)
                            val display = CommandParser
                                .parseGeminiActionDirective(accumulated.toString())
                                .cleanText
                            emit(AiStreamEvent.Chunk(display))
                        }
                        val raw = accumulated.toString().trim()
                        if (raw.isNotEmpty()) {
                            emit(
                                AiStreamEvent.Completed(
                                    CommandParser.guardAiAction(
                                        userPrompt,
                                        CommandParser.parseGeminiActionDirective(raw)
                                    )
                                )
                            )
                            return@flow
                        }
                        lastError = "empty response from $model"
                        break
                    } catch (e: AttemptFailure) {
                        Log.w(TAG, "Gemini attempt failed (model=$model, search=$useSearch): ${e.message}")
                        lastError = e.message ?: "HTTP ${e.code}"
                        failures.add("$model: HTTP ${e.code}")
                        val invalid = (e.code == 401 || e.code == 403 ||
                            (e.message ?: "").contains("API_KEY_INVALID"))
                        if (useSearch && !invalid) {
                            // The search tool may be refused (no search quota / unsupported):
                            // retry the same model without it and pause search for a while.
                            searchBlockedUntil = System.currentTimeMillis() + 10 * 60 * 1000L
                            continue
                        }
                        if (invalid) keyInvalid = true
                        break
                    } catch (e: IOException) {
                        // Network problem: no point trying every other key and model.
                        throw e
                    }
                }
            }
        }

        throw IllegalStateException(
            "All saved Gemini API keys failed. Tried: " + failures.distinct().joinToString(", ").take(240) +
                ". Last error: " + lastError.take(160)
        )
    }.flowOn(Dispatchers.IO)

    private fun candidateModels(key: String): List<String> {
        modelCache[key]?.let { return it }
        val found = ArrayList<String>()
        var conn: HttpURLConnection? = null
        try {
            conn = URL("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200")
                .openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("x-goog-api-key", key)
            if (conn.responseCode == 200) {
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val arr = JSONObject(body).optJSONArray("models")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val m = arr.optJSONObject(i) ?: continue
                        val name = m.optString("name").removePrefix("models/")
                        val lower = name.lowercase()
                        val methods = m.optJSONArray("supportedGenerationMethods")
                        var canGenerate = false
                        if (methods != null) {
                            for (j in 0 until methods.length()) {
                                if (methods.optString(j) == "generateContent") canGenerate = true
                            }
                        }
                        if (canGenerate && lower.startsWith("gemini") && lower.contains("flash") &&
                            skipWords.none { lower.contains(it) } &&
                            PaidApiGuard.isFreeEligibleGeminiTextModel(name)
                        ) {
                            found.add(name)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not list Gemini models: ${e.message}")
        } finally {
            conn?.disconnect()
        }
        // Newest first; "flash-lite" models first because they have the roomiest free quota.
        val sorted = found.sortedDescending()
        val lite = sorted.filter { it.contains("lite") }
        val others = sorted.filter { !it.contains("lite") }
        val result = (preferredModels + lite.take(2) + others.take(2) + fallbackModels).distinct()
        modelCache[key] = result
        return result
    }

    private fun buildContents(history: List<ChatMessageEntity>, userPrompt: String): JSONArray {
        val arr = JSONArray()
        history
            .filter { !it.isError && it.content.isNotBlank() }
            .takeLast(10)
            .forEach { msg ->
                val role = if (msg.role == "user") "user" else "model"
                arr.put(
                    JSONObject()
                        .put("role", role)
                        .put("parts", JSONArray().put(JSONObject().put("text", msg.content)))
                )
            }
        arr.put(
            JSONObject()
                .put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))
        )
        return arr
    }

    private suspend fun streamOnce(
        key: String,
        model: String,
        systemInstruction: String,
        contents: JSONArray,
        useSearch: Boolean,
        onText: suspend (String) -> Unit
    ) {
        // FREE-ONLY guard: never send a request for a paid-tier Gemini model.
        if (!PaidApiGuard.isFreeEligibleGeminiTextModel(model)) {
            throw AttemptFailure(403, PaidApiGuard.geminiBlockedMessage(model))
        }
        val url = URL(
            "https://generativelanguage.googleapis.com/v1beta/models/$model:streamGenerateContent?alt=sse"
        )
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 12_000
            conn.readTimeout = 30_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            conn.setRequestProperty("x-goog-api-key", key)

            val payload = JSONObject().apply {
                put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemInstruction))
                    )
                )
                put("contents", contents)
                val generationConfig = JSONObject()
                    .put("maxOutputTokens", 800)
                    .put("temperature", 0.9)
                if (model.startsWith("gemini-2.5")) {
                    // Spend the output budget on the answer, not on hidden thinking.
                    generationConfig.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
                }
                put("generationConfig", generationConfig)
                if (useSearch) {
                    put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
                }
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            if (code != 200) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw AttemptFailure(code, "HTTP $code: ${err.take(300)}")
            }

            conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty() || data == "[DONE]") continue
                    val json = try {
                        JSONObject(data)
                    } catch (_: JSONException) {
                        continue
                    }
                    val parts = json.optJSONArray("candidates")
                        ?.optJSONObject(0)
                        ?.optJSONObject("content")
                        ?.optJSONArray("parts")
                        ?: continue
                    for (i in 0 until parts.length()) {
                        val part = parts.optJSONObject(i) ?: continue
                        if (part.optBoolean("thought", false)) continue
                        val text = part.optString("text", "")
                        if (text.isNotEmpty()) onText(text)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }
}
