package com.example.ai

/**
 * GLOBAL free-only policy for the whole JARVIS app (2026-12-10).
 *
 * No request in this app may be sent to a paid API model/service:
 *  - Images: OpenAI blocked in Image Creator (ViewModel) and removed from
 *    the AI Image Editor (see imageedit/FreeProviderGuard).
 *  - Video: Runway blocked in JarvisViewModel.generateVideo.
 *  - Voice: ElevenLabs blocked in VoiceEngine — device TTS (free) is used.
 *  - Chat/Agent (Gemini text): ONLY free-tier-eligible Gemini flash/lite
 *    TEXT models may be called. Pro/ultra/image/tts/live/vision models are
 *    refused before any network call. (Gemini flash text models have a
 *    server-side free quota; quota-exceeded responses rotate to the next
 *    free key/model — never to a paid model, never with billing code.)
 *
 * There is intentionally NO billing, purchase, subscription, checkout or
 * auto-upgrade code anywhere in the app. Stored keys/configs from before
 * this policy are left untouched (data preserved); only requests are refused.
 *
 * Pure Kotlin (no Android imports) so the policy is unit-testable.
 */
object PaidApiGuard {

    /** Words that disqualify a Gemini model from the free text-only allowlist. */
    private val BLOCKED_MODEL_WORDS = listOf(
        "image", "vision", "tts", "live", "audio", "pro", "ultra",
        "imagen", "embedding", "robotics", "computer", "native", "thinking"
    )

    /**
     * True only for Gemini flash / flash-lite TEXT models — the models with
     * a free tier. Everything else (pro, image generation, …) is refused.
     */
    fun isFreeEligibleGeminiTextModel(model: String): Boolean {
        val m = model.trim().lowercase().removePrefix("models/")
        if (!m.startsWith("gemini-")) return false
        if (!m.contains("-flash")) return false
        return BLOCKED_MODEL_WORDS.none { it in m }
    }

    fun geminiBlockedMessage(model: String): String =
        "PAID_BLOCKED: \"$model\" ফ্রি-টিয়ার Gemini টেক্সট মডেল নয় — FREE policy-তে ব্লক করা হয়েছে, কোনো request পাঠানো হয়নি। " +
            "Paid API disabled under FREE policy; no request was sent. (model=$model)"

    /**
     * FINAL BILLING SAFETY (2026-12-10 audit): ALL Gemini cloud generation
     * requests (REST keys AND Firebase AI Logic, every model incl. flash)
     * are BLOCKED. Rationale: even a free-tier-eligible flash model can be
     * billed when (a) the project's free quota is exhausted and (b) billing
     * is enabled on that Google Cloud project — and the client cannot
     * reliably detect either condition (billing status / remaining quota
     * are server-side). Allowed-model checks alone are therefore NOT
     * sufficient; the only billing-safe state is: no cloud request at all.
     * Chat/agent UI, settings and saved keys stay intact; every cloud call
     * site refuses before any network I/O with [GEMINI_CLOUD_BLOCKED_MESSAGE].
     * Local commands, on-device TTS and on-device image editing are unaffected.
     */
    const val GEMINI_CLOUD_BLOCKED: Boolean = true

    const val GEMINI_CLOUD_BLOCKED_MESSAGE: String =
        "BILLING_RISK_BLOCKED: Gemini Cloud সম্পূর্ণ বন্ধ (FREE/Billing-Safety policy) — কোনো request পাঠানো হয়নি, কোনো বিল হতে পারে না। " +
            "কারণ: Billing-enabled প্রজেক্টে ফ্রি কোটা শেষ হলে Flash মডেলেও বিল আসতে পারে এবং অ্যাপ তা যাচাই করতে পারে না। " +
            "লোকাল কমান্ড, ডিভাইস TTS ভয়েস ও Local Image Editor ব্যবহার করুন। " +
            "All Gemini cloud requests are blocked under the billing-safety policy; nothing was sent or charged."

    /** @return the block message if a Gemini cloud request must be refused, else null. */
    fun geminiCloudBlockReason(model: String): String? =
        if (GEMINI_CLOUD_BLOCKED) GEMINI_CLOUD_BLOCKED_MESSAGE else null

    const val RUNWAY_BLOCKED_MESSAGE: String =
        "PAID_BLOCKED: Runway Video একটি Paid API — FREE policy-তে ব্লক করা হয়েছে। কোনো request পাঠানো হয়নি, কোনো টাকা কাটেনি। " +
            "ভিডিওর জন্য এই মুহূর্তে কোনো ফ্রি ক্লাউড বিকল্প নেই (Free alternative unavailable); Local Image Editor দিয়ে ছবি এডিট করতে পারেন।"

    const val ELEVENLABS_BLOCKED_MESSAGE: String =
        "Paid API disabled: ElevenLabs (Paid) বন্ধ করা হয়েছে FREE policy-তে — ডিভাইসের ফ্রি TTS ভয়েস ব্যবহার করা হচ্ছে।"

    const val OPENAI_IMAGE_BLOCKED_MESSAGE: String =
        "PAID_BLOCKED: OpenAI Image API একটি Paid API — FREE policy-তে ব্লক করা হয়েছে। কোনো request পাঠানো হয়নি, কোনো টাকা কাটেনি। Pollinations (Free) অথবা AI Image Editor-এর Local/Cloudflare Free এডিট ব্যবহার করুন।"
}
