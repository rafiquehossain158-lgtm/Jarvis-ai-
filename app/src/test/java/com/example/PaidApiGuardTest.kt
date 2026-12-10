package com.example

import com.example.ai.PaidApiGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Global FREE-only policy: only Gemini flash/lite TEXT models may be called.
 * Paid-tier models (pro/ultra) and all image/tts/live/vision variants blocked.
 */
class PaidApiGuardTest {

    @Test
    fun freeEligibleTextModelsPass() {
        val ok = listOf(
            "gemini-3.8-flash",
            "gemini-3.5-flash-lite",
            "gemini-2.5-flash",
            "gemini-2.5-flash-lite",
            "gemini-2.0-flash",
            "models/gemini-2.5-flash-lite"
        )
        ok.forEach { assertTrue(it, PaidApiGuard.isFreeEligibleGeminiTextModel(it)) }
    }

    @Test
    fun paidOrNonTextModelsBlocked() {
        val blocked = listOf(
            "gemini-2.5-pro",
            "gemini-3.1-pro-preview",
            "gemini-2.5-flash-image",
            "gemini-2.5-flash-preview-image",
            "gemini-3.1-flash-image",
            "gemini-2.0-flash-live-001",
            "gemini-2.5-flash-tts",
            "gemini-embedding-001",
            "text-embedding-004",
            "gpt-4o",
            "imagen-4.0-generate-001",
            ""
        )
        blocked.forEach { assertFalse(it, PaidApiGuard.isFreeEligibleGeminiTextModel(it)) }
    }

    @Test
    fun geminiCloudFullyBlockedEvenForFlashModels() {
        // FINAL BILLING SAFETY: flash allowlist is NOT sufficient — a billing-enabled
        // project can be charged once free quota ends, and the client cannot detect it.
        assertTrue(PaidApiGuard.GEMINI_CLOUD_BLOCKED)
        val models = listOf(
            "gemini-3.8-flash", "gemini-3.5-flash-lite", "gemini-2.5-flash",
            "gemini-2.5-flash-lite", "gemini-2.0-flash", "gemini-2.5-pro"
        )
        models.forEach { model ->
            val reason = PaidApiGuard.geminiCloudBlockReason(model)
            assertTrue("$model must be cloud-blocked", reason != null && reason.contains("BILLING_RISK_BLOCKED"))
        }
        assertTrue(PaidApiGuard.GEMINI_CLOUD_BLOCKED_MESSAGE.contains("কোনো request পাঠানো হয়নি"))
    }

    @Test
    fun blockedMessagesStateNoCharge() {
        assertTrue(PaidApiGuard.RUNWAY_BLOCKED_MESSAGE.contains("PAID_BLOCKED"))
        assertTrue(PaidApiGuard.OPENAI_IMAGE_BLOCKED_MESSAGE.contains("PAID_BLOCKED"))
        assertTrue(PaidApiGuard.geminiBlockedMessage("gemini-2.5-pro").contains("PAID_BLOCKED"))
    }
}
