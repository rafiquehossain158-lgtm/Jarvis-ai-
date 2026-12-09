package com.example.security

enum class Severity(val weight: Int) {
    INFO(0), LOW(3), MEDIUM(8), HIGH(15), CRITICAL(25)
}

/**
 * One result of the device audit. [id] is a stable key; the human text lives in
 * [SecurityReportFormatter] so it can be shown in English, Bengali or Hindi.
 */
data class SecurityFinding(
    val id: String,
    val severity: Severity,
    val args: List<String> = emptyList()
) {
    val isIssue: Boolean get() = severity != Severity.INFO
}

data class SecurityReport(
    val findings: List<SecurityFinding>,
    val scannedApps: Int,
    val timestampMs: Long = System.currentTimeMillis()
) {
    val issues: List<SecurityFinding>
        get() = findings.filter { it.isIssue }.sortedByDescending { it.severity.weight }

    val passed: List<SecurityFinding>
        get() = findings.filter { !it.isIssue }

    /** 0..100, higher is safer. */
    val score: Int
        get() = (100 - findings.sumOf { it.severity.weight }).coerceIn(0, 100)

    val grade: String
        get() = when {
            score >= 90 -> "A"
            score >= 75 -> "B"
            score >= 55 -> "C"
            score >= 35 -> "D"
            else -> "F"
        }
}
