package com.example.imageedit.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 100% on-device image operations — no network, no API, no cost.
 * Everything here manipulates the user's own photo locally with
 * android.graphics. Failures throw LocalEditException with a real reason;
 * nothing pretends to be an "AI result".
 */
object LocalImageOps {

    class LocalEditException(message: String) : Exception(message)

    enum class LocalFilter(val id: String, val labelEn: String, val labelBn: String) {
        NONE("none", "None", "সাধারণ"),
        VIVID("vivid", "Vivid", "উজ্জ্বল"),
        GRAYSCALE("grayscale", "B&W", "সাদা-কালো"),
        SEPIA("sepia", "Sepia", "সেপিয়া"),
        VINTAGE("vintage", "Vintage", "ভিনটেজ"),
        WARM("warm", "Warm", "উষ্ণ"),
        COOL("cool", "Cool", "ঠান্ডা"),
        MONO("mono", "Mono", "মনো");

        fun label(bn: Boolean): String = if (bn) labelBn else labelEn
        companion object {
            fun fromId(id: String?): LocalFilter = entries.firstOrNull { it.id == id } ?: NONE
        }
    }

    enum class CropOption(val label: String, val ratioW: Float, val ratioH: Float) {
        ORIGINAL("Original", 0f, 0f),
        SQUARE("1:1", 1f, 1f),
        LANDSCAPE_4_3("4:3", 4f, 3f),
        PORTRAIT_3_4("3:4", 3f, 4f),
        LANDSCAPE_16_9("16:9", 16f, 9f),
        PORTRAIT_9_16("9:16", 9f, 16f);

        companion object {
            fun fromLabel(label: String?): CropOption =
                entries.firstOrNull { it.label == label } ?: ORIGINAL
        }
    }

    enum class BackgroundMode(val id: String, val labelEn: String, val labelBn: String) {
        NONE("none", "Keep Background", "ব্যাকগ্রাউন্ড রাখুন"),
        REMOVE("remove", "Remove Background (Transparent)", "ব্যাকগ্রাউন্ড সরান (স্বচ্ছ)"),
        BLUR("blur", "Blur Background", "ব্যাকগ্রাউন্ড ব্লার"),
        WHITE("white", "White Background", "সাদা ব্যাকগ্রাউন্ড"),
        BLACK("black", "Black Background", "কালো ব্যাকগ্রাউন্ড"),
        SKY("sky", "Sky-Blue Background", "আকাশি ব্যাকগ্রাউন্ড");

        fun label(bn: Boolean): String = if (bn) labelBn else labelEn
        fun solidColorArgb(): Int? = when (this) {
            WHITE -> 0xFFFFFFFF.toInt()
            BLACK -> 0xFF000000.toInt()
            SKY -> 0xFF87CEEB.toInt()
            else -> null
        }
        companion object {
            fun fromId(id: String?): BackgroundMode = entries.firstOrNull { it.id == id } ?: NONE
        }
    }

    /**
     * One local edit job. Sliders are deliberate user choices applied in a
     * fixed order: decode/EXIF -> rotate/flip -> crop -> resize ->
     * auto-enhance -> adjust -> filter -> sharpen -> blur(effect) ->
     * background mode (ML Kit mask composite, last so subject stays crisp).
     */
    data class LocalEditPlan(
        val crop: CropOption = CropOption.ORIGINAL,
        val maxDimension: Int = 1024,
        val rotationDegrees: Int = 0,
        val flipHorizontal: Boolean = false,
        val flipVertical: Boolean = false,
        val brightness: Float = 0f,      // -100..100
        val contrast: Float = 0f,        // -100..100
        val saturation: Float = 0f,      // -100..100
        val sharpness: Float = 0f,       // 0..100
        val filter: LocalFilter = LocalFilter.NONE,
        val effectBlurRadius: Int = 0,   // 0 = off, else 1..25 (whole-image artistic blur)
        val autoEnhance: Boolean = false,
        val backgroundMode: BackgroundMode = BackgroundMode.NONE
    ) {
        val needsSegmentation: Boolean get() = backgroundMode != BackgroundMode.NONE
        val isIdentity: Boolean get() = !needsSegmentation && crop == CropOption.ORIGINAL &&
            rotationDegrees == 0 && !flipHorizontal && !flipVertical &&
            brightness == 0f && contrast == 0f && saturation == 0f && sharpness == 0f &&
            filter == LocalFilter.NONE && effectBlurRadius == 0 && !autoEnhance
    }

