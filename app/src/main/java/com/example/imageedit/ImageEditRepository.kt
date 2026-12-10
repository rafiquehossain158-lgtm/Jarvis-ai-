package com.example.imageedit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import com.example.device.DeviceFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Real AI image-editing providers. Nothing is faked:
 *  - No API key            -> fails fast with API_REQUIRED, no image shown.
 *  - Provider HTTP error   -> the server's (sanitized) message is surfaced.
 *  - Empty/garbled reply   -> throws, no image shown.
 * A result image exists only after the provider actually returns image bytes.
 *
 * Providers:
 *  - OpenAI-compatible: POST {baseUrl}/images/edits (multipart: image + prompt)
 *  - Google Gemini:     POST models/{model}:generateContent with inline image
 *                       (gemini-2.5-flash-image is an image-edit-capable model)
 */
class ImageEditRepository(private val appContext: Context) {

    sealed class EditException(message: String) : Exception(message) {
        class NoApiKey(msg: String) : EditException(msg)
        class ProviderError(msg: String) : EditException(msg)
        class BadImage(msg: String) : EditException(msg)
        class Network(msg: String) : EditException(msg)
    }

    data class EditOutcome(
        val bytes: ByteArray,
        val savedUriString: String,
        val provider: EditProvider
    ) {
        // ByteArray needs content-based equals for safety in state holders.
        override fun equals(other: Any?): Boolean =
            other is EditOutcome && savedUriString == other.savedUriString && bytes.contentEquals(other.bytes)
        override fun hashCode(): Int = 31 * bytes.contentHashCode() + savedUriString.hashCode()
    }

    /**
     * Edits [sourceUri] on a background thread and saves the real result to
     * Pictures/Jarvis (visible in Gallery). Throws [EditException] on any
     * failure — callers must not show a "result" in that case.
     */
    suspend fun edit(
        config: ImageEditConfig,
        preset: EditPreset,
        userPrompt: String,
        size: EditSize,
        sourceUri: Uri
    ): EditOutcome = withContext(Dispatchers.IO) {
        if (!config.hasKey()) {
            throw EditException.NoApiKey(
                if (config.provider == EditProvider.GEMINI)
                    "API_REQUIRED: আগে Gemini API Key দিন (নিচের Provider সেকশনে অথবা Settings-এর Gemini Vault-এ)। Key ছাড়া ছবি এডিট করা যাবে না।"
                else
                    "API_REQUIRED: আগে আপনার Image API Key দিন (নিচের Provider Configuration-এ)। Key ছাড়া ছবি এডিট করা যাবে না।"
            )
        }
        val prompt = ImageEditPromptBuilder.build(preset, userPrompt)
        val uploadBytes = prepareUploadBytes(sourceUri)
        val resultBytes = when (config.provider) {
            EditProvider.OPENAI -> editOpenAiCompatible(config, prompt, uploadBytes, size)
            EditProvider.GEMINI -> editGemini(config, prompt, uploadBytes)
        }
        if (resultBytes.isEmpty()) {
            throw EditException.ProviderError("Provider returned an empty image. আবার চেষ্টা করুন।")
        }
        val fileName = "jarvis_edit_" + System.currentTimeMillis() + ".jpg"
        val savedUri = DeviceFiles.saveImageBytes(appContext, resultBytes, fileName)
        EditOutcome(resultBytes, savedUri, config.provider)
    }

    /** Re-saves already-downloaded result bytes to the gallery (Pictures/Jarvis). */
    suspend fun saveToGallery(bytes: ByteArray): String = withContext(Dispatchers.IO) {
        val fileName = "jarvis_edit_" + System.currentTimeMillis() + ".jpg"
        DeviceFiles.saveImageBytes(appContext, bytes, fileName)
    }

