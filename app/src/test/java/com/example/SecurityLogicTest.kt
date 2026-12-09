package com.example

import com.example.security.PasswordChecker
import com.example.security.SecurityFinding
import com.example.security.SecurityReport
import com.example.security.Severity
import com.example.security.UrlRiskAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityLogicTest {

    // ---- Link checker

    @Test
    fun `non web schemes are blocked`() {
        assertTrue(UrlRiskAnalyzer.analyze("javascript:alert(1)").blocked)
        assertTrue(UrlRiskAnalyzer.analyze("file:///sdcard/secret.txt").blocked)
        assertTrue(UrlRiskAnalyzer.analyze("intent://scan/#Intent;scheme=zxing;end").blocked)
    }

    @Test
    fun `a plain well known site is clean`() {
        val r = UrlRiskAnalyzer.analyze("https://www.wikipedia.org")
        assertFalse(r.blocked)
        assertEquals(Severity.INFO, r.level)
        assertTrue(r.reasons.isEmpty())
    }

    @Test
    fun `bare host with port gets https`() {
        val r = UrlRiskAnalyzer.analyze("example.com:8080/x")
        assertEquals("https://example.com:8080/x", r.normalizedUrl)
        assertEquals(Severity.INFO, r.level)
    }

    @Test
    fun `ip address over http is high risk`() {
        val r = UrlRiskAnalyzer.analyze("http://192.168.1.1/login")
        assertTrue(r.reasons.contains("ip_host"))
        assertTrue(r.reasons.contains("no_https"))
        assertTrue(r.isHighRisk)
    }

    @Test
    fun `brand lookalike domain is flagged`() {
        val r = UrlRiskAnalyzer.analyze("https://paypal-secure-login.xyz/verify")
        assertTrue(r.reasons.contains("brand_lookalike"))
        assertTrue(r.isHighRisk)
    }

    @Test
    fun `genuine brand domain with signin path is not flagged`() {
        val r = UrlRiskAnalyzer.analyze("https://accounts.google.com/signin")
        assertEquals(Severity.INFO, r.level)
    }

    @Test
    fun `userinfo trick is flagged`() {
        val r = UrlRiskAnalyzer.analyze("https://google.com@evil.example/")
        assertEquals("evil.example", r.host)
        assertTrue(r.reasons.contains("userinfo"))
    }

    @Test
    fun `url shorteners are medium`() {
        val r = UrlRiskAnalyzer.analyze("bit.ly/abc")
        assertEquals("https://bit.ly/abc", r.normalizedUrl)
        assertTrue(r.reasons.contains("shortener"))
        assertEquals(Severity.MEDIUM, r.level)
    }

    // ---- Password checker

    @Test
    fun `empty and common passwords score zero`() {
        assertEquals(0, PasswordChecker.evaluate("").score)
        val common = PasswordChecker.evaluate("password123")
        assertEquals(0, common.score)
        assertTrue(common.issues.contains("common"))
    }

    @Test
    fun `sequences and repeats are reported`() {
        assertTrue(PasswordChecker.evaluate("abcd1234Xy!").issues.contains("sequence"))
        assertTrue(PasswordChecker.evaluate("Zaaaa!9kLm").issues.contains("repeats"))
    }

    @Test
    fun `long mixed passphrase is strong`() {
        val v = PasswordChecker.evaluate("Tr0ub4dor&3-Horse-Staple")
        assertEquals(4, v.score)
    }

    // ---- Report scoring

    @Test
    fun `score subtracts severity weights and grades`() {
        val report = SecurityReport(
            findings = listOf(
                SecurityFinding("a", Severity.HIGH),
                SecurityFinding("b", Severity.MEDIUM),
                SecurityFinding("c", Severity.INFO)
            ),
            scannedApps = 12
        )
        assertEquals(77, report.score)
        assertEquals("B", report.grade)
        assertEquals(2, report.issues.size)
        assertEquals("a", report.issues.first().id)
        assertEquals(1, report.passed.size)
    }

    @Test
    fun `score never goes below zero`() {
        val report = SecurityReport(
            findings = List(6) { SecurityFinding("x$it", Severity.CRITICAL) },
            scannedApps = 0
        )
        assertEquals(0, report.score)
        assertEquals("F", report.grade)
    }
}
