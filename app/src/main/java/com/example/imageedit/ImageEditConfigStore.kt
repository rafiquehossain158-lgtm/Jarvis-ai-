package com.example.imageedit

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Private storage for the Image Editing module (FREE edition).
 * MODE_PRIVATE only — tokens stay on this device, never in code/APK/logs.
 *
 * Legacy keys from the previous paid-provider version (OpenAI/Gemini) are
 * intentionally left untouched in storage (no data deletion); they are
 * simply never read or used by the free editor anymore.
 */
object ImageEditConfigStore {

    private const val PREFS = "jarvis_image_edit"

    private const val KEY_PROVIDER = "edit_provider"
    private const val KEY_SIZE = "edit_size_label"
    private const val KEY_PRESET = "edit_preset_id"

    private const val KEY_CF_TOKEN = "edit_cloudflare_token"
    private const val KEY_CF_ACCOUNT = "edit_cloudflare_account_id"
    private const val KEY_CF_MODEL = "edit_cloudflare_model"

    /** Cloudflare free-tier daily guard (client-side cap, conservative). */
    const val CLOUDFLARE_DAILY_CAP = 8
    private const val KEY_CF_COUNT_DATE = "edit_cf_count_date"
    private const val KEY_CF_COUNT = "edit_cf_count"
    private const val KEY_CF_EXHAUSTED_DATE = "edit_cf_exhausted_date"
    private const val KEY_CF_NEURONS_USED = "edit_cf_neurons_used"
    private const val KEY_CF_PLAN_VERIFIED_DATE = "edit_cf_plan_verified_date"
    private const val KEY_CF_PLAN_ACCOUNT = "edit_cf_plan_account"

    fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun loadProvider(context: Context): EditProvider =
        EditProvider.fromId(prefs(context).getString(KEY_PROVIDER, null))

    fun loadCloudflareToken(context: Context): String =
        prefs(context).getString(KEY_CF_TOKEN, "").orEmpty()

    fun loadCloudflareAccount(context: Context): String =
        prefs(context).getString(KEY_CF_ACCOUNT, "").orEmpty()

    fun loadCloudflareModel(context: Context): String =
        prefs(context).getString(KEY_CF_MODEL, FreeProviderGuard.CLOUDFLARE_FREE_MODEL).orEmpty()
            .ifBlank { FreeProviderGuard.CLOUDFLARE_FREE_MODEL }

    fun loadSize(context: Context): EditSize =
        EditSize.fromLabel(prefs(context).getString(KEY_SIZE, null))

    fun loadPreset(context: Context): EditPreset =
        EditPreset.fromId(prefs(context).getString(KEY_PRESET, null))

    fun save(context: Context, config: ImageEditConfig, size: EditSize, preset: EditPreset) {
        prefs(context).edit().apply {
            putString(KEY_PROVIDER, config.provider.id)
            if (config.provider == EditProvider.CLOUDFLARE) {
                putString(KEY_CF_TOKEN, config.apiKey.trim())
                putString(KEY_CF_ACCOUNT, config.accountId.trim())
                putString(KEY_CF_MODEL, config.model.trim().ifBlank { FreeProviderGuard.CLOUDFLARE_FREE_MODEL })
            }
            putString(KEY_SIZE, size.label)
            putString(KEY_PRESET, preset.id)
            apply()
        }
    }

    // ----------------------------------------------------------------------
    // Daily free-quota guard (Cloudflare). Reserve before a request,
    // release it back if the request never reached the provider
    // (e.g. network failure). Quota/HTTP errors keep the reservation.
    // ----------------------------------------------------------------------

    fun cloudflareUsedToday(context: Context): Int {
        val p = prefs(context)
        return if (p.getString(KEY_CF_COUNT_DATE, "") == todayKey()) p.getInt(KEY_CF_COUNT, 0) else 0
    }

    fun cloudflareRemainingToday(context: Context): Int =
        (CLOUDFLARE_DAILY_CAP - cloudflareUsedToday(context)).coerceAtLeast(0)

