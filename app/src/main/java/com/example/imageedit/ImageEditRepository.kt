package com.example.imageedit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.example.device.DeviceFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * FREE-only AI image editing. Nothing is faked:
 *  - No configured free provider  -> throws with a clear bn/en explanation.
 *  - Paid model/host                 -> blocked by FreeProviderGuard *before*
 *                                         any network call; nothing is charged.
 *  - Quota (HTTP 402/429, daily cap) -> that provider is marked exhausted and
 *                                         the NEXT free provider is tried.
 *  - Provider/network error          -> the real message is surfaced.
 * A result exists only after a provider actually returned image bytes in
 * this call, and those bytes are saved to Pictures/Jarvis.
 *
 * The previous OpenAI/Gemini implementations were removed from this module
 * (paid). Their code remains in the legacy Image Creator feature, which is
 * separately blocked at the ViewModel layer — see JarvisViewModel.
 */
class ImageEditRepository(private val appContext: Context) {

    sealed class EditException(message: String) : Exception(message) {
        class NoApiKey(msg: String) : EditException(msg)
        class ProviderError(msg: String) : EditException(msg)
        class BadImage(msg: String) : EditException(msg)
        class Network(msg: String) : EditException(msg)
        class AllProvidersFailed(msg: String) : EditException(msg)
    }

    data class EditOutcome(
        val bytes: ByteArray,
        val savedUriString: String,
        val provider: EditProvider,
        val isPng: Boolean = false,
        val providerStatuses: List<String> = emptyList()
    ) {
        override fun equals(other: Any?): Boolean =
            other is EditOutcome && savedUriString == other.savedUriString && bytes.contentEquals(other.bytes)
        override fun hashCode(): Int = 31 * bytes.contentHashCode() + savedUriString.hashCode()
    }

