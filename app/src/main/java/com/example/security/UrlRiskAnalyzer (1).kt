package com.example.security

import java.net.URI
import java.util.Locale

data class UrlRisk(
    val normalizedUrl: String,
    val host: String,
    val level: Severity,
    /** Stable reason ids, see [SecurityReportFormatter.urlReason]. */
    val reasons: List<String>
) {
    /** The URL must not be opened at all. */
    val blocked: Boolean get() = reasons.contains("bad_scheme") || host.isEmpty()
    val isHighRisk: Boolean get() = level.weight >= Severity.HIGH.weight
}

/**
 * Offline, heuristic link checker. It cannot know whether a site is truly malicious; it only
 * flags the patterns phishing links typically use. Nothing is sent over the network.
 */
object UrlRiskAnalyzer {

    private val shorteners = setOf(
        "bit.ly", "tinyurl.com", "t.co", "goo.gl", "ow.ly", "is.gd", "buff.ly", "rebrand.ly",
        "cutt.ly", "shorturl.at", "tiny.cc", "rb.gy"
    )
    private val riskyTlds = setOf(
        "zip", "mov", "top", "xyz", "click", "country", "gq", "tk", "ml", "cf", "ga",
        "work", "loan", "rest", "support", "icu", "cam"
    )
    private val brands = listOf(
        "paypal", "google", "facebook", "instagram", "whatsapp", "microsoft", "apple", "amazon",
        "netflix", "binance", "bkash", "nagad", "daraz", "telegram", "youtube", "linkedin"
    )
    private val phishingWords = listOf(
        "login", "signin", "verify", "secure", "update", "account", "wallet", "bonus", "gift", "recover"
    )
    private val secondLevel = setOf("com", "co", "org", "net", "gov", "edu", "ac")

    private val ipv4 = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

    fun normalize(raw: String): String {
        val t = raw.trim().trim('"', '\'', '<', '>')
        if (t.isEmpty()) return ""
        return if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(t) && !t.contains("://") &&
            !t.startsWith("javascript:", true) && !t.startsWith("data:", true) &&
            !t.startsWith("file:", true) && !t.startsWith("intent:", true) && !t.startsWith("mailto:", true)
        ) {
            // "example.com:8080/x" style: treat as host:port
            "https://$t"
        } else if (t.contains("://") || t.startsWith("javascript:", true) || t.startsWith("data:", true) ||
            t.startsWith("file:", true) || t.startsWith("intent:", true) || t.startsWith("mailto:", true)
        ) {
            t
        } else {
            "https://$t"
        }
    }

    /** True when the text looks like a web address (so voice "browse x" can tell URL from search). */
    fun looksLikeUrl(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.contains(' ')) return false
        return t.startsWith("http://", true) || t.startsWith("https://", true) ||
            Regex("""^[\w-]+(\.[\w-]+)+(:\d+)?(/.*)?$""").matches(t)
    }

    fun analyze(raw: String): UrlRisk {
        val url = normalize(raw)
        val reasons = LinkedHashSet<String>()
        val lowerUrl = url.lowercase(Locale.ROOT)

        val scheme = lowerUrl.substringBefore(":", "")
        if (scheme != "http" && scheme != "https") {
            return UrlRisk(url, "", Severity.CRITICAL, listOf("bad_scheme"))
        }

        val uri = try {
            URI(url)
        } catch (e: Exception) {
            null
        }
        val host = (uri?.host ?: lowerUrl.substringAfter("://").substringBefore("/").substringAfter("@")
            .substringBefore(":")).lowercase(Locale.ROOT)
        if (host.isEmpty()) {
            return UrlRisk(url, "", Severity.CRITICAL, listOf("bad_scheme"))
        }

        val authority = lowerUrl.substringAfter("://").substringBefore("/")
        if (authority.contains("@")) reasons += "userinfo"
        if (scheme == "http" && host != "localhost") reasons += "no_https"
        if (ipv4.matches(host) || host.startsWith("[")) reasons += "ip_host"
        if (host.split('.').any { it.startsWith("xn--") }) reasons += "punycode"
        if (host in shorteners) reasons += "shortener"

        val labels = host.split('.')
        if (labels.size >= 5) reasons += "deep_subdomain"
        val tld = labels.last()
        if (tld in riskyTlds) reasons += "risky_tld"
        if (host.count { it == '-' } >= 3) reasons += "many_hyphens"
        if (url.length > 200) reasons += "long_url"

        val registrable = registrableDomain(labels)
        for (brand in brands) {
            if (host.contains(brand) && !registrable.startsWith("$brand.")) {
                reasons += "brand_lookalike"
                break
            }
        }
        val words = phishingWords.count { host.contains(it) || lowerUrl.substringAfter(host).contains(it) }
        // A brand's own domain (accounts.google.com/signin) legitimately says "account" and "signin".
        val ownBrandDomain = tld !in riskyTlds && brands.any { registrable.startsWith("$it.") }
        if (words >= 2 && "brand_lookalike" !in reasons && !ownBrandDomain) reasons += "phishing_words"

        val level = when {
            reasons.any { it in setOf("userinfo", "ip_host", "punycode", "brand_lookalike") } -> Severity.HIGH
            reasons.any { it in setOf("no_https", "shortener", "deep_subdomain", "phishing_words") } -> Severity.MEDIUM
            reasons.isNotEmpty() -> Severity.LOW
            else -> Severity.INFO
        }
        return UrlRisk(url, host, level, reasons.toList())
    }

    private fun registrableDomain(labels: List<String>): String {
        if (labels.size <= 2) return labels.joinToString(".")
        val last = labels.last()
        val prev = labels[labels.size - 2]
        val take = if (last.length == 2 && prev in secondLevel) 3 else 2
        return labels.takeLast(take).joinToString(".")
    }
}
