package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.imageedit.local.LocalImageOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * On-device (Robolectric) tests for the FREE local editor operations.
 * Bitmap pixel rendering is shadow-backed; assertions focus on geometry
 * and non-crash behaviour of each real op (crop/resize/adjust/filter/
 * sharpen/blur/enhance), which is what CI can verify without a device.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LocalImageOpsTest {

    private fun sampleBitmap(w: Int = 64, h: Int = 48): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        for (y in 0 until h) {
            for (x in 0 until w) {
                bmp.setPixel(x, y, Color.rgb(x * 255 / w, y * 255 / h, 128))
            }
        }
        return bmp
    }

    @Test
    fun centerCropSquare() {
        val out = LocalImageOps.centerCropRatio(sampleBitmap(), LocalImageOps.CropOption.SQUARE)
        assertEquals(48, out.width)
        assertEquals(48, out.height)
    }

    @Test
    fun centerCropPortrait916() {
        val out = LocalImageOps.centerCropRatio(sampleBitmap(64, 48), LocalImageOps.CropOption.PORTRAIT_9_16)
        assertEquals(27, out.width) // 48 * 9/16 = 27
        assertEquals(48, out.height)
    }

    @Test
    fun resizeCapsLongEdge() {
        val out = LocalImageOps.resizeMaxDimension(sampleBitmap(128, 64), 64)
        assertEquals(64, out.width)
        assertEquals(32, out.height)
    }

    @Test
    fun adjustmentsAndFiltersDoNotCrashAndKeepSize() {
        val ops: List<(Bitmap) -> Bitmap> = listOf(
            { LocalImageOps.adjust(it, 20f, 10f, 30f) },
            { LocalImageOps.adjust(it, -40f, -20f, -50f) },
            { LocalImageOps.applyFilter(it, LocalImageOps.LocalFilter.GRAYSCALE) },
            { LocalImageOps.applyFilter(it, LocalImageOps.LocalFilter.SEPIA) },
            { LocalImageOps.applyFilter(it, LocalImageOps.LocalFilter.VIVID) },
            { LocalImageOps.applyFilter(it, LocalImageOps.LocalFilter.VINTAGE) },
            { LocalImageOps.applyFilter(it, LocalImageOps.LocalFilter.WARM) },
            { LocalImageOps.applyFilter(it, LocalImageOps.LocalFilter.COOL) },
            { LocalImageOps.applyFilter(it, LocalImageOps.LocalFilter.MONO) },
            { LocalImageOps.sharpen(it, 50f) },
            { LocalImageOps.boxBlur(it, 3) },
            { LocalImageOps.autoEnhance(it) }
        )
        for (op in ops) {
            val out = op(sampleBitmap())
            assertEquals(64, out.width)
            assertEquals(48, out.height)
            assertTrue(out.config == Bitmap.Config.ARGB_8888)
        }
    }

    @Test
    fun fullPlanPipeline() {
        val plan = LocalImageOps.LocalEditPlan(
            crop = LocalImageOps.CropOption.SQUARE,
            maxDimension = 1024,
            rotationDegrees = 0,
            brightness = 10f,
            contrast = 5f,
            saturation = 15f,
            sharpness = 20f,
            filter = LocalImageOps.LocalFilter.VIVID,
            effectBlurRadius = 0,
            autoEnhance = true,
            backgroundMode = LocalImageOps.BackgroundMode.NONE
        )
        val out = LocalImageOps.applyPlan(sampleBitmap(80, 60), plan)
        assertEquals(60, out.width)
        assertEquals(60, out.height)
    }

    @Test
    fun identityPlanDetected() {
        val plan = LocalImageOps.LocalEditPlan()
        assertTrue(plan.isIdentity)
        assertTrue(!plan.needsSegmentation)
    }
}
