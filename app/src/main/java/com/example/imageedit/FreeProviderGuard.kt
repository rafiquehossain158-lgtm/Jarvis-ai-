package com.example.imageedit

/**
 * FREE-ONLY guard for the AI Image Editor. Pure Kotlin (no Android deps) so
 * the policy is unit-testable.
 *
 * Hard rules enforced here:
 *  - Only endpoints on the allowlist may ever be called by the editor.
 *  - Only models on the per-provider allowlist may ever be requested.
 *  - Known paid model families (OpenAI gpt-image/dall-e, Gemini/Imagen
 *    image models, FLUX pro/max Kontext, …) are blocked by pattern even if
 *    a user types them into a settings field.
 *  - There is NO billing, purchase, upgrade, or auto-top-up code anywhere
 *    in this module. Quota exhaustion stops requests; it never pays.
 *
 * Verified-zero-cost editing models (live-checked 2026-12-10):
 *  - Pollinations Classic `flux` + image=: IGNORES the image (makes a new
 *    picture) — not an editor, excluded.
 *  - Pollinations Classic `kontext`: server returns 403 without a Pollen
 *    API key — excluded from classic.
 *  - Pollinations Gen API: requires a Pollen key; kontext-class editing
 *    models consume Pollen balance — a free account alone does NOT make
 *    them zero-cost, so NO Gen model is on the verified-zero-cost list.
 *  - Gemini image models: official pricing says Free Tier "Not available"
 *    (quota 0) — blocked.
 *  - Cloudflare Workers AI `@cf/black-forest-labs/flux-1-kontext-dev` runs
 *    on the account's daily FREE neuron allocation (no per-request billing
 *    in code; client-side daily cap stops us before exhausting it).
 */
object FreeProviderGuard {

    /** Hosts the free editor is allowed to talk to. Everything else is refused. */
    val ALLOWED_HOSTS: Set<String> = setOf(
        "api.cloudflare.com"
        // gen.pollinations.ai is intentionally NOT listed: no zero-cost
        // editing model could be verified there (see class doc).
    )

    /** Paid model families — blocked by substring pattern, case-insensitive. */
    private val PAID_MODEL_PATTERNS: List<String> = listOf(
        "gpt-image", "dall-e", "dalle",
        "gemini", "imagen", "nano-banana", "nanobanana",
        "flux-1-kontext-pro", "flux-kontext-pro", "kontext-pro", "kontext-max",
        "flux-1.1-pro", "flux-1-pro", "seedream", "ideogram", "recraft",
        "stable-diffusion-3", "sdxl", "sd3"
    )

    /** The single verified free-allocation editing model (Cloudflare free neurons). */
    const val CLOUDFLARE_FREE_MODEL = "@cf/black-forest-labs/flux-1-kontext-dev"

    /** Per-provider model allowlists. Empty = nothing verified zero-cost. */
    fun allowedModels(provider: EditProvider): Set<String> = when (provider) {
        EditProvider.CLOUDFLARE -> setOf(CLOUDFLARE_FREE_MODEL)
        EditProvider.POLLINATIONS -> emptySet()
    }

    fun isPaidFamilyModel(model: String): Boolean {
        val m = model.lowercase()
        return PAID_MODEL_PATTERNS.any { it in m }
    }

    fun isModelAllowed(provider: EditProvider, model: String): Boolean {
        val clean = model.trim()
        if (clean.isBlank()) return false
        if (isPaidFamilyModel(clean)) return false
        return clean.lowercase() in allowedModels(provider).map { it.lowercase() }
    }

    fun isHostAllowed(url: String): Boolean {
        val host = extractHost(url)?.lowercase() ?: return false
        return host in ALLOWED_HOSTS
    }

    private fun extractHost(url: String): String? {
        val afterScheme = url.substringAfter("://", "")
        if (afterScheme.isBlank()) return null
        return afterScheme.substringBefore("/").substringBefore(":").substringBefore("?")
    }

    // ----------------------------------------------------------------------
    // Cloudflare plan gate (ZERO-BILLING). Official Workers AI pricing:
    // 10,000 neurons/day free on BOTH plans; ABOVE that, a Workers PAID
    // (billing-enabled) account is charged $0.011/1,000 neurons, while a
    // Workers FREE account simply fails with an error. The client cannot
    // assume the account's plan — it must verify via
    // GET /accounts/{id}/subscriptions (requires Billing Read) and FAIL
    // CLOSED when verification is impossible (paid plan OR unverified).
    // ----------------------------------------------------------------------

    /** Daily free neuron allocation included on every Workers plan (official). */
    const val FREE_DAILY_NEURON_BUDGET = 10_000

    /**
     * Conservative assumed neuron cost of ONE edit, used by the client-side
     * budget guard. Cloudflare does not publish a kontext-dev per-image
     * neuron figure; comparable FLUX models cost ~19 neurons per 512px tile
     * per step → a 1536px, 20-step edit is ≲3,600 neurons. We assume 5,000
     * (upper bound) so at most 2 edits/day fit the free allocation even if
     * the server estimate is off. This is defense-in-depth: the plan gate
     * above is the primary zero-billing guarantee.
     */
    const val ASSUMED_NEURONS_PER_EDIT = 5_000

    /** True if a Cloudflare subscription looks like a billing-enabled Workers Paid plan. */
    fun isPaidWorkersSubscription(ratePlanId: String, price: Double, state: String): Boolean {
        val id = ratePlanId.uppercase()
        val st = state.lowercase()
        val activeStates = setOf("paid", "provisioned", "trial", "active", "awaitingpayment")
        val isWorkers = id.contains("WORKERS")
        val isPaidPlan = id == "WORKERS_PAID" || (isWorkers && price > 0.0)
        return isWorkers && isPaidPlan && (st in activeStates || price > 0.0)
    }

    /** Bn/English explanation when a request is refused by policy (never a fake result). */
    fun blockedMessage(provider: EditProvider, model: String): String {
        val paid = isPaidFamilyModel(model)
        return if (paid) {
            "PAID_BLOCKED: \"$model\" একটি Paid মডেল — এই ফ্রি এডিটরে ব্লক করা হয়েছে। কোনো টাকা খরচ করা হয়নি। " +
                "($model is a paid model and is blocked in this free editor. Nothing was charged.)"
        } else when (provider) {
            EditProvider.POLLINATIONS ->
                "ZERO_COST_UNVERIFIED: Pollinations-এ যাচাইকৃত Zero-Cost ইমেজ-এডিটিং মডেল নেই " +
                    "(Classic kontext-এ key লাগে, Gen API Pollen ব্যালেন্স কাটে, Classic flux ছবি এডিট না করে নতুন ছবি বানায়)। " +
                    "তাই Pollinations provider বন্ধ রাখা হয়েছে — কোনো request পাঠানো হয়নি, কোনো খরচ হয়নি।"
            EditProvider.CLOUDFLARE ->
                "MODEL_NOT_ALLOWED: \"${model}\" Cloudflare-এর যাচাইকৃত ফ্রি মডেল নয়। অনুমোদিত মডেল: $CLOUDFLARE_FREE_MODEL"
        }
    }
}
