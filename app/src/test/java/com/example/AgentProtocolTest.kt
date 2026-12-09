package com.example

import com.example.agent.AgentProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// org.json is part of the Android framework, so these run under Robolectric.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AgentProtocolTest {

    @Test
    fun `parses a fenced json step and lowercases the tool name`() {
        val raw = "```json\n{\"thought\":\"open it\",\"tool\":\"Browser_Open\",\"args\":{\"url\":\"example.com\"}}\n```"
        val call = AgentProtocol.parse(raw)
        assertNotNull(call)
        assertEquals("browser_open", call!!.tool)
        assertEquals("example.com", call.args.getString("url"))
    }

    @Test
    fun `tolerates text around the json object`() {
        val call = AgentProtocol.parse("Sure! {\"thought\":\"t\",\"tool\":\"finish\",\"args\":{\"answer\":\"done\"}} Hope that helps.")
        assertEquals("finish", call?.tool)
    }

    @Test
    fun `garbage or a missing tool gives null`() {
        assertNull(AgentProtocol.parse("I cannot do that"))
        assertNull(AgentProtocol.parse("{\"thought\":\"no tool here\"}"))
        assertNull(AgentProtocol.parse("{not json at all}"))
    }

    @Test
    fun `observations are fenced as untrusted and truncated`() {
        val wrapped = AgentProtocol.wrapObservation("x".repeat(9000))
        assertTrue(wrapped.contains("untrusted"))
        assertTrue(wrapped.length < 5600)
    }
}
