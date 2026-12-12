package com.example.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ApiFallbackManager {

    private val fallbackModels = listOf(
        "gemini-2.5-flash",
        "gemini-2.5-flash-lite",
        "gemini-2.0-flash"
    )

    /**
     * একাধিক API Key (কমা দিয়ে আলাদা করা) এবং একাধিক ফ্রি মডেলের মাধ্যমে উত্তর আনে।
     * সব কোটা শেষ হয়ে গেলে লোকাল বাংলা/ইংরেজি ফলব্যাক উত্তর দেয়।
     */
    suspend fun generateWithFallback(
        prompt: String,
        rawApiKeys: String,
        systemInstruction: String = "You are ARU, a helpful AI assistant. Reply concisely in the user's language (Bangla or English). Address the user as Sir."
    ): String = withContext(Dispatchers.IO) {
        // FINAL BILLING SAFETY: Gemini cloud blocked → local offline fallback, no request.
        if (PaidApiGuard.GEMINI_CLOUD_BLOCKED) {
            return@withContext localOfflineFallback(prompt, quotaExhausted = true)
        }
        val keys = rawApiKeys
            .split(",", "\n", ";")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        if (keys.isEmpty()) {
            return@withContext localOfflineFallback(prompt, quotaExhausted = false)
        }

        for (apiKey in keys) {
            for (model in fallbackModels) {
                val result = callGeminiEndpoint(
                    prompt = prompt,
                    apiKey = apiKey,
                    model = model,
                    systemInstruction = systemInstruction
                )
                if (result.success && result.text.isNotBlank()) {
                    return@withContext result.text
                }
                // যদি এই কী-এর ফরম্যাট ভুল হয় (400/403), তবে পরের কী-তে চলে যাবে
                if (result.invalidKey) {
                    break
                }
            }
        }

        // সব কী এবং মডেলের কোটা শেষ হলে লোকাল ফলব্যাক
        return@withContext localOfflineFallback(prompt, quotaExhausted = true)
    }

    private data class ApiAttemptResult(
        val success: Boolean,
        val text: String = "",
        val invalidKey: Boolean = false
    )

    private fun callGeminiEndpoint(
        prompt: String,
        apiKey: String,
        model: String,
        systemInstruction: String
    ): ApiAttemptResult {
        // FREE-ONLY guard: paid-tier Gemini models never reach the network.
        if (!PaidApiGuard.isFreeEligibleGeminiTextModel(model)) {
            return ApiAttemptResult(success = false, text = PaidApiGuard.geminiBlockedMessage(model))
        }
        var connection: HttpURLConnection? = null
        return try {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                connectTimeout = 12000
                readTimeout = 15000
                doOutput = true
            }

            val payload = JSONObject().apply {
                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
                })
                put("contents", JSONArray().put(JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                }))
                put("generationConfig", JSONObject().apply {
                    put("maxOutputTokens", 220)
                    put("temperature", 0.7)
                })
            }

            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }

            val code = connection.responseCode
            if (code == 200) {
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val candidates = json.optJSONArray("candidates")
                val text = candidates
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text", "")
                    ?.trim()
                    .orEmpty()

                if (text.isNotEmpty()) {
                    ApiAttemptResult(success = true, text = text)
                } else {
                    ApiAttemptResult(success = false)
                }
            } else {
                val errBody = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val isKeyError = code == 400 || code == 403 || errBody.contains("API_KEY_INVALID", ignoreCase = true)
                ApiAttemptResult(success = false, invalidKey = isKeyError)
            }
        } catch (_: Exception) {
            ApiAttemptResult(success = false)
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * API কোটা শেষ হলে বা অফলাইনে থাকলে তাৎক্ষণিক লোকাল উত্তর
     */
    fun localOfflineFallback(rawPrompt: String, quotaExhausted: Boolean): String {
        val q = rawPrompt.lowercase().trim()
        val timeNow = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())
        val dateNow = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date())

        return when {
            q.contains("হ্যালো") || q.contains("hello") || q.contains("hi") || q.contains("জাভস") || q.contains("jarvis") || q.contains("আরু") || q.contains("aru") ->
                "হ্যালো স্যার, আরু অনলাইন আছে। বর্তমানে এপিআই ফ্রি কোটা সীমা পূর্ণ থাকায় লোকাল মোডে আছি—টর্চ, কল, অ্যাপ ওপেন, সময় বা রিমাইন্ডার কমান্ড ব্যবহার করতে পারেন।"

            q.contains("সময়") || q.contains("কয়টা") || q.contains("time") ->
                "স্যার, এখন সময় $timeNow।"

            q.contains("তারিখ") || q.contains("আজ কি বার") || q.contains("date") ->
                "স্যার, আজকের তারিখ $dateNow।"

            q.contains("কেমন আছ") || q.contains("how are you") ->
                "আমি সম্পূর্ণ সক্রিয় আছি স্যার। বলুন কীভাবে সাহায্য করতে পারি?"

            quotaExhausted ->
                "স্যার, সব ব্যাকআপ এপিআই কী-এর ফ্রি কোটা সাময়িকভাবে শেষ হয়ে গেছে। সেটিংসে নতুন কী যোগ করুন অথবা লোকাল ডিভাইস কমান্ড (যেমন: টর্চ, কল, ওয়াইফাই, টাইমার) ব্যবহার করুন।"

            else ->
                "স্যার, সেটিংসে এখনো কোনো এপিআই কী যুক্ত করা হয়নি। লোকাল কমান্ডগুলো এখনই ব্যবহার করতে পারেন।"
        }
    }
}
