package com.example.agent

import com.example.browser.BrowserController
import com.example.data.prefs.AppLanguage
import com.example.security.DeviceSecurityAuditor
import com.example.security.SecurityReport
import com.example.security.SecurityReportFormatter
import com.example.security.UrlRiskAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder

/** What the agent may do on the phone outside the browser. Implemented by the ViewModel. */
interface AgentDeviceBridge {
    suspend fun openApp(name: String): String
    suspend fun saveNote(title: String, content: String): String
    suspend fun scheduleReminder(title: String, minutes: Int): String
    fun deviceSummary(): String
}

data class ConfirmText(val title: String, val detail: String, val risk: Risk)

/** Result of the safety check that runs BEFORE a tool is executed. */
data class Assessment(val blocked: String? = null, val confirm: ConfirmText? = null)

data class ToolOutcome(val text: String, val isError: Boolean = false)

class Toolbox(
    private val browser: BrowserController,
    private val auditor: DeviceSecurityAuditor,
    private val bridge: AgentDeviceBridge,
    private val language: () -> AppLanguage,
    /** Whether app names may be included in tool results that are sent to the AI. */
    private val shareDeviceDetails: () -> Boolean,
    private val onSecurityReport: (SecurityReport) -> Unit
) {

    fun describe(): String = """
- web_search {"query":"..."}: search the web in the in-app browser, returns the results page.
- browser_open {"url":"https://..."}: open a website; returns the page content.
- browser_read {}: read the current page again (text + numbered elements).
- browser_click {"index":N}: click element [N] from the latest page content.
- browser_type {"index":N,"text":"...","submit":false}: type into input [N]; submit=true presses enter/submits the form.
- browser_scroll {"direction":"down"|"up"}: scroll the page, returns updated content.
- browser_back {}: go back one page.
- security_scan {}: audit this phone's security settings and permissions (read-only).
- check_url {"url":"..."}: offline safety check of a link (phishing signs).
- open_app {"name":"..."}: open an installed app on the phone.
- device_status {}: battery, storage, network summary.
- create_note {"title":"...","content":"..."}: save a note.
- set_reminder {"title":"...","minutes":N}: set a reminder N minutes from now.
- finish {"answer":"..."}: end the task and give the final answer.
""".trimIndent()

    private fun tr(bn: String, hi: String, en: String): String = when (language()) {
        AppLanguage.BENGALI -> bn
        AppLanguage.HINDI -> hi
        AppLanguage.ENGLISH -> en
    }

    // ------------------------------------------------------------------ safety policy

    // English words are matched as whole words ("pay" must not fire on "display").
    private val sensitiveEnglish = Regex(
        """\b(pay|payment|buy|purchase|checkout|place order|order now|confirm order|complete order|""" +
            """transfer|send money|donate|subscribe|delete|remove account|deactivate|sign up|register|""" +
            """post|publish|send|submit|install|download|allow|agree|accept all|unlock|withdraw|cash out)\b""",
        RegexOption.IGNORE_CASE
    )
    private val sensitiveIndic = listOf(
        "কিনুন", "অর্ডার", "পেমেন্ট", "পাঠান", "মুছে", "ডিলিট", "সাবমিট", "ইনস্টল", "ডাউনলোড", "নিবন্ধন",
        "खरीदें", "ऑर्डर", "भुगतान", "भेजें", "हटाएं", "सबमिट", "इंस्टॉल", "डाउनलोड"
    )

    private fun isSensitiveLabel(label: String): Boolean =
        sensitiveEnglish.containsMatchIn(label) || sensitiveIndic.any { label.contains(it) }

    private val searchWords = listOf("search", "query", "find", "খুঁজ", "সার্চ", "खोज")
    private val cardLike = Regex("""(?:\d[ -]?){13,19}""")

    fun assess(call: ToolCall): Assessment {
        val a = call.args
        return when (call.tool) {
            "browser_open" -> assessUrl(a.optString("url"))
            "browser_click" -> {
                val idx = a.optInt("index", -1)
                val el = browser.elementAt(idx)
                    ?: return Assessment(blocked = "unknown element $idx; call browser_read first")
                if (isSensitiveLabel(el.label)) {
                    Assessment(
                        confirm = ConfirmText(
                            tr("সংবেদনশীল ক্লিক", "संवेदनशील क्लिक", "Sensitive click"),
                            tr(
                                "জার্ভিস এই বোতামে ক্লিক করতে চায়: \"${el.label}\"\nসাইট: ${browser.state.value.url.take(80)}",
                                "जार्विस इस बटन पर क्लिक करना चाहता है: \"${el.label}\"\nसाइट: ${browser.state.value.url.take(80)}",
                                "Jarvis wants to click: \"${el.label}\"\nSite: ${browser.state.value.url.take(80)}"
                            ),
                            Risk.HIGH
                        )
                    )
                } else {
                    // A harmless label can hide a link to a phishing site, so check the target too.
                    // javascript:/mailto: hrefs are ignored here (the browser refuses them anyway).
                    val linkRisk = if (el.href.startsWith("http", ignoreCase = true)) assessUrl(el.href).confirm else null
                    Assessment(confirm = linkRisk)
                }
            }
            "browser_type" -> {
                val idx = a.optInt("index", -1)
                val el = browser.elementAt(idx)
                    ?: return Assessment(blocked = "unknown element $idx; call browser_read first")
                val text = a.optString("text")
                when {
                    el.sensitive ->
                        Assessment(blocked = "field [$idx] is a password/card/OTP style field; never fill it. Ask the user to type it themselves.")
                    !el.isTextInput ->
                        Assessment(blocked = "element [$idx] is not a text field")
                    cardLike.containsMatchIn(text) ->
                        Assessment(blocked = "the text looks like a card or account number; never type those")
                    else -> {
                        val searchLike = el.type == "search" || searchWords.any { el.label.lowercase().contains(it) }
                        if (a.optBoolean("submit", false) || !searchLike) {
                            Assessment(
                                confirm = ConfirmText(
                                    tr("ফর্মে তথ্য দেওয়া হবে", "फ़ॉर्म में जानकारी भरी जाएगी", "Fill in a form"),
                                    tr(
                                        "জার্ভিস \"${el.label.ifBlank { el.tag }}\" ঘরে লিখতে চায়: \"${text.take(80)}\"" +
                                            if (a.optBoolean("submit", false)) "\nএরপর ফর্ম সাবমিট হবে।" else "",
                                        "जार्विस \"${el.label.ifBlank { el.tag }}\" में लिखना चाहता है: \"${text.take(80)}\"" +
                                            if (a.optBoolean("submit", false)) "\nफिर फ़ॉर्म सबमिट होगा।" else "",
                                        "Jarvis wants to type into \"${el.label.ifBlank { el.tag }}\": \"${text.take(80)}\"" +
                                            if (a.optBoolean("submit", false)) "\nThen the form will be submitted." else ""
                                    ),
                                    Risk.MEDIUM
                                )
                            )
                        } else {
                            Assessment()
                        }
                    }
                }
            }
            else -> Assessment()
        }
    }

    private fun assessUrl(raw: String): Assessment {
        if (raw.isBlank()) return Assessment(blocked = "missing url")
        val risk = UrlRiskAnalyzer.analyze(raw)
        if (risk.blocked) return Assessment(blocked = "only http(s) web addresses are allowed")
        if (risk.isHighRisk) {
            val lang = language()
            return Assessment(
                confirm = ConfirmText(
                    tr("ঝুঁকিপূর্ণ ওয়েবসাইট", "जोखिम भरी वेबसाइट", "Risky website"),
                    risk.normalizedUrl.take(100) + "\n" + SecurityReportFormatter.urlVerdict(risk, lang),
                    Risk.HIGH
                )
            )
        }
        return Assessment()
    }

    // ------------------------------------------------------------------ execution

    suspend fun execute(call: ToolCall): ToolOutcome {
        val a = call.args
        return try {
            when (call.tool) {
                "web_search" -> {
                    val q = a.optString("query").trim()
                    if (q.isEmpty()) return ToolOutcome("missing query", true)
                    val url = "https://html.duckduckgo.com/html/?q=" + URLEncoder.encode(q, "UTF-8")
                    navigate(url)
                }
                "browser_open" -> navigate(a.optString("url"))
                "browser_read" -> pageObservation("")
                "browser_click" -> {
                    val ok = browser.click(a.optInt("index", -1))
                    if (ok) pageObservation("Clicked.\n") else ToolOutcome("click failed: element not found; read the page again", true)
                }
                "browser_type" -> {
                    val ok = browser.type(a.optInt("index", -1), a.optString("text"), a.optBoolean("submit", false))
                    if (ok) pageObservation("Typed.\n") else ToolOutcome("typing failed; read the page again", true)
                }
                "browser_scroll" -> {
                    browser.scroll(a.optString("direction", "down").lowercase() != "up")
                    pageObservation("Scrolled.\n")
                }
                "browser_back" -> {
                    if (browser.back()) pageObservation("Went back.\n") else ToolOutcome("no previous page", true)
                }
                "security_scan" -> {
                    val report = withContext(Dispatchers.Default) { auditor.audit() }
                    onSecurityReport(report)
                    ToolOutcome(SecurityReportFormatter.compactForAi(report, shareDeviceDetails()))
                }
                "check_url" -> {
                    val risk = UrlRiskAnalyzer.analyze(a.optString("url"))
                    ToolOutcome(
                        "level=${risk.level.name}; host=${risk.host}\n" +
                            SecurityReportFormatter.urlVerdict(risk, AppLanguage.ENGLISH)
                    )
                }
                "open_app" -> ToolOutcome(bridge.openApp(a.optString("name")))
                "device_status" -> ToolOutcome(bridge.deviceSummary())
                "create_note" -> ToolOutcome(bridge.saveNote(a.optString("title"), a.optString("content")))
                "set_reminder" -> ToolOutcome(
                    bridge.scheduleReminder(a.optString("title"), a.optInt("minutes", 15).coerceIn(1, 10080))
                )
                else -> ToolOutcome("unknown tool \"${call.tool}\"; use only the listed tools", true)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ToolOutcome("tool error: ${e.message ?: e.javaClass.simpleName}", true)
        }
    }

    private suspend fun navigate(url: String): ToolOutcome =
        when (val r = browser.open(url)) {
            is BrowserController.NavResult.Blocked -> ToolOutcome("blocked: ${r.reason}", true)
            is BrowserController.NavResult.Timeout -> pageObservation("(page was slow to load)\n")
            is BrowserController.NavResult.Ok -> pageObservation("")
        }

    private suspend fun pageObservation(prefix: String): ToolOutcome {
        val snap = browser.snapshot() ?: return ToolOutcome(prefix + "page not readable yet; try browser_read", true)
        return ToolOutcome(prefix + snap.toObservation())
    }
}
