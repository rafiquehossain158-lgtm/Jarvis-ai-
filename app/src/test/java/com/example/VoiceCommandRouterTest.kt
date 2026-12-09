package com.example

import com.example.agent.VoiceCommandRouter
import com.example.agent.VoiceIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCommandRouterTest {

    @Test
    fun `agent prefix starts an agent with the rest as goal`() {
        assertEquals(
            VoiceIntent.StartAgent("find cricket news"),
            VoiceCommandRouter.route("agent find cricket news")
        )
        assertEquals(
            VoiceIntent.StartAgent("open wikipedia.org"),
            VoiceCommandRouter.route("Agent: open wikipedia.org")
        )
        assertEquals(
            VoiceIntent.StartAgent("ক্রিকেটের খবর খোঁজো"),
            VoiceCommandRouter.route("এজেন্ট ক্রিকেটের খবর খোঁজো")
        )
    }

    @Test
    fun `stop phrases win over everything else`() {
        assertEquals(VoiceIntent.StopAgent, VoiceCommandRouter.route("stop agent"))
        assertEquals(VoiceIntent.StopAgent, VoiceCommandRouter.route("এজেন্ট থামাও"))
        assertEquals(VoiceIntent.StopAgent, VoiceCommandRouter.route("एजेंट रोको"))
    }

    @Test
    fun `security scan is recognised in three languages`() {
        assertEquals(VoiceIntent.SecurityScan, VoiceCommandRouter.route("run a security scan"))
        assertEquals(VoiceIntent.SecurityScan, VoiceCommandRouter.route("আমার ফোনের সিকিউরিটি স্ক্যান করো"))
        assertEquals(VoiceIntent.SecurityScan, VoiceCommandRouter.route("मेरे फ़ोन का सिक्योरिटी स्कैन करो"))
    }

    @Test
    fun `check link extracts the address`() {
        val intent = VoiceCommandRouter.route("check link https://paypal-login.example.xyz")
        assertEquals(VoiceIntent.CheckUrl("https://paypal-login.example.xyz"), intent)
    }

    @Test
    fun `browse handles spoken dot, trailing verbs and plain search words`() {
        assertEquals(VoiceIntent.Browse("wikipedia.org"), VoiceCommandRouter.route("browse wikipedia dot org"))
        assertEquals(VoiceIntent.Browse("bangladesh weather"), VoiceCommandRouter.route("browse bangladesh weather open"))
    }

    @Test
    fun `the word dot inside another word is not rewritten`() {
        assertEquals(VoiceIntent.Browse("dotnet tutorials"), VoiceCommandRouter.route("browse dotnet tutorials"))
    }

    @Test
    fun `close browser`() {
        assertEquals(VoiceIntent.CloseBrowser, VoiceCommandRouter.route("close browser"))
    }

    @Test
    fun `ordinary conversation is never hijacked`() {
        assertNull(VoiceCommandRouter.route("hello how are you"))
        assertNull(VoiceCommandRouter.route("what is an agent"))
        assertNull(VoiceCommandRouter.route("tell me a joke about browsers"))
        assertNull(VoiceCommandRouter.route(""))
    }

    @Test
    fun `browse target becomes a url or a search`() {
        assertEquals("wikipedia.org", VoiceCommandRouter.browseTargetToUrl("wikipedia.org"))
        assertEquals(
            "https://html.duckduckgo.com/html/?q=best+phones+2026",
            VoiceCommandRouter.browseTargetToUrl("best phones 2026")
        )
    }

    @Test
    fun `confirmation parsing is strict about long sentences`() {
        assertEquals(true, VoiceCommandRouter.parseConfirmation("yes"))
        assertEquals(true, VoiceCommandRouter.parseConfirmation("হ্যাঁ"))
        assertEquals(true, VoiceCommandRouter.parseConfirmation("हाँ"))
        assertEquals(false, VoiceCommandRouter.parseConfirmation("no thanks"))
        assertEquals(false, VoiceCommandRouter.parseConfirmation("না"))
        assertNull(VoiceCommandRouter.parseConfirmation("maybe later"))
        assertNull(VoiceCommandRouter.parseConfirmation("yes I think we should look at the weather tomorrow"))
        assertTrue(VoiceCommandRouter.parseConfirmation("") == null)
    }
}