    /** True once the provider reported quota exhaustion today (402/429) — requests stay off until tomorrow. */
    fun isCloudflareExhaustedToday(context: Context): Boolean =
        prefs(context).getString(KEY_CF_EXHAUSTED_DATE, "") == todayKey()

    fun markCloudflareExhaustedToday(context: Context) {
        prefs(context).edit().putString(KEY_CF_EXHAUSTED_DATE, todayKey()).apply()
    }

    /** Estimated neurons reserved today (client-side conservative estimate, see FreeProviderGuard). */
    fun cloudflareNeuronsUsedToday(context: Context): Int {
        val p = prefs(context)
        return if (p.getString(KEY_CF_COUNT_DATE, "") == todayKey()) p.getInt(KEY_CF_NEURONS_USED, 0) else 0
    }

    fun cloudflareNeuronsRemainingToday(context: Context): Int =
        (FreeProviderGuard.FREE_DAILY_NEURON_BUDGET - cloudflareNeuronsUsedToday(context)).coerceAtLeast(0)

    /**
     * Reserves one edit against BOTH guards: request-count cap and the daily
     * free NEURON budget (10,000). Refuses (false) when either is exhausted
     * or the provider latched quota-exhausted today. Fail-closed: no slot,
     * no request, no possible charge.
     */
    fun tryReserveCloudflareSlot(context: Context): Boolean {
        if (isCloudflareExhaustedToday(context)) return false
        val p = prefs(context)
        val today = todayKey()
        val sameDay = p.getString(KEY_CF_COUNT_DATE, "") == today
        val used = if (sameDay) p.getInt(KEY_CF_COUNT, 0) else 0
        val neurons = if (sameDay) p.getInt(KEY_CF_NEURONS_USED, 0) else 0
        if (used >= CLOUDFLARE_DAILY_CAP) return false
        if (neurons + FreeProviderGuard.ASSUMED_NEURONS_PER_EDIT > FreeProviderGuard.FREE_DAILY_NEURON_BUDGET) return false
        p.edit()
            .putString(KEY_CF_COUNT_DATE, today)
            .putInt(KEY_CF_COUNT, used + 1)
            .putInt(KEY_CF_NEURONS_USED, neurons + FreeProviderGuard.ASSUMED_NEURONS_PER_EDIT)
            .apply()
        return true
    }

    fun releaseCloudflareSlot(context: Context) {
        val p = prefs(context)
        val today = todayKey()
        if (p.getString(KEY_CF_COUNT_DATE, "") != today) return
        val used = p.getInt(KEY_CF_COUNT, 0)
        val neurons = p.getInt(KEY_CF_NEURONS_USED, 0)
        p.edit()
            .putInt(KEY_CF_COUNT, (used - 1).coerceAtLeast(0))
            .putInt(KEY_CF_NEURONS_USED, (neurons - FreeProviderGuard.ASSUMED_NEURONS_PER_EDIT).coerceAtLeast(0))
            .apply()
    }

    // ----------------------------------------------------------------------
    // Plan verification cache: only a VERIFIED_FREE result is cached (today,
    // per account). Blocked/unverified states are never cached as "ok".
    // ----------------------------------------------------------------------

    fun isCloudflarePlanVerifiedFreeToday(context: Context, accountId: String): Boolean {
        val p = prefs(context)
        return p.getString(KEY_CF_PLAN_VERIFIED_DATE, "") == todayKey() &&
            p.getString(KEY_CF_PLAN_ACCOUNT, "") == accountId.trim() && accountId.isNotBlank()
    }

    fun markCloudflarePlanVerifiedFree(context: Context, accountId: String) {
        prefs(context).edit()
            .putString(KEY_CF_PLAN_VERIFIED_DATE, todayKey())
            .putString(KEY_CF_PLAN_ACCOUNT, accountId.trim())
            .apply()
    }
}
