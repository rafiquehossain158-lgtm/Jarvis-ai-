package com.example.ai

import android.util.Base64
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Real image/video generation providers.
 *
 * - PollinationsImageProvider: free, no API key needed. GET returns image bytes.
 * - OpenAiImageProvider: OpenAI-compatible Images API (key required, stored only in
 *   local DataStore). Supports text-to-image (JSON) and image edits (multipart).
 * - RunwayVideoProvider: Runway video API (key required): create task -> poll -> download.
 *
 * No provider ever fakes a result: failures throw IllegalStateException with the
 * server's (sanitized) message and the UI shows it.
 */
object MediaHttp {
    fun readError(conn: HttpURLConnection, limit: Int = 400): String = try {
        val stream = if (conn.responseCode >= 400) conn.errorStream else conn.inputStream
        val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        text.replace(Regex("\\s+"), " ").take(limit)
    } catch (e: Exception) {
        ""
    }

    fun open(url: String, method: String = "GET"): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 30_000
            readTimeout = 180_000
            instanceFollowRedirects = true
        }

    fun fetchBytes(url: String, headers: Map<String, String> = emptyMap()): ByteArray {
        val conn = open(url)
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        val code = conn.responseCode
        if (code !in 200..299) {
            val err = readError(conn)
            conn.disconnect()
            throw IllegalStateException("Download failed (HTTP $code) $err".take(300))
        }
        return try {
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }
}

object PollinationsImageProvider {
    suspend fun generate(prompt: String, width: Int, height: Int): ByteArray {
        val seed = (0..999_999).random()
        val encoded = URLEncoder.encode(prompt, "UTF-8")
        val url = "https://image.pollinations.ai/prompt/$encoded" +
            "?width=$width&height=$height&seed=$seed&model=flux&nologo=true"
        return MediaHttp.fetchBytes(url)
    }
}