    /** Decode with EXIF correction, down-sampled to at most [maxDim] on the long edge. */
    fun decodeToBitmap(context: Context, uri: Uri, maxDim: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            ?: throw LocalEditException("ছবিটি পড়া যায়নি। অন্য ছবি বেছে নিন।")
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw LocalEditException("এটি বৈধ ছবি নয়। JPG/PNG ছবি বেছে নিন।")
        }
        var sample = 1
        var w = bounds.outWidth; var h = bounds.outHeight
        while (max(w, h) / 2 >= maxDim) { w /= 2; h /= 2; sample *= 2 }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw LocalEditException("ছবিটি পড়া যায়নি। অন্য ছবি বেছে নিন।")
        // EXIF orientation applies to the sampled bitmap's source pixels.
        try {
            val orientation = context.contentResolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
            }
            if (!matrix.isIdentity) {
                val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
                if (rotated !== bmp) bmp.recycle()
                bmp = rotated
            }
        } catch (_: Exception) { /* keep decoded bitmap as-is */ }
        return bmp
    }

    fun applyPlan(source: Bitmap, plan: LocalEditPlan): Bitmap {
        var bmp = source
        if (plan.rotationDegrees != 0 || plan.flipHorizontal || plan.flipVertical) {
            val m = Matrix()
            if (plan.rotationDegrees != 0) m.postRotate(plan.rotationDegrees.toFloat())
            if (plan.flipHorizontal) m.postScale(-1f, 1f)
            if (plan.flipVertical) m.postScale(1f, -1f)
            bmp = transformRecycling(bmp, m)
        }
        if (plan.crop != CropOption.ORIGINAL) bmp = centerCropRatio(bmp, plan.crop)
        if (max(bmp.width, bmp.height) > plan.maxDimension) {
            bmp = resizeMaxDimension(bmp, plan.maxDimension)
        }
        if (plan.autoEnhance) bmp = autoEnhance(bmp)
        if (plan.brightness != 0f || plan.contrast != 0f || plan.saturation != 0f) {
            bmp = adjust(bmp, plan.brightness, plan.contrast, plan.saturation)
        }
        if (plan.filter != LocalFilter.NONE) bmp = applyFilter(bmp, plan.filter)
        if (plan.sharpness > 0f) bmp = sharpen(bmp, plan.sharpness)
        if (plan.effectBlurRadius > 0) bmp = boxBlur(bmp, plan.effectBlurRadius)
        return bmp
    }

    private fun transformRecycling(src: Bitmap, matrix: Matrix): Bitmap {
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        if (out !== src) src.recycle()
        return out
    }

    fun centerCropRatio(src: Bitmap, crop: CropOption): Bitmap {
        if (crop.ratioW <= 0f || src.width == 0 || src.height == 0) return src
        val targetRatio = crop.ratioW / crop.ratioH
        val srcRatio = src.width.toFloat() / src.height.toFloat()
        val cropW: Int; val cropH: Int
        if (srcRatio > targetRatio) {
            cropH = src.height
            cropW = (src.height * targetRatio).roundToInt().coerceIn(1, src.width)
        } else {
            cropW = src.width
            cropH = (src.width / targetRatio).roundToInt().coerceIn(1, src.height)
        }
        val x = (src.width - cropW) / 2
        val y = (src.height - cropH) / 2
        if (cropW == src.width && cropH == src.height) return src
        val out = Bitmap.createBitmap(src, x, y, cropW, cropH)
        if (out !== src) src.recycle()
        return out
    }

    fun resizeMaxDimension(src: Bitmap, maxDim: Int): Bitmap {
        val largest = max(src.width, src.height)
        if (largest <= maxDim || largest == 0) return src
        val scale = maxDim.toFloat() / largest.toFloat()
        val w = (src.width * scale).roundToInt().coerceAtLeast(1)
        val h = (src.height * scale).roundToInt().coerceAtLeast(1)
        val out = Bitmap.createScaledBitmap(src, w, h, true)
        if (out !== src) src.recycle()
        return out
    }

    /** Brightness/contrast/saturation via a single composed ColorMatrix. */
    fun adjust(src: Bitmap, brightness: Float, contrastPct: Float, saturationPct: Float): Bitmap {
        val b = brightness.coerceIn(-100f, 100f)
        val c = 1f + contrastPct.coerceIn(-100f, 100f) / 100f
        val s = 1f + saturationPct.coerceIn(-100f, 100f) / 100f
        val m = ColorMatrix()
        val sat = ColorMatrix().apply { setSaturation(s.coerceAtLeast(0f)) }
        m.postConcat(sat)
        val brightOffset = b * 255f / 100f
        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, brightOffset + (1f - c) * 127f,
                0f, c, 0f, 0f, brightOffset + (1f - c) * 127f,
                0f, 0f, c, 0f, brightOffset + (1f - c) * 127f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        m.postConcat(contrastMatrix)
        return applyColorMatrix(src, m)
    }

    fun applyFilter(src: Bitmap, filter: LocalFilter): Bitmap {
        val matrix = when (filter) {
            LocalFilter.NONE -> return src
            LocalFilter.GRAYSCALE -> ColorMatrix().apply { setSaturation(0f) }
            LocalFilter.VIVID -> ColorMatrix().apply {
                setSaturation(1.7f)
                postConcat(contrastMatrix(1.15f))
            }
            LocalFilter.SEPIA -> ColorMatrix(
                floatArrayOf(
                    0.393f, 0.769f, 0.189f, 0f, 0f,
                    0.349f, 0.686f, 0.168f, 0f, 0f,
                    0.272f, 0.534f, 0.131f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            LocalFilter.VINTAGE -> ColorMatrix(
                floatArrayOf(
                    0.627f, 0.320f, 0.070f, 0f, 12f,
                    0.300f, 0.590f, 0.110f, 0f, 0f,
                    0.170f, 0.180f, 0.400f, 0f, -8f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            LocalFilter.WARM -> ColorMatrix(
                floatArrayOf(
                    1.15f, 0f, 0f, 0f, 10f,
                    0f, 1.02f, 0f, 0f, 0f,
                    0f, 0f, 0.82f, 0f, -6f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            LocalFilter.COOL -> ColorMatrix(
                floatArrayOf(
                    0.85f, 0f, 0f, 0f, -6f,
                    0f, 1.0f, 0f, 0f, 0f,
                    0f, 0f, 1.18f, 0f, 12f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            LocalFilter.MONO -> ColorMatrix(
                floatArrayOf(
                    0.45f, 0.45f, 0.30f, 0f, 24f,
                    0.40f, 0.44f, 0.30f, 0f, 18f,
                    0.38f, 0.40f, 0.34f, 0f, 12f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        }
        return applyColorMatrix(src, matrix)
    }

    private fun contrastMatrix(c: Float): ColorMatrix = ColorMatrix(
        floatArrayOf(
            c, 0f, 0f, 0f, (1f - c) * 127f,
            0f, c, 0f, 0f, (1f - c) * 127f,
            0f, 0f, c, 0f, (1f - c) * 127f,
            0f, 0f, 0f, 1f, 0f
        )
    )

    private fun applyColorMatrix(src: Bitmap, matrix: ColorMatrix): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(matrix) }
        canvas.drawBitmap(src, 0f, 0f, paint)
        src.recycle()
        return out
    }

    /** Per-channel histogram stretch (ignore extreme 0.5% tails) + mild saturation. */
    fun autoEnhance(src: Bitmap): Bitmap {
        val w = src.width; val h = src.height
        if (w == 0 || h == 0) return src
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        fun channel(p: Int, shift: Int) = (p shr shift) and 0xFF
        fun buildLut(shift: Int): IntArray {
            val hist = IntArray(256)
            for (p in pixels) hist[channel(p, shift)]++
            val total = pixels.size
            val loCut = total / 200
            val hiCut = total - loCut
            var lo = 0; var acc = 0
            while (lo < 255 && acc < loCut) { acc += hist[lo]; lo++ }
            var hi = 255; acc = 0
            while (hi > 0 && acc < loCut) { acc += hist[hi]; hi++ }
            if (hi <= lo) return IntArray(256) { it }
            val lut = IntArray(256)
            for (v in 0..255) {
                lut[v] = ((v - lo).toFloat() / (hi - lo).toFloat() * 255f).roundToInt().coerceIn(0, 255)
            }
            return lut
        }
        val lutR = buildLut(16); val lutG = buildLut(8); val lutB = buildLut(0)
        for (i in pixels.indices) {
            val p = pixels[i]
            pixels[i] = (p and 0xFF000000.toInt()) or
                (lutR[channel(p, 16)] shl 16) or (lutG[channel(p, 8)] shl 8) or lutB[channel(p, 0)]
        }
        val out = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        src.recycle()
        return adjust(out, 0f, 4f, 10f)
    }

    /** 3x3 unsharp convolution. amount 0..100 -> kernel strength 0..~1.5. */
    fun sharpen(src: Bitmap, amountPct: Float): Bitmap {
        val amt = (amountPct.coerceIn(0f, 100f) / 100f) * 1.5f
        if (amt <= 0f) return src
        val w = src.width; val h = src.height
        if (w < 3 || h < 3) return src
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val out = pixels.copyOf()
        val center = 1f + 4f * amt
        val side = -amt
        fun px(x: Int, y: Int) = pixels[y * w + x]
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                var r = 0f; var g = 0f; var b = 0f
                val c = px(x, y)
                r += center * ((c shr 16) and 0xFF); g += center * ((c shr 8) and 0xFF); b += center * (c and 0xFF)
                val n = px(x - 1, y); r += side * ((n shr 16) and 0xFF); g += side * ((n shr 8) and 0xFF); b += side * (n and 0xFF)
                val s = px(x + 1, y); r += side * ((s shr 16) and 0xFF); g += side * ((s shr 8) and 0xFF); b += side * (s and 0xFF)
                val u = px(x, y - 1); r += side * ((u shr 16) and 0xFF); g += side * ((u shr 8) and 0xFF); b += side * (u and 0xFF)
                val d = px(x, y + 1); r += side * ((d shr 16) and 0xFF); g += side * ((d shr 8) and 0xFF); b += side * (d and 0xFF)
                out[y * w + x] = (c and 0xFF000000.toInt()) or
                    (r.roundToInt().coerceIn(0, 255) shl 16) or
                    (g.roundToInt().coerceIn(0, 255) shl 8) or
                    b.roundToInt().coerceIn(0, 255)
            }
        }
        val result = Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
        src.recycle()
        return result
    }

    /**
     * Separable box blur (two passes). Applied on a copy capped so the
     * O(w*h*radius) loop stays safe on low-end phones.
     */
    fun boxBlur(src: Bitmap, radius: Int): Bitmap {
        val r = radius.coerceIn(1, 25)
        var work = src
        if (max(work.width, work.height) > 1024) {
            // Manual scaled copy: Bitmap.createScaledBitmap does NOT recycle src,
            // so ownership stays explicit (exactly one recycle per bitmap below).
            val scale = 1024f / max(work.width, work.height).toFloat()
            work = Bitmap.createScaledBitmap(
                work,
                (work.width * scale).roundToInt().coerceAtLeast(1),
                (work.height * scale).roundToInt().coerceAtLeast(1),
                true
            )
        }
        val w = work.width; val h = work.height
        if (w == 0 || h == 0) { if (work !== src) work.recycle(); return src }
        val pixels = IntArray(w * h)
        work.getPixels(pixels, 0, w, 0, 0, w, h)
        val tmp = IntArray(w * h)
        fun channel(p: Int, shift: Int) = (p shr shift) and 0xFF
        // Horizontal pass
        for (y in 0 until h) {
            var a = 0; var rr = 0; var gg = 0; var bb = 0
            for (x in -r..r) {
                val cx = x.coerceIn(0, w - 1)
                val p = pixels[y * w + cx]
                a++; rr += channel(p, 16); gg += channel(p, 8); bb += channel(p, 0)
            }
            for (x in 0 until w) {
                tmp[y * w + x] = (pixels[y * w + x] and 0xFF000000.toInt()) or
                    ((rr / a) shl 16) or ((gg / a) shl 8) or (bb / a)
                val outX = (x - r).coerceIn(0, w - 1)
                val inX = (x + r + 1).coerceIn(0, w - 1)
                val po = pixels[y * w + outX]; val pi = pixels[y * w + inX]
                rr += channel(pi, 16) - channel(po, 16)
                gg += channel(pi, 8) - channel(po, 8)
                bb += channel(pi, 0) - channel(po, 0)
            }
        }
        // Vertical pass
        val outPixels = IntArray(w * h)
        for (x in 0 until w) {
            var a = 0; var rr = 0; var gg = 0; var bb = 0
            for (y in -r..r) {
                val cy = y.coerceIn(0, h - 1)
                val p = tmp[cy * w + x]
                a++; rr += channel(p, 16); gg += channel(p, 8); bb += channel(p, 0)
            }
            for (y in 0 until h) {
                outPixels[y * w + x] = (tmp[y * w + x] and 0xFF000000.toInt()) or
                    ((rr / a) shl 16) or ((gg / a) shl 8) or (bb / a)
                val outY = (y - r).coerceIn(0, h - 1)
                val inY = (y + r + 1).coerceIn(0, h - 1)
                val po = tmp[outY * w + x]; val pi = tmp[inY * w + x]
                rr += channel(pi, 16) - channel(po, 16)
                gg += channel(pi, 8) - channel(po, 8)
                bb += channel(pi, 0) - channel(po, 0)
            }
        }
        val blurred = Bitmap.createBitmap(outPixels, w, h, Bitmap.Config.ARGB_8888)
        work.recycle()
        // If we downscaled for the blur, bring it back to the source size.
        if (blurred.width != src.width || blurred.height != src.height) {
            val restored = Bitmap.createScaledBitmap(blurred, src.width, src.height, true)
            blurred.recycle()
            src.recycle()
            return restored
        }
        src.recycle()
        return blurred
    }
}
