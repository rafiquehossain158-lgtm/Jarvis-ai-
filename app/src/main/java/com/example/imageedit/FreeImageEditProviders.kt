package com.example.imageedit

import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * FREE image-edit providers for the AI Image Editor.
 *
 *  - [CloudflareFreeProvider]: Workers AI `flux-1-kontext-dev` on the
 *    account's daily free neuron allocation. Token/account come from the
 *    user's own FREE Cloudflare account (stored privately on-device).
 *    This code contains no billing, purchase, upgrade or payment path;
 *    the daily client-side cap (see ImageEditConfigStore) stops requests
 *    before the free allocation is exhausted.
 *  - [PollinationsFreeProvider]: implemented as a *blocked* provider.
 *    Live verification (2026-12-10) showed: Classic `kontext` returns 403
 *    without a Pollen key, Classic `flux`+image ignores the source image
 *    (generates a new picture — a fake edit), and the Gen API edits API
 *    requires a Pollen key whose kontext-class models consume balance.
 *    No zero-cost editing model could be verified, so this provider
 *    refuses before any network call. If Pollinations ever documents a
 *    truly zero-cost editing model, add it to FreeProviderGuard's
 *    allowlist and this gate opens deliberately — never automatically.
 *
 * No provider here ever fabricates a result: a returned ByteArray always
 * came from the provider's real response in this call.
 */
object FreeImageEditProviders {

    sealed class ProviderException(message: String) : Exception(message) {
        /** HTTP 402/429 or quota/credit exhaustion — caller tries the NEXT free provider. */
        class QuotaExhausted(message: String) : ProviderException(message)
        /** HTTP 401/403 — key/token invalid or missing permission. */
        class Auth(message: String) : ProviderException(message)
        /** Paid model / non-zero-cost model blocked by FreeProviderGuard. */
        class Blocked(message: String) : ProviderException(message)
        /** Other provider/HTTP/network failure with the real server message when available. */
        class Failed(message: String) : ProviderException(message)
    }

    private fun openConnection(url: String, method: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 30_000
            readTimeout = 240_000
            instanceFollowRedirects = true
        }

    private fun readBody(conn: HttpURLConnection, limit: Int = 1200): String = try {
        val stream = if (conn.responseCode >= 400) conn.errorStream else conn.inputStream
        stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            .replace(Regex("\\s+"), " ").take(limit)
    } catch (_: Exception) {
        ""
    }

    private fun isQuotaSignal(code: Int, body: String): Boolean {
        if (code == 402 || code == 429) return true
        val b = body.lowercase()
        return "resource_exhausted" in b || "quota" in b || "rate limit" in b ||
            "rate_limit" in b || "too many requests" in b || "insufficient" in b ||
            "free limit" in b || "daily limit" in b || "credits" in b
    }

    // ----------------------------------------------------------------------
    // Cloudflare Workers AI (free daily neuron allocation)
    // ----------------------------------------------------------------------
    object CloudflareFreeProvider {

        const val MODEL = FreeProviderGuard.CLOUDFLARE_FREE_MODEL

        /** Result of the fail-closed account-plan verification (zero-billing gate). */
        enum class PlanCheck { VERIFIED_FREE, PAID_PLAN_BLOCKED, UNVERIFIED_BLOCKED }

