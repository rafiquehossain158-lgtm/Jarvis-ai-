package com.example.security

data class PasswordVerdict(
    /** 0 (very weak) .. 4 (strong). */
    val score: Int,
    /** Stable issue ids, see [SecurityReportFormatter.passwordIssue]. */
    val issues: List<String>
)

/** Local-only password strength check. The password is never stored, logged or sent anywhere. */
object PasswordChecker {

    private val common = setOf(
        "password", "123456", "12345678", "123456789", "qwerty", "abc123", "111111", "iloveyou",
        "admin", "welcome", "letmein", "monkey", "dragon", "login", "passw0rd", "000000",
        "bangladesh", "jarvis"
    )

    fun evaluate(pw: String): PasswordVerdict {
        if (pw.isEmpty()) return PasswordVerdict(0, listOf("empty"))
        val issues = ArrayList<String>()
        val lower = pw.lowercase()

        if (pw.length < 8) issues += "short" else if (pw.length < 12) issues += "medium_length"
        val hasLower = pw.any { it.isLowerCase() }
        val hasUpper = pw.any { it.isUpperCase() }
        val hasDigit = pw.any { it.isDigit() }
        val hasSymbol = pw.any { !it.isLetterOrDigit() }
        val classes = listOf(hasLower, hasUpper, hasDigit, hasSymbol).count { it }
        if (classes < 3) issues += "few_classes"
        if (common.any { lower.contains(it) }) issues += "common"
        if (Regex("(.)\\1{2,}").containsMatchIn(pw)) issues += "repeats"
        if (hasSequence(lower)) issues += "sequence"
        if (pw.toSet().size <= pw.length / 3) issues += "low_variety"

        var score = 0
        if (pw.length >= 8) score++
        if (pw.length >= 12) score++
        if (classes >= 3) score++
        if (pw.length >= 16 && classes >= 3) score++
        if ("common" in issues) score = 0
        if (issues.any { it in setOf("repeats", "sequence", "low_variety") }) score = (score - 1).coerceAtLeast(0)
        return PasswordVerdict(score.coerceIn(0, 4), issues)
    }

    private fun hasSequence(s: String): Boolean {
        if (s.length < 4) return false
        var run = 1
        for (i in 1 until s.length) {
            val d = s[i].code - s[i - 1].code
            if ((d == 1 || d == -1) && s[i].isLetterOrDigit()) {
                run++
                if (run >= 4) return true
            } else {
                run = 1
            }
        }
        return false
    }
}
