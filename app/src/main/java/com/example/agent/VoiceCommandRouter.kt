package com.example.agent

import com.example.security.UrlRiskAnalyzer

sealed interface VoiceIntent {
    data class StartAgent(val goal: String) : VoiceIntent
    data object StopAgent : VoiceIntent
    data class Browse(val target: String) : VoiceIntent
    data object CloseBrowser : VoiceIntent
    data object SecurityScan : VoiceIntent
    data class CheckUrl(val url: String) : VoiceIntent
}

/**
 * Recognises the new Jarvis voice/text commands (English, Bengali, Hindi) before the text goes
 * to the normal chat. It is deliberately strict: a command needs an explicit trigger word so that
 * ordinary conversation is never hijacked.
 */
object VoiceCommandRouter {

    private val stopPhrases = listOf(
        "stop agent", "agent stop", "cancel agent", "stop the agent",
        "এজেন্ট থামাও", "এজেন্ট থামান", "এজেন্ট বন্ধ", "এজেন্ট থামো",
        "एजेंट रोको", "एजेंट बंद", "एजेंट बंद करो"
    )
    private val agentPrefixes = listOf("aru agent", "jarvis agent", "agent mode", "agent", "এজেন্ট", "एजेंट")
    private val browsePrefixes = listOf(
        "browse", "browser", "go to", "visit", "ব্রাউজারে", "ব্রাউজার", "ব্রাউজ", "ওয়েবসাইট",
        "ब्राउज़र", "ब्राउज़", "ब्राउजर"
    )
    private val closeBrowserPhrases = listOf(
        "close browser", "close the browser", "ব্রাউজার বন্ধ", "ব্রাউজার বন্ধ করো", "ब्राउज़र बंद", "ब्राउजर बंद"
    )
    private val scanPhrases = listOf(
        "security scan", "scan my phone", "scan my device", "phone security", "device security",
        "security check", "security audit", "check my phone security",
        "সিকিউরিটি স্ক্যান", "সিকিউরিটি চেক", "ফোন স্ক্যান", "ফোনের নিরাপত্তা", "নিরাপত্তা পরীক্ষা", "নিরাপত্তা স্ক্যান",
        "सिक्योरिटी स्कैन", "फोन स्कैन", "फ़ोन स्कैन", "सुरक्षा जांच"
    )
    private val urlCheckPhrases = listOf(
        "check url", "check link", "check this link", "is this link safe", "is this url safe", "is this site safe",
        "লিংক চেক", "ইউআরএল চেক", "লিংকটি নিরাপদ", "এই লিংক নিরাপদ",
        "लिंक चेक", "लिंक सुरक्षित"
    )
    private val trailingVerbs = Regex(
        """\s+(open|খোলো|খুলো|খুলুন|ওপেন|खोलो|खोलिए|चलाओ|করো|করুন)\s*$""",
        RegexOption.IGNORE_CASE
    )
    // Spoken "dot" must stand alone between spaces, so words like "dotnet" are left untouched.
    private val dotWord = Regex("""\s+(dot|ডট|डॉट)\s+""", RegexOption.IGNORE_CASE)
    private val urlToken = Regex("""(https?://\S+|[\w-]+(\.[\w-]+)+(/\S*)?)""", RegexOption.IGNORE_CASE)

    private fun normalize(text: String): String =
        text.trim().trim('.', ',', '!', '?', '।', '"', '\'').replace(Regex("\\s+"), " ")

    fun route(text: String): VoiceIntent? {
        val original = normalize(text)
        if (original.isEmpty()) return null
        val lower = original.lowercase()
        val wordCount = lower.split(' ').size

        if (stopPhrases.any { lower == it || lower.contains(it) }) return VoiceIntent.StopAgent
        if (closeBrowserPhrases.any { lower.contains(it) }) return VoiceIntent.CloseBrowser

        // "agent <goal>"
        for (prefix in agentPrefixes) {
            if (lower.startsWith("$prefix ") || lower.startsWith("$prefix:") || lower.startsWith("$prefix,")) {
                val goal = original.substring(prefix.length).trim(' ', ':', ',', '-')
                if (goal.isNotEmpty()) return VoiceIntent.StartAgent(goal)
            }
        }

        // "security scan", short commands only
        if (wordCount <= 8 && scanPhrases.any { lower.contains(it) }) return VoiceIntent.SecurityScan

        // "check link <url>"
        if (urlCheckPhrases.any { lower.contains(it) }) {
            val m = urlToken.find(dotWord.replace(original, "."))
            if (m != null) return VoiceIntent.CheckUrl(m.value)
        }

        // "browse <url or search words>"
        for (prefix in browsePrefixes) {
            if (lower.startsWith("$prefix ")) {
                var rest = original.substring(prefix.length).trim()
                rest = trailingVerbs.replace(rest, "").trim()
                rest = dotWord.replace(rest, ".")
                if (rest.isNotEmpty()) return VoiceIntent.Browse(rest)
            }
        }
        return null
    }

    /** What to open for a Browse intent: the address itself, or a web search. */
    fun browseTargetToUrl(target: String): String =
        if (UrlRiskAnalyzer.looksLikeUrl(target)) {
            target
        } else {
            "https://html.duckduckgo.com/html/?q=" + java.net.URLEncoder.encode(target, "UTF-8")
        }

    private val no = listOf(
        "no", "nope", "cancel", "stop", "don't", "do not", "deny", "negative", "never",
        "না", "নাহ", "বাতিল", "থামো", "থামুন", "করো না", "করবে না", "দরকার নেই",
        "नहीं", "ना", "रद्द", "रुको", "मत"
    )
    private val yes = listOf(
        "yes", "yeah", "yep", "ok", "okay", "confirm", "proceed", "go ahead", "do it", "approve", "sure",
        "হ্যাঁ", "হাঁ", "হা", "ঠিক আছে", "করো", "করুন", "কনফার্ম", "চালিয়ে যাও",
        "हाँ", "हां", "ठीक है", "कर दो", "करो", "जी"
    )

    /** true = yes, false = no, null = not a clear answer. Long sentences are never treated as answers. */
    fun parseConfirmation(text: String): Boolean? {
        val lower = normalize(text).lowercase()
        if (lower.isEmpty() || lower.split(' ').size > 5) return null
        val padded = " $lower "
        if (no.any { padded.contains(" $it ") }) return false
        if (yes.any { padded.contains(" $it ") }) return true
        return null
    }
}
