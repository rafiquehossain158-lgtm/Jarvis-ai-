package com.example.imageedit

/**
 * AI Image Editing module — models & prompt building.
 *
 * This is a self-contained, additive module. It does not modify the existing
 * Image Creator / text-to-image flow. A result is only ever produced from a
 * real provider response: if no API key is configured, or the provider call
 * fails, the UI shows the real error — never a fake/demo edited image.
 */

enum class EditPreset(
    val id: String,
    val labelEn: String,
    val labelBn: String,
    /** English edit instruction sent to the image model (models follow EN instructions best). */
    val instructionEn: String,
    /** Bengali hint shown in the UI. */
    val hintBn: String
) {
    CUSTOM(
        id = "custom",
        labelEn = "Custom Edit",
        labelBn = "কাস্টম এডিট",
        instructionEn = "Edit this image according to the user's instruction. Keep the subject recognizable and natural.",
        hintBn = "নিজের মতো লিখুন — ছবিতে কী বদলাতে চান"
    ),
    BACKGROUND_REMOVE(
        id = "bg_remove",
        labelEn = "Remove Background",
        labelBn = "ব্যাকগ্রাউন্ড সরান",
        instructionEn = "Remove the background completely and replace it with a clean, solid white background. Keep only the main subject, sharp edges, photorealistic.",
        hintBn = "সাদা ব্যাকগ্রাউন্ডে শুধু মূল বিষয়টি থাকবে"
    ),
    BACKGROUND_REPLACE(
        id = "bg_replace",
        labelEn = "Replace Background",
        labelBn = "ব্যাকগ্রাউন্ড বদলান",
        instructionEn = "Replace the background with the scene/environment described by the user. Keep the main subject unchanged, same pose, lighting and perspective, seamlessly blended.",
        hintBn = "প্রম্পটে লিখুন কোন ব্যাকগ্রাউন্ড চান"
    ),
    OBJECT_REMOVE(
        id = "object_remove",
        labelEn = "Remove Object",
        labelBn = "অবজেক্ট সরান",
        instructionEn = "Remove the object/person/element described by the user from this image and fill the area naturally with matching background texture and lighting. Keep everything else unchanged.",
        hintBn = "প্রম্পটে লিখুন কোন অবজেক্টটি সরাতে চান"
    ),
    OUTFIT_CHANGE(
        id = "outfit_change",
        labelEn = "Change Outfit",
        labelBn = "পোশাক বদলান",
        instructionEn = "Change the person's outfit/clothing to what the user describes. Keep the same person, face, pose, body shape and background; only the clothing changes, photorealistic fabric and fit.",
        hintBn = "প্রম্পটে লিখুন কোন পোশাক পরাতে চান"
    ),
    OBJECT_ADD(
        id = "object_add",
        labelEn = "Add Object",
        labelBn = "অবজেক্ট যোগ করুন",
        instructionEn = "Add the object/element described by the user into this image naturally: correct perspective, lighting, shadows and scale. Keep everything else unchanged.",
        hintBn = "প্রম্পটে লিখুন কী যোগ করতে চান"
    ),
    ENHANCE(
        id = "enhance",
        labelEn = "Photo Enhance",
        labelBn = "ফটো ইম্প্রুভ",
        instructionEn = "Enhance this photo: sharper details, better lighting and colors, remove noise and blur, professional photography quality. Do not change the subject, face, pose or composition.",
        hintBn = "শার্পনেস, আলো ও রঙ উন্নত হবে"
    ),
    STYLE(
        id = "style",
        labelEn = "Style Transform",
        labelBn = "স্টাইল ট্রান্সফর্ম",
        instructionEn = "Transform this image into the artistic style described by the user, keeping the same subject, composition and recognizable identity.",
        hintBn = "যেমন: Anime, Cartoon, Oil Painting, Cyberpunk…"
    );

    fun label(bn: Boolean): String = if (bn) labelBn else labelEn
    fun hint(bn: Boolean): String = if (bn) hintBn else instructionEn

    companion object {
        fun fromId(id: String?): EditPreset = entries.firstOrNull { it.id == id } ?: CUSTOM
    }
}