    // ----------------------------------------------------------------------
    // OpenAI-compatible Images Edits API
    // ----------------------------------------------------------------------
    private fun editOpenAiCompatible(
        config: ImageEditConfig,
        prompt: String,
        imageBytes: ByteArray,
        size: EditSize
    ): ByteArray {
        val base = config.baseUrl.trim().trimEnd('/')
        if (base.isBlank()) throw EditException.ProviderError("Base URL is empty. Provider Configuration-এ Base URL দিন।")
        val model = config.model.trim().ifBlank { ImageEditConfigStore.DEFAULT_OPENAI_MODEL }

        val boundary = "jarvis-edit-${System.currentTimeMillis()}"
        val out = ByteArrayOutputStream()
        fun field(name: String, value: String) {
            out.write("--$boundary\r\n".toByteArray(Charsets.UTF_8))
            out.write("Content-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray(Charsets.UTF_8))
        }
        field("model", model)
        field("prompt", prompt)
        field("n", "1")
        if (size.openAiSize.isNotBlank()) field("size", size.openAiSize)
        // gpt-image-* always returns b64_json and rejects response_format on some gateways.
        if (!model.startsWith("gpt-image", ignoreCase = true)) field("response_format", "b64_json")
        out.write("--$boundary\r\n".toByteArray(Charsets.UTF_8))
        out.write(
            ("Content-Disposition: form-data; name=\"image\"; filename=\"source.jpg\"\r\n" +
                "Content-Type: image/jpeg\r\n\r\n").toByteArray(Charsets.UTF_8)
        )
        out.write(imageBytes)
        out.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))