        /**
         * Verifies via GET /accounts/{id}/subscriptions (needs Billing Read)
         * that the account has NO active Workers Paid subscription.
         * FAIL-CLOSED: any doubt (401/403/network/parse) = UNVERIFIED_BLOCKED
         * and the caller must not send an AI request. On a Workers Free
         * account exceeding the free neurons merely errors (no billing);
         * on Workers Paid it would be charged — hence this gate runs first.
         */
        fun verifyFreePlan(config: ImageEditConfig): PlanCheck {
            val accountId = config.accountId.trim()
            val token = config.apiKey.trim()
            if (accountId.isBlank() || token.isBlank()) return PlanCheck.UNVERIFIED_BLOCKED
            val url = "https://api.cloudflare.com/client/v4/accounts/$accountId/subscriptions"
            if (!FreeProviderGuard.isHostAllowed(url)) return PlanCheck.UNVERIFIED_BLOCKED
            val conn = openConnection(url, "GET")
            conn.setRequestProperty("Authorization", "Bearer $token")
            return try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    conn.disconnect()
                    return PlanCheck.UNVERIFIED_BLOCKED
                }
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val result = JSONObject(text).optJSONArray("result")
                if (result == null) {
                    PlanCheck.UNVERIFIED_BLOCKED
                } else {
                    var paid = false
                    for (i in 0 until result.length()) {
                        val sub = result.optJSONObject(i) ?: continue
                        val ratePlan = sub.optJSONObject("rate_plan")
                        val planId = ratePlan?.optString("id").orEmpty()
                        val price = sub.optDouble("price", 0.0)
                        val state = sub.optString("state")
                        if (FreeProviderGuard.isPaidWorkersSubscription(planId, price, state)) {
                            paid = true
                            break
                        }
                    }
                    if (paid) PlanCheck.PAID_PLAN_BLOCKED else PlanCheck.VERIFIED_FREE
                }
            } catch (_: Exception) {
                PlanCheck.UNVERIFIED_BLOCKED
            } finally {
                conn.disconnect()
            }
        }

        /**
         * Edits [jpegBytes] with [prompt].
         * @throws ProviderException subtypes — never returns fake bytes.
         */
        fun edit(config: ImageEditConfig, prompt: String, jpegBytes: ByteArray): ByteArray {
            val model = config.model.trim().ifBlank { MODEL }
            if (!FreeProviderGuard.isModelAllowed(EditProvider.CLOUDFLARE, model)) {
                throw ProviderException.Blocked(FreeProviderGuard.blockedMessage(EditProvider.CLOUDFLARE, model))
            }
            val accountId = config.accountId.trim()
            val token = config.apiKey.trim()
            if (accountId.isBlank() || token.isBlank()) {
                throw ProviderException.Auth(
                    "API_KEY_MISSING: Cloudflare Account ID ও API Token দিন (নিচের Free Provider সেকশনে)। " +
                        "ফ্রি Cloudflare অ্যাকাউন্ট থেকে Token বানান — Billing চালু করার দরকার নেই।"
                )
            }
            val url = "https://api.cloudflare.com/client/v4/accounts/$accountId/ai/run/$model"
            if (!FreeProviderGuard.isHostAllowed(url)) {
                throw ProviderException.Blocked(FreeProviderGuard.blockedMessage(EditProvider.CLOUDFLARE, model))
            }
            val b64Image = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
            val body = JSONObject().apply {
                put("prompt", prompt)
                put("image", b64Image)
                put("input_image", b64Image)
                put("steps", 20)
                put("guidance", 3.5)
            }
            val conn = openConnection(url, "POST")
            conn.doOutput = true
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Content-Type", "application/json")
            try {
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val text = readBody(conn)
                if (code !in 200..299) {
                    when {
                        isQuotaSignal(code, text) -> throw ProviderException.QuotaExhausted(
                            "Cloudflare ফ্রি কোটা/রেট লিমিট শেষ (HTTP $code): ${text.take(250)} — পরের ফ্রি Provider চেষ্টা করা হচ্ছে।"
                        )
                        code == 401 || code == 403 -> throw ProviderException.Auth(
                            "Cloudflare Token গ্রহণ করা হয়নি (HTTP $code): ${text.take(250)} Token Permissions/IP ঠিক করে আবার চেষ্টা করুন।"
                        )
                        else -> throw ProviderException.Failed("Cloudflare edit failed (HTTP $code): ${text.take(300)}")
                    }
                }
                return extractImageBytes(text)
            } catch (e: ProviderException) {
                throw e
            } catch (e: Exception) {
                throw ProviderException.Failed("Network/API error: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                conn.disconnect()
            }
        }

        /** Parses the several documented response shapes defensively; throws if no image. */
        private fun extractImageBytes(text: String): ByteArray {
            val root = try {
                JSONObject(text)
            } catch (e: Exception) {
                throw ProviderException.Failed("Cloudflare returned a non-JSON response.")
            }
            // Error envelope inside a 200? {"success":false,"errors":[...]}
            if (root.has("success") && !root.optBoolean("success", true)) {
                val errs = root.optJSONArray("errors")
                val msg = if (errs != null && errs.length() > 0) errs.getJSONObject(0).optString("message") else "unknown error"
                if (isQuotaSignal(429, msg)) throw ProviderException.QuotaExhausted("Cloudflare quota: $msg".take(300))
                throw ProviderException.Failed("Cloudflare error: $msg".take(300))
            }
            val result = root.optJSONObject("result")
            val candidates = listOfNotNull(
                result?.optString("image"),
                result?.optJSONArray("images")?.optString(0),
                root.optString("image")
            )
            val b64 = candidates.firstOrNull { it.isNotBlank() }.orEmpty()
            if (b64.isBlank()) {
                throw ProviderException.Failed("Cloudflare response had no edited image data.")
            }
            return try {
                Base64.decode(b64.substringAfter(",").trim(), Base64.DEFAULT)
            } catch (e: Exception) {
                throw ProviderException.Failed("Cloudflare returned invalid image data.")
            }
        }
    }

    // ----------------------------------------------------------------------
    // Pollinations — BLOCKED pending a verified zero-cost editing model
    // ----------------------------------------------------------------------
    object PollinationsFreeProvider {

        /**
         * Deliberately refuses before any network I/O. See the file-level
         * documentation for the live-verification evidence. The fallback
         * chain treats this as an unavailable provider and reports it.
         */
        fun edit(prompt: String, jpegBytes: ByteArray): ByteArray {
            throw ProviderException.Blocked(
                FreeProviderGuard.blockedMessage(EditProvider.POLLINATIONS, "pollinations-gen")
            )
        }

        val statusBn: String =
            "Pollinations: Zero-Cost এডিটিং মডেল যাচাই করা যায়নি — বন্ধ (কোনো খরচ/ব্যালেন্স কাটা হবে না)"
        val statusEn: String =
            "Pollinations: no verified zero-cost editing model — disabled (no charge, no balance used)"
    }
}