enum class EditSize(val label: String, val openAiSize: String) {
    AUTO("Auto", ""),
    SQUARE_1_1("1:1 (1024)", "1024x1024"),
    LANDSCAPE_16_9("16:9 (1536×864)", "1536x864"),
    PORTRAIT_9_16("9:16 (864×1536)", "864x1536"),
    LANDSCAPE_4_3("4:3 (1152×864)", "1152x864"),
    PORTRAIT_3_4("3:4 (864×1152)", "864x1152");

    companion object {
        fun fromLabel(label: String?): EditSize = entries.firstOrNull { it.label == label } ?: AUTO
    }
}

object ImageEditPromptBuilder {

    /**
     * Builds the final instruction sent to the image-edit provider.
     * The user's own words (Bengali or English) are passed through verbatim —
     * modern image-edit models understand Bengali prompts directly.
     */
    fun build(preset: EditPreset, userPrompt: String): String {
        val user = userPrompt.trim()
        return when (preset) {
            EditPreset.CUSTOM ->
                if (user.isBlank()) preset.instructionEn else "$user. Keep the main subject recognizable and the result natural."
            EditPreset.ENHANCE ->
                if (user.isBlank()) preset.instructionEn else "${preset.instructionEn} User request: $user"
            else ->
                if (user.isBlank()) preset.instructionEn else "${preset.instructionEn} User request: $user"
        }
    }

    /** Presets that are meaningless without the user specifying a target. */
    fun requiresUserPrompt(preset: EditPreset): Boolean =
        preset == EditPreset.BACKGROUND_REPLACE || preset == EditPreset.OBJECT_REMOVE ||
            preset == EditPreset.STYLE || preset == EditPreset.OUTFIT_CHANGE ||
            preset == EditPreset.OBJECT_ADD
}

/**
 * FREE-ONLY providers for the AI Image Editor. Paid providers were removed
 * from this enum entirely (no OpenAI, no Gemini image): a stored legacy id
 * ("openai"/"gemini") resolves to CLOUDFLARE here, and [FreeProviderGuard]
 * additionally blocks every paid model family by pattern. There is no
 * billing/purchase code path in this module.
 */
enum class EditProvider(val id: String, val labelEn: String, val labelBn: String) {
    CLOUDFLARE("cloudflare", "Cloudflare Workers AI (Free)", "Cloudflare Workers AI (ফ্রি)"),
    POLLINATIONS("pollinations", "Pollinations (Zero-Cost যাচাই বাকি)", "Pollinations (Zero-Cost যাচাই বাকি)");

    fun label(bn: Boolean): String = if (bn) labelBn else labelEn

    companion object {
        /** Fallback chain order: try each free provider in turn, never a paid one. */
        val FREE_CHAIN: List<EditProvider> = listOf(CLOUDFLARE, POLLINATIONS)

        fun fromId(id: String?): EditProvider = entries.firstOrNull { it.id == id } ?: CLOUDFLARE
    }
}

/**
 * Configuration for one free edit request. The token is supplied by the UI
 * from private on-device storage only — never hard-coded, never logged,
 * and never sent anywhere except the provider's allowlisted host.
 */
data class ImageEditConfig(
    val provider: EditProvider = EditProvider.CLOUDFLARE,
    /** Cloudflare API token (free account). Unused for Pollinations (blocked). */
    val apiKey: String = "",
    /** Cloudflare account id (free account). */
    val accountId: String = "",
    /** Must pass [FreeProviderGuard.isModelAllowed]; defaults to the verified free model. */
    val model: String = FreeProviderGuard.CLOUDFLARE_FREE_MODEL
) {
    fun hasKey(): Boolean = apiKey.isNotBlank()
    fun isConfiguredForFreeUse(): Boolean = when (provider) {
        EditProvider.CLOUDFLARE -> apiKey.isNotBlank() && accountId.isNotBlank() &&
            FreeProviderGuard.isModelAllowed(provider, model)
        EditProvider.POLLINATIONS -> false // no verified zero-cost editing model
    }
}
