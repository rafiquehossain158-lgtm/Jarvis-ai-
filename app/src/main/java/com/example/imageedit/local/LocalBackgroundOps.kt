package com.example.imageedit.local

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.provider.MediaStore
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * On-device subject segmentation via ML Kit (free, no network after the
 * Play Services model download). Provides a foreground mask used for:
 *  - REMOVE: transparent PNG background
 *  - BLUR:   blurred background, crisp subject
 *  - WHITE/BLACK/SKY: solid-color background replacement
 *
 * The segmentation model is downloaded by Google Play Services on first
 * use (~200KB). Until that finishes, ML Kit calls may fail — we surface
 * that honestly ("wait & retry") instead of faking a result. The UI shows
 * a first-use download notice before this runs.
 */
object LocalBackgroundOps {

    class SegmentationException(message: String, cause: Throwable? = null) : Exception(message, cause)

    suspend fun applyBackgroundMode(
        context: Context,
        source: Bitmap,
        mode: LocalImageOps.BackgroundMode
    ): Bitmap = withContext(Dispatchers.Default) {
        if (mode == LocalImageOps.BackgroundMode.NONE) return@withContext source
        val mask = segmentForegroundMask(context.applicationContext, source)
        val result = when (mode) {
            LocalImageOps.BackgroundMode.REMOVE -> compositeTransparent(source, mask)
            LocalImageOps.BackgroundMode.BLUR -> {
                // Explicit mutable copy: boxBlur owns (recycles) its input,
                // and the original is still needed as the sharp foreground.
                val copy = source.copy(Bitmap.Config.ARGB_8888, true)
                    ?: throw SegmentationException("Could not prepare a copy of the photo for background blur.")
                val blurred = LocalImageOps.boxBlur(copy, radius = 18)
                compositeMasked(foreground = source, background = blurred, mask = mask)
            }
            LocalImageOps.BackgroundMode.WHITE,
            LocalImageOps.BackgroundMode.BLACK,
            LocalImageOps.BackgroundMode.SKY -> {
                val solid = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
                solid.eraseColor(mode.solidColorArgb() ?: 0xFFFFFFFF.toInt())
                compositeMasked(foreground = source, background = solid, mask = mask)
            }
            LocalImageOps.BackgroundMode.NONE -> source
        }
        if (result !== source) source.recycle()
        result
    }

    /**
     * Returns a grayscale mask bitmap (white = subject) at source size.
     * Uses foregroundBitmap alpha when available; falls back to thresholding
     * the confidence mask, averaged over detected subjects.
     */
    private suspend fun segmentForegroundMask(context: Context, source: Bitmap): Bitmap =
        suspendCancellableCoroutine { cont ->
            val options = SubjectSegmenterOptions.Builder()
                .enableForegroundBitmap()
                .enableForegroundConfidenceMask()
                .enableMultipleSubjects(
                    SubjectSegmenterOptions.SubjectResultOptions.Builder()
                        .enableConfidenceMask()
                        .build()
                )
                .build()
            val segmenter = SubjectSegmentation.getClient(options)
            val input = InputImage.fromBitmap(source, 0)
            segmenter.process(input)
                .addOnSuccessListener { result ->
                    try {
                        val mask = maskFromResult(source, result)
                        if (cont.isActive) cont.resume(mask)
                    } catch (e: Exception) {
                        if (cont.isActive) cont.resumeWithException(
                            SegmentationException("Segmentation result could not be read: ${e.message}", e)
                        )
                    } finally {
                        segmenter.close()
                    }
                }
                .addOnFailureListener { e ->
                    segmenter.close()
                    if (cont.isActive) {
                        cont.resumeWithException(
                            SegmentationException(
                                "Subject detection unavailable (${e.message}). " +
                                    "প্রথমবার ML Kit মডেল ডাউনলোড হতে পারে — ইন্টারনেটে রেখে কিছুক্ষণ পর আবার চেষ্টা করুন। " +
                                    "The on-device model may still be downloading; retry in a moment.",
                                e
                            )
                        )
                    }
                }
        }