    /**
     * Tries each free provider in [configs] order (duplicates removed).
     * [size] is accepted for UI compatibility; the verified free model
     * (Cloudflare FLUX Kontext) edits at the source image's resolution.
     */
    suspend fun edit(
        configs: List<ImageEditConfig>,
        preset: EditPreset,
        userPrompt: String,
        @Suppress("UNUSED_PARAMETER") size: EditSize,
        sourceUri: Uri
    ): EditOutcome = withContext(Dispatchers.IO) {
        val prompt = ImageEditPromptBuilder.build(preset, userPrompt)
        val uploadBytes = prepareUploadBytes(sourceUri)
        val chain = configs.distinctBy { it.provider }
        if (chain.isEmpty()) {
            throw EditException.NoApiKey(
                "FREE_PROVIDER_MISSING: কোনো ফ্রি AI Provider সেটআপ করা নেই। " +
                    "নিচের Free Provider সেকশনে Cloudflare (ফ্রি) Token/Account দিন, অথবা Local এডিট ব্যবহার করুন — Local সম্পূর্ণ ফ্রি ও অফলাইন।"
            )
        }
        val statuses = mutableListOf<String>()
        var anyConfigured = false
        for (config in chain) {
            when (config.provider) {
                EditProvider.CLOUDFLARE -> {
                    if (!FreeProviderGuard.isModelAllowed(config.provider, config.model)) {
                        statuses += "Cloudflare: ${FreeProviderGuard.blockedMessage(config.provider, config.model)}"
                        continue
                    }
                    if (!config.isConfiguredForFreeUse()) {
                        statuses += "Cloudflare: Token/Account দেওয়া হয়নি (Not configured)"
                        continue
                    }
                    anyConfigured = true
                    // ZERO-BILLING PLAN GATE (fail-closed): only a verified Workers
                    // FREE plan may spend neurons. Paid-plan or unverifiable
                    // accounts are refused BEFORE any AI request (no charge possible).
                    if (!ImageEditConfigStore.isCloudflarePlanVerifiedFreeToday(appContext, config.accountId)) {
                        when (FreeImageEditProviders.CloudflareFreeProvider.verifyFreePlan(config)) {
                            FreeImageEditProviders.CloudflareFreeProvider.PlanCheck.VERIFIED_FREE ->
                                ImageEditConfigStore.markCloudflarePlanVerifiedFree(appContext, config.accountId)
                            FreeImageEditProviders.CloudflareFreeProvider.PlanCheck.PAID_PLAN_BLOCKED -> {
                                statuses += "Cloudflare: PAID_PLAN_BLOCKED — Workers Paid (Billing) সাবস্ক্রিপশন শনাক্ত হয়েছে, তাই Request বন্ধ। কোনো টাকা কাটতে পারে না এমন গ্যারান্টি দিতে Free Plan অ্যাকাউন্ট ব্যবহার করুন।"
                                continue
                            }
                            FreeImageEditProviders.CloudflareFreeProvider.PlanCheck.UNVERIFIED_BLOCKED -> {
                                statuses += "Cloudflare: PLAN_UNVERIFIED_BLOCKED — অ্যাকাউন্টের Free/Paid প্ল্যান নিশ্চিত করা যায়নি (Billing Read অনুমতিসহ Token লাগতে পারে), তাই নিরাপত্তার জন্য Request বন্ধ। কোনো বিল হওয়ার ঝুঁকি নেওয়া হয়নি।"
                                continue
                            }
                        }
                    }
                    if (ImageEditConfigStore.isCloudflareExhaustedToday(appContext)) {
                        statuses += "Cloudflare: আজকের ফ্রি কোটা শেষ — আগামীকাল পর্যন্ত Request সম্পূর্ণ বন্ধ (কোনো Paid request পাঠানো হয়নি)"
                        continue
                    }
                    if (!ImageEditConfigStore.tryReserveCloudflareSlot(appContext)) {
                        statuses += "Cloudflare: আজকের ফ্রি নিউরন বাজেট শেষ (Free ${FreeProviderGuard.FREE_DAILY_NEURON_BUDGET} neurons/day, ধরে নেওয়া ${FreeProviderGuard.ASSUMED_NEURONS_PER_EDIT}/edit) — Request বন্ধ, Paid request পাঠানো হয়নি"
                        continue
                    }
                    try {
                        val bytes = FreeImageEditProviders.CloudflareFreeProvider.edit(config, prompt, uploadBytes)
                        if (bytes.isEmpty()) throw FreeImageEditProviders.ProviderException.Failed("Empty image returned.")
                        val saved = DeviceFiles.saveImageBytes(
                            appContext, bytes, "jarvis_free_edit_" + System.currentTimeMillis() + ".jpg"
                        )
                        return@withContext EditOutcome(bytes, saved, config.provider, isPng = false, providerStatuses = statuses.toList())
                    } catch (e: FreeImageEditProviders.ProviderException.QuotaExhausted) {
                        // Free quota is over: latch exhausted for today so NO further
                        // Cloudflare request is sent until tomorrow (no retries, no paid path).
                        ImageEditConfigStore.markCloudflareExhaustedToday(appContext)
                        statuses += "Cloudflare: ${e.message}"
                        continue // keep the reservation; try next free provider
                    } catch (e: FreeImageEditProviders.ProviderException) {
                        ImageEditConfigStore.releaseCloudflareSlot(appContext)
                        statuses += "Cloudflare: ${e.message}"
                        continue
                    }
                }
                EditProvider.POLLINATIONS -> {
                    // Blocked by design (no verified zero-cost editing model).
                    // Calling it records the status and moves the chain on —
                    // no network request, no balance touched.
                    try {
                        FreeImageEditProviders.PollinationsFreeProvider.edit(prompt, uploadBytes)
                        statuses += "Pollinations: unexpected success"
                    } catch (e: FreeImageEditProviders.ProviderException) {
                        statuses += "Pollinations: ${e.message}"
                    }
                }
            }
        }
        if (!anyConfigured) {
            throw EditException.NoApiKey(
                "FREE_PROVIDER_MISSING: কোনো ফ্রি AI Provider কনফিগার করা নেই।\n" +
                    statuses.joinToString("\n") +
                    "\nLocal Editor (সম্পূর্ণ ফ্রি, অফলাইন) ব্যবহার করুন, অথবা Cloudflare ফ্রি Token যোগ করুন।"
            )
        }
        throw EditException.AllProvidersFailed(
            "সব ফ্রি Provider ব্যর্থ/ব্লক হয়েছে — কোনো Paid fallback করা হয়নি, কোনো টাকা কাটেনি:\n" +
                statuses.joinToString("\n")
        )
    }

    /** Saves another gallery copy of an AI result. */
    suspend fun saveToGallery(bytes: ByteArray): String = withContext(Dispatchers.IO) {
        DeviceFiles.saveImageBytes(appContext, bytes, "jarvis_free_edit_" + System.currentTimeMillis() + ".jpg")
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
        } catch (_: Exception) {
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
        } catch (_: Exception) {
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

    companion object {
        const val MAX_UPLOAD_DIMENSION = 1536
    }
}