        val conn = openConnection("$base/images/edits", "POST")
        conn.doOutput = true
        conn.setRequestProperty("Authorization", "Bearer ${config.apiKey.trim()}")
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        try {
            conn.outputStream.use { it.write(out.toByteArray()) }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw EditException.ProviderError("Image edit failed (HTTP $code): ${readError(conn)}".take(400))
            }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val data = JSONObject(text).optJSONArray("data")
                ?: throw EditException.ProviderError("Provider response had no image data.")
            if (data.length() == 0) throw EditException.ProviderError("Provider returned no image.")
            val first = data.getJSONObject(0)
            val b64 = first.optString("b64_json")
            if (b64.isNotBlank()) return decodeBase64(b64)
            val url = first.optString("url")
            if (url.isNotBlank()) return fetchBytes(url)
            throw EditException.ProviderError("Provider response had neither b64_json nor url.")
        } catch (e: EditException) {
            throw e
        } catch (e: Exception) {
            throw EditException.Network("Network/API error: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn.disconnect()
        }
    }

    // ----------------------------------------------------------------------
    // Google Gemini image editing (generateContent + inline image)
    // ----------------------------------------------------------------------
    private fun editGemini(config: ImageEditConfig, prompt: String, imageBytes: ByteArray): ByteArray {
        val model = config.model.trim().ifBlank { ImageEditConfigStore.DEFAULT_GEMINI_MODEL }
        val key = config.apiKey.trim()
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"

        val b64Image = Base64.encodeToString(imageBytes, Base64.NO_WRAP)
        val body = JSONObject().apply {
            put("contents", JSONObject().apply {
                put("parts", org.json.JSONArray().apply {
                    put(JSONObject().put("text", prompt))
                    put(JSONObject().put("inline_data", JSONObject().apply {
                        put("mime_type", "image/jpeg")
                        put("data", b64Image)
                    }))
                })
            })
            put("generationConfig", JSONObject().apply {
                put("responseModalities", org.json.JSONArray().put("IMAGE"))
            })
        }

        val conn = openConnection(url, "POST")
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("x-goog-api-key", key)
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw EditException.ProviderError("Gemini edit failed (HTTP $code): ${readError(conn)}".take(400))
            }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(text)
            val candidates = root.optJSONArray("candidates")
            if (candidates != null && candidates.length() > 0) {
                val parts = candidates.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts")
                if (parts != null) {
                    for (i in 0 until parts.length()) {
                        val part = parts.getJSONObject(i)
                        val inline = part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data")
                        val data = inline?.optString("data").orEmpty()
                        if (data.isNotBlank()) return decodeBase64(data)
                    }
                }
            }
            // Surface a friendly refusal/explanation if the model returned text only.
            val textOut = extractGeminiText(root)
            throw EditException.ProviderError(
                if (textOut.isNotBlank()) "Gemini ছবি এডিট করেনি: ${textOut.take(250)}"
                else "Gemini returned no edited image. অন্য ছবি/প্রম্পট দিয়ে আবার চেষ্টা করুন।"
            )
        } catch (e: EditException) {
            throw e
        } catch (e: Exception) {
            throw EditException.Network("Network/API error: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn.disconnect()
        }
    }

    private fun extractGeminiText(root: JSONObject): String {
        val candidates = root.optJSONArray("candidates") ?: return ""
        if (candidates.length() == 0) return ""
        val parts = candidates.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            parts.getJSONObject(i).optString("text").takeIf { it.isNotBlank() }?.let { sb.append(it) }
        }
        return sb.toString().trim()
    }

    // ----------------------------------------------------------------------
    // Image preparation: read, EXIF-rotate, downscale, JPEG-encode for upload
    // ----------------------------------------------------------------------
    private fun prepareUploadBytes(sourceUri: Uri): ByteArray {
        val raw = try {
            appContext.contentResolver.openInputStream(sourceUri)?.use { it.readBytes() }
        } catch (e: Exception) {
            throw EditException.BadImage("ছবিটি পড়া যায়নি: ${e.message ?: "unknown error"}")
        } ?: throw EditException.BadImage("ছবিটি পড়া যায়নি (empty stream)। অন্য ছবি বেছে নিন।")

        if (raw.isEmpty()) throw EditException.BadImage("ছবিটি খালি। অন্য ছবি বেছে নিন।")

        val decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size)
            ?: throw EditException.BadImage("এটি বৈধ ছবি নয়। JPG/PNG ছবি বেছে নিন।")

        val rotated = applyExifRotation(sourceUri, decoded)
        val scaled = downscale(rotated, MAX_UPLOAD_DIMENSION)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
        if (scaled !== rotated) scaled.recycle()
        if (rotated !== decoded) rotated.recycle()
        decoded.recycle()
        val bytes = out.toByteArray()
        if (bytes.isEmpty()) throw EditException.BadImage("ছবিটি প্রস্তুত করা যায়নি। অন্য ছবি দিয়ে চেষ্টা করুন।")
        return bytes
    }

    private fun applyExifRotation(sourceUri: Uri, bitmap: Bitmap): Bitmap {
        val orientation = try {
            appContext.contentResolver.openInputStream(sourceUri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bitmap
        }
        return try {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (e: Exception) {
            bitmap
        }
    }

    private fun downscale(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val largest = maxOf(bitmap.width, bitmap.height)
        if (largest <= maxDimension || largest == 0) return bitmap
        val scale = maxDimension.toFloat() / largest.toFloat()
        val w = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val h = (bitmap.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }

    // ----------------------------------------------------------------------
    // Small HTTP helpers (same style as the existing MediaProviders)
    // ----------------------------------------------------------------------
    private fun openConnection(url: String, method: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 30_000
            readTimeout = 240_000
            instanceFollowRedirects = true
        }

    private fun readError(conn: HttpURLConnection, limit: Int = 400): String = try {
        val stream = if (conn.responseCode >= 400) conn.errorStream else conn.inputStream
        stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            .replace(Regex("\\s+"), " ").take(limit)
    } catch (e: Exception) {
        ""
    }

    private fun fetchBytes(url: String): ByteArray {
        val conn = openConnection(url, "GET")
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw EditException.ProviderError("Result download failed (HTTP $code): ${readError(conn)}".take(300))
            }
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    private fun decodeBase64(value: String): ByteArray = try {
        Base64.decode(value, Base64.DEFAULT)
    } catch (e: Exception) {
        throw EditException.ProviderError("Provider returned invalid image data.")
    }

    companion object {
        const val MAX_UPLOAD_DIMENSION = 1536
    }
}