    private fun maskFromResult(
        source: Bitmap,
        result: com.google.mlkit.vision.segmentation.subject.SubjectSegmentationResult
    ): Bitmap {
        val w = source.width; val h = source.height
        val mask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        // Preferred: alpha channel of foregroundBitmap (background already transparent).
        val fgBitmap = runCatching { result.foregroundBitmap }.getOrNull()
        if (fgBitmap != null && fgBitmap.width == w && fgBitmap.height == h) {
            val px = IntArray(w * h)
            fgBitmap.getPixels(px, 0, w, 0, 0, w, h)
            for (i in px.indices) {
                val a = (px[i] ushr 24) and 0xFF
                px[i] = (0xFF shl 24) or (a shl 16) or (a shl 8) or a
            }
            mask.setPixels(px, 0, w, 0, 0, w, h)
            return mask
        }
        // Fallback: max/threshold over global + per-subject confidence masks.
        val combined = FloatArray(w * h)
        runCatching { result.foregroundConfidenceMask }
            .getOrNull()?.let { arr ->
                // ML Kit returns a FloatBuffer (not an array): element count is remaining(), not size.
                val limit = minOf(combined.size, arr.remaining())
                for (i in 0 until limit) combined[i] = maxOf(combined[i], arr[i])
            }
        runCatching { result.subjects }.getOrNull()?.forEach { subject ->
            runCatching {
                val sm = subject.confidenceMask
                val sw = subject.width; val sh = subject.height
                val sx = subject.startX; val sy = subject.startY
                if (sm != null && sw > 0 && sh > 0) {
                    for (y in 0 until sh) {
                        val my = sy + y; if (my !in 0 until h) continue
                        for (x in 0 until sw) {
                            val mx = sx + x; if (mx !in 0 until w) continue
                            val v = sm[y * sw + x]
                            val idx = my * w + mx
                            if (v > combined[idx]) combined[idx] = v
                        }
                    }
                }
            }
        }
        val px = IntArray(w * h)
        for (i in combined.indices) {
            val v = (combined[i].coerceIn(0f, 1f) * 255f).toInt()
            px[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        mask.setPixels(px, 0, w, 0, 0, w, h)
        return mask
    }

    /** Subject pixels over transparent background (PNG keeps alpha). */
    private fun compositeTransparent(source: Bitmap, mask: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val m = maskScaledTo(mask, source.width, source.height)
        val sp = IntArray(source.width * source.height)
        val mp = IntArray(m.width * m.height)
        source.getPixels(sp, 0, source.width, 0, 0, source.width, source.height)
        m.getPixels(mp, 0, m.width, 0, 0, m.width, m.height)
        for (i in sp.indices) {
            val a = (mp[i] ushr 16) and 0xFF // mask stored as grayscale in R=G=B
            sp[i] = (a shl 24) or (sp[i] and 0x00FFFFFF)
        }
        out.setPixels(sp, 0, source.width, 0, 0, source.width, source.height)
        if (m !== mask) m.recycle()
        mask.recycle()
        return out
    }

    /** Subject (from [foreground]) composited over [background] using the mask. */
    private fun compositeMasked(foreground: Bitmap, background: Bitmap, mask: Bitmap): Bitmap {
        val w = foreground.width; val h = foreground.height
        val bg = if (background.width == w && background.height == h) background
            else Bitmap.createScaledBitmap(background, w, h, true)
        val m = maskScaledTo(mask, w, h)
        val fp = IntArray(w * h); val bp = IntArray(w * h); val mp = IntArray(m.width * m.height)
        foreground.getPixels(fp, 0, w, 0, 0, w, h)
        bg.getPixels(bp, 0, w, 0, 0, w, h)
        m.getPixels(mp, 0, m.width, 0, 0, m.width, m.height)
        val outPx = IntArray(w * h)
        for (i in fp.indices) {
            val a = ((mp[i] ushr 16) and 0xFF) / 255f
            val fr = (fp[i] ushr 16) and 0xFF; val fg = (fp[i] ushr 8) and 0xFF; val fb = fp[i] and 0xFF
            val br = (bp[i] ushr 16) and 0xFF; val bgc = (bp[i] ushr 8) and 0xFF; val bb = bp[i] and 0xFF
            val r = (fr * a + br * (1f - a)).toInt()
            val g = (fg * a + bgc * (1f - a)).toInt()
            val b = (fb * a + bb * (1f - a)).toInt()
            outPx[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val out = Bitmap.createBitmap(outPx, w, h, Bitmap.Config.ARGB_8888)
        if (bg !== background) bg.recycle()
        if (background !== foreground) background.recycle()
        if (m !== mask) m.recycle()
        mask.recycle()
        return out
    }

    private fun maskScaledTo(mask: Bitmap, w: Int, h: Int): Bitmap =
        if (mask.width == w && mask.height == h) mask
        else Bitmap.createScaledBitmap(mask, w, h, true)

    fun encodeJpeg(bitmap: Bitmap, quality: Int = 92): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(1, 100), out)
        return out.toByteArray()
    }

    fun encodePng(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray()
    }

    /** Saves to Pictures/Jarvis. PNG when [png] (keeps transparency), else JPEG. Returns uri string. */
    fun saveToGallery(context: Context, bytes: ByteArray, png: Boolean): String {
        val mime = if (png) "image/png" else "image/jpeg"
        val ext = if (png) "png" else "jpg"
        val fileName = "aru_local_edit_" + System.currentTimeMillis() + "." + ext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/ARU")
            }
            val uri = context.contentResolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
            ) ?: throw LocalImageOps.LocalEditException("Gallery-তে ছবি তৈরি করা যায়নি।")
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: throw LocalImageOps.LocalEditException("Gallery-তে ছবি লেখা যায়নি।")
            return uri.toString()
        }
        val dir = File(context.getExternalFilesDir(null), "ARU")
        dir.mkdirs()
        val f = File(dir, fileName)
        f.writeBytes(bytes)
        return android.net.Uri.fromFile(f).toString()
    }
}
