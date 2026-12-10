package com.example.agent

import android.content.Context
import android.util.Log
import com.example.ai.PaidApiGuard
import com.example.data.prefs.GeminiApiKeyVault
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Produces the next agent step (a JSON string) from the conversation so far. */
interface AgentBrain {
    suspend fun next(systemPrompt: String, turns: List<AgentTurn>): String
}

/**
 * Gemini-backed brain. Uses the API keys saved in Settings (rotating keys and models when one is
 * out of quota, like the chat does) and falls back to Firebase AI Logic when no key is saved.
 */
class GeminiAgentBrain(private val context: Context) : AgentBrain {

    private class HttpFailure(val code: Int, message: String) : Exception(message)

    private val models = listOf("gemini-3.5-flash-lite", "gemini-2.5-flash", "gemini-2.5-flash-lite")

    override suspend fun next(systemPrompt: String, turns: List<AgentTurn>): String =
        withContext(Dispatchers.IO) {
            // FINAL BILLING SAFETY: Gemini cloud (REST + Firebase) fully blocked.
            PaidApiGuard.geminiCloudBlockReason(models.first())?.let { throw IllegalStateException(it) }
            val keys = GeminiApiKeyVault.getKeys(context)
                .split(",", "\n", ";")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()

            val failures = ArrayList<String>()
            for (key in keys) {
                var keyInvalid = false
                for (model in models) {
                    if (keyInvalid) break
                    try {
                        return@withContext callRest(key, model, systemPrompt, turns)
                    } catch (e: HttpFailure) {
                        Log.w(TAG, "agent call failed ($model): ${e.message}")
                        failures += "$model:${e.code}"
                        if (e.code == 401 || e.code == 403 || (e.message ?: "").contains("API_KEY_INVALID")) {
                            keyInvalid = true
                        }
                    }
                    // IOException (no network) propagates immediately: other keys will not help.
                }
            }

            try {
                return@withContext viaFirebase(systemPrompt, turns)
            } catch (e: Exception) {
                // If the user pressed Stop, this is a real cancellation: pass it on instead of
                // reporting "AI request failed". A plain timeout (inner withTimeout) falls through.
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Firebase fallback failed", e)
                val tried = if (failures.isEmpty()) "no API key saved" else failures.distinct().joinToString(", ")
                throw IllegalStateException(
                    "AI request failed (" + tried + "). Add a Gemini API key in Settings or try again later."
                )
            }
        }

    private fun callRest(key: String, model: String, system: String, turns: List<AgentTurn>): String {
        // FREE-ONLY guard: paid-tier Gemini models are refused before any request.
        if (!PaidApiGuard.isFreeEligibleGeminiTextModel(model)) {
            throw HttpFailure(403, PaidApiGuard.geminiBlockedMessage(model))
        }
        val conn = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 12_000
            conn.readTimeout = 40_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            conn.setRequestProperty("x-goog-api-key", key)

            val contents = JSONArray()
            turns.forEach { t ->
                contents.put(
                    JSONObject()
                        .put("role", if (t.role == "user") "user" else "model")
                        .put("parts", JSONArray().put(JSONObject().put("text", t.text)))
                )
            }
            val generation = JSONObject()
                .put("temperature", 0.2)
                .put("maxOutputTokens", 900)
                .put("responseMimeType", "application/json")
            if (model.startsWith("gemini-2.5")) {
                generation.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
            }
            val payload = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", contents)
                .put("generationConfig", generation)
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            if (code != 200) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw HttpFailure(code, "HTTP $code ${err.take(200)}")
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val parts = JSONObject(body).optJSONArray("candidates")
                ?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            val sb = StringBuilder()
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val p = parts.optJSONObject(i) ?: continue
                    if (p.optBoolean("thought", false)) continue
                    sb.append(p.optString("text", ""))
                }
            }
            val text = sb.toString().trim()
            if (text.isEmpty()) throw HttpFailure(0, "empty response")
            return text
        } catch (e: HttpFailure) {
            throw e
        } catch (e: IOException) {
            throw e
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun viaFirebase(system: String, turns: List<AgentTurn>): String {
        // FREE-ONLY guard (defense in depth; this constant passes the policy).
        if (!PaidApiGuard.isFreeEligibleGeminiTextModel("gemini-3.5-flash-lite")) {
            throw HttpFailure(403, PaidApiGuard.geminiBlockedMessage("gemini-3.5-flash-lite"))
        }
        val model = Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                temperature = 0.2f
                maxOutputTokens = 900
            },
            systemInstruction = content { text(system) }
        )
        val history = turns.dropLast(1).map { t ->
            content(if (t.role == "user") "user" else "model") { text(t.text) }
        }
        val last = turns.last().text
        val chat = model.startChat(history = history)
        return withTimeout(45_000L) { chat.sendMessage(last).text.orEmpty() }
    }

    private companion object {
        const val TAG = "GeminiAgentBrain"
    }
}
