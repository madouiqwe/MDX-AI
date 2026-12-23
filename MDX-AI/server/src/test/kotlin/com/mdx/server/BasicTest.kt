package com.mdx.server

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BasicTest {
    @Test
    fun memoryRequiresExplicitConsentByDefault() {
        val request = ChatRequest(messages = listOf(Message("user", "مرحبا")))
        assertFalse(request.memoryConsent)
        assertTrue(request.memoryFacts.isEmpty())
    }
}
