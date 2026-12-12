package com.example.agent

/**
 * Shared wake-word text helpers.
 *
 * Old behaviour: the background service needed "Hey Jarvis" before anything happened.
 * New behaviour (Continuous Listening): direct speech is accepted as-is, but if the user
 * happens to say "Hey Jarvis, ..." the wake prefix is stripped so the command that remains
 * is clean. This object is used by VoiceEngine (foreground) and WakeWordService helpers/tests.
 */
object WakeWordText {

    // Word-boundary-ish list: whole tokens only, so "jarvis" inside another word is untouched.
    private val wakeTokens = listOf(
        "hey aru", "ok aru", "okay aru",
        "hey jarvis", "ok jarvis", "okay jarvis",
        "hey jarwis", "ok jarwis",
        "হে আরু", "হেই আরু", "আরু",
        "হে জার্ভিস", "হেই জার্ভিস", "হে জারভিস", "হেই জারভিস", "জার্ভিস",
        "हे आरु", "आरु",
        "हे जार्विस", "हे जारविस", "जार्विस", "जारविस"
    )

    /**
     * Removes a wake phrase wherever it appears (start, middle or end) and cleans up
     * leftover punctuation/spaces. Returns the remaining command text.
     * Examples:
     *  - "Hey Jarvis, ক্যামেরা খোলো" -> "ক্যামেরা খোলো"
     *  - "ক্যামেরা খোলো জার্ভিস" -> "ক্যামেরা খোলো"
     *  - "open camera" -> "open camera" (unchanged)
     */
    fun stripWakePrefix(text: String): String {
        var result = text.trim()
        if (result.isEmpty()) return result

        var changed = true
        while (changed) {
            changed = false
            val lower = result.lowercase()
            for (token in wakeTokens) {
                val idx = lower.indexOf(token)
                if (idx >= 0) {
                    // Only strip when the token stands on word boundaries (or string edges),
                    // so words that merely contain the letters are never damaged.
                    val beforeOk = idx == 0 || !isWordChar(lower[idx - 1])
                    val afterIdx = idx + token.length
                    val afterOk = afterIdx >= lower.length || !isWordChar(lower[afterIdx])
                    if (beforeOk && afterOk) {
                        result = (result.substring(0, idx) + " " + result.substring(afterIdx)).trim()
                        changed = true
                        break
                    }
                }
            }
        }

        return result
            .trim(' ', ',', ':', '-', '।', '.', '!', '?', '"', '\'')
            .replace(Regex("\\s+"), " ")
            .trim(' ', ',', ':', '-', '।')
    }

    /** True when [text] begins with (or is exactly) a wake phrase. */
    fun hasWakePrefix(text: String): Boolean {
        val t = text.trim().lowercase()
        return wakeTokens.any { t == it || t.startsWith("$it ") || t.startsWith("$it,") || t.startsWith("$it:") }
    }

    /**
     * For Continuous Listening: every non-empty transcript is a command.
     * For wake-word mode this is not used directly — the service gate handles it.
     * Kept here so ViewModel / service share one definition of "command-like" text.
     */
    fun isAcceptableCommand(text: String): Boolean {
        val t = text.trim()
        if (t.length < 2) return false
        // Pure punctuation / numbers alone are recogniser noise, not commands.
        if (t.all { !it.isLetterOrDigit() && it.code < 256 }) return false
        return true
    }

    private fun isWordChar(c: Char): Boolean =
        c.isLetterOrDigit() || c == '_'
}
