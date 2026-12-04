package com.niki914.zafiro.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenCodeHeadersTest {

    @Test
    fun goEndpointGetsStableSessionHeader() {
        val headers = OpenCodeHeaders.forEndpoint("https://opencode.ai/zen/go/v1/chat/completions", "conv-1")
        assertEquals(mapOf("x-opencode-session" to "conv-1"), headers)
    }

    @Test
    fun subdomainCounts() {
        assertTrue(OpenCodeHeaders.isOpenCodeEndpoint("https://api.opencode.ai/v1/messages"))
    }

    @Test
    fun otherProvidersGetNothing() {
        assertEquals(emptyMap<String, String>(), OpenCodeHeaders.forEndpoint("https://api.deepseek.com/chat/completions", "c"))
        assertEquals(emptyMap<String, String>(), OpenCodeHeaders.forEndpoint("https://notopencode.ai/v1", "c"))
        assertEquals(emptyMap<String, String>(), OpenCodeHeaders.forEndpoint("", "c"))
    }

    @Test
    fun blankSessionFallsBackToRandomValue() {
        val value = OpenCodeHeaders.forEndpoint("https://opencode.ai/zen/v1/chat/completions", " ")["x-opencode-session"]
        assertTrue(!value.isNullOrBlank())
    }
}