class OpenAiImageProvider(
    private val baseUrl: String,
    private val apiKey: String,
    private val model: String
) {
    private fun requireKey() {
        if (apiKey.isBlank()) throw IllegalStateException("API_REQUIRED: Add your Image API key in Provider Configuration.")
    }

    private fun sizeFor(width: Int, height: Int): String = "${width}x${height}"

    /** Text-to-image via POST {base}/images/generations */
    suspend fun generate(prompt: String, width: Int, height: Int): ByteArray {
        requireKey()
        val body = JSONObject().apply {
            put("model", model.ifBlank { "gpt-image-1" })
            put("prompt", prompt)
            put("n", 1)
            put("size", sizeFor(width, height))
        }
        val conn = MediaHttp.open(baseUrl.trimEnd('/') + "/images/generations", "POST")
        conn.doOutput = true
        conn.setRequestProperty("Authorization", "Bearer $apiKey")
        conn.setRequestProperty("Content-Type", "application/json")
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        if (code !in 200..299) {
            val err = MediaHttp.readError(conn)
            conn.disconnect()
            throw IllegalStateException("Image API failed (HTTP $code): $err".take(350))
        }
        val text = try { conn.inputStream.bufferedReader().use { it.readText() } } finally { conn.disconnect() }
        val data = JSONObject(text).optJSONArray("data")
        if (data == null || data.length() == 0) throw IllegalStateException("Image API returned no image.")
        val first = data.getJSONObject(0)
        val b64 = first.optString("b64_json")
        if (b64.isNotBlank()) return Base64.decode(b64, Base64.DEFAULT)
        val url = first.optString("url")
        if (url.isNotBlank()) return MediaHttp.fetchBytes(url)
        throw IllegalStateException("Image API response had neither b64_json nor url.")
    }

    /** Image-to-image / edit via POST {base}/images/edits (multipart). */
    suspend fun edit(prompt: String, imageBytes: ByteArray, fileName: String): ByteArray {
        requireKey()
        val boundary = "jarvis-boundary-${System.currentTimeMillis()}"
        val out = ByteArrayOutputStream()
        fun field(name: String, value: String) {
            out.write("--$boundary\r\n".toByteArray())
            out.write("Content-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray())
        }
        field("model", model.ifBlank { "gpt-image-1" })
        field("prompt", prompt)
        field("n", "1")
        out.write("--$boundary\r\n".toByteArray())
        out.write(("Content-Disposition: form-data; name=\"image\"; filename=\"${fileName.ifBlank { "image.jpg" }}\"\r\n" +
            "Content-Type: application/octet-stream\r\n\r\n").toByteArray())
        out.write(imageBytes)
        out.write("\r\n--$boundary--\r\n".toByteArray())
        val payload = out.toByteArray()

        val conn = MediaHttp.open(baseUrl.trimEnd('/') + "/images/edits", "POST")
        conn.doOutput = true
        conn.setRequestProperty("Authorization", "Bearer $apiKey")
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        conn.outputStream.use { it.write(payload) }
        val code = conn.responseCode
        if (code !in 200..299) {
            val err = MediaHttp.readError(conn)
            conn.disconnect()
            throw IllegalStateException("Image edit API failed (HTTP $code): $err".take(350))
        }
        val text = try { conn.inputStream.bufferedReader().use { it.readText() } } finally { conn.disconnect() }
        val obj = JSONObject(text)
        val data = obj.optJSONArray("data")
        if (data != null && data.length() > 0) {
            val first = data.getJSONObject(0)
            val b64 = first.optString("b64_json")
            if (b64.isNotBlank()) return Base64.decode(b64, Base64.DEFAULT)
            val url = first.optString("url")
            if (url.isNotBlank()) return MediaHttp.fetchBytes(url)
        }
        throw IllegalStateException("Image edit API returned no image.")
    }
}

class RunwayVideoProvider(
    private val baseUrl: String,
    private val apiKey: String,
    private val model: String
) {
    private fun requireKey() {
        if (apiKey.isBlank()) throw IllegalStateException("API_REQUIRED: Add your Video API key in Provider Configuration.")
    }

    /**
     * Creates a text-to-video task, polls until done, downloads the MP4 bytes.
     * [onProgress] receives 0..100. Throws with the server message on failure —
     * never returns a fake/demo video.
     */
    suspend fun generateTextToVideo(
        prompt: String,
        ratio: String,
        durationSec: Int,
        imageUrl: String?,
        onProgress: (Int) -> Unit
    ): ByteArray {
        requireKey()
        val root = baseUrl.trim().trimEnd('/')
        val input = JSONObject().apply {
            put("promptText", prompt)
            put("ratio", ratio.ifBlank { "1280:720" })
            put("duration", durationSec.coerceIn(2, 10))
            if (!imageUrl.isNullOrBlank()) put("imageUrl", imageUrl.trim())
        }
        val body = JSONObject().apply {
            put("model", model.ifBlank { "gen4_turbo" })
            put("input", input)
        }
        val conn = MediaHttp.open("$root/v1/tasks", "POST")
        conn.doOutput = true
        conn.setRequestProperty("Authorization", "Bearer $apiKey")
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("X-Runway-Version", "2024-11-06")
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        if (code !in 200..299) {
            val err = MediaHttp.readError(conn)
            conn.disconnect()
            throw IllegalStateException("Video API failed (HTTP $code): $err".take(350))
        }
        val created = try { conn.inputStream.bufferedReader().use { it.readText() } } finally { conn.disconnect() }
        val taskId = JSONObject(created).optString("id").ifBlank {
            JSONObject(created).optJSONObject("task")?.optString("id").orEmpty()
        }
        if (taskId.isBlank()) throw IllegalStateException("Video API returned no task id.")

        var lastStatus = ""
        for (attempt in 0 until 36) { // ~3 minutes max
            onProgress((attempt * 100 / 36).coerceIn(1, 95))
            delay(5_000)
            val poll = MediaHttp.open("$root/v1/tasks/$taskId", "GET")
            poll.setRequestProperty("Authorization", "Bearer $apiKey")
            poll.setRequestProperty("X-Runway-Version", "2024-11-06")
            val pcode = poll.responseCode
            if (pcode !in 200..299) {
                val err = MediaHttp.readError(poll)
                poll.disconnect()
                throw IllegalStateException("Video status check failed (HTTP $pcode): $err".take(350))
            }
            val text = try { poll.inputStream.bufferedReader().use { it.readText() } } finally { poll.disconnect() }
            val obj = JSONObject(text)
            lastStatus = obj.optString("status", obj.optJSONObject("task")?.optString("status").orEmpty())
            if (lastStatus.equals("SUCCEEDED", true) || lastStatus.equals("COMPLETED", true)) {
                val output = obj.optJSONArray("output") ?: obj.optJSONObject("task")?.optJSONArray("output")
                val url = output?.optString(0).orEmpty()
                if (url.isBlank()) throw IllegalStateException("Video finished but returned no file URL.")
                onProgress(100)
                return MediaHttp.fetchBytes(url)
            }
            if (lastStatus.equals("FAILED", true) || lastStatus.equals("CANCELLED", true)) {
                throw IllegalStateException("Video generation failed on server (status=$lastStatus).")
            }
        }
        throw IllegalStateException("Video generation timed out (last status=$lastStatus). Try again.")
    }
}
