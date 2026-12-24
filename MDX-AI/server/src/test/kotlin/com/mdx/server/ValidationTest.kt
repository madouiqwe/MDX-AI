package com.mdx.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ValidationTest {

    private val valid = ChatRequest(
        messages = listOf(Message("user", "سلام")),
        items = listOf(ItemPayload(name = "سكر", quantity = 5.0, unit = "شكاير", aliases = listOf("sucre"))),
        memoryFacts = listOf("نسكن في ورقلة"),
        now = "2026-03-10T10:00:00+01:00",
        timezone = "Africa/Algiers"
    )

    @Test
    fun `valid request passes`() {
        assertNull(Validation.validate(valid))
    }

    @Test
    fun `messages are validated`() {
        assertNotNull(Validation.validate(valid.copy(messages = emptyList())))
        assertNotNull(Validation.validate(valid.copy(messages = listOf(Message("system", "x")))))
        assertNotNull(Validation.validate(valid.copy(messages = listOf(Message("user", "   ")))))
        assertNotNull(Validation.validate(valid.copy(messages = listOf(Message("user", "x".repeat(8001))))))
        assertNotNull(Validation.validate(valid.copy(messages = (1..41).map { Message("user", "x") })))
        assertNotNull(Validation.validate(valid.copy(messages = (1..10).map { Message("user", "x".repeat(7000)) })))
        assertNull(Validation.validate(valid.copy(messages = (1..40).map { Message(if (it % 2 == 0) "assistant" else "user", "x") })))
    }

    @Test
    fun `memory facts are validated`() {
        assertNotNull(Validation.validate(valid.copy(memoryFacts = (1..31).map { "x" })))
        assertNotNull(Validation.validate(valid.copy(memoryFacts = listOf("x".repeat(501)))))
        assertNull(Validation.validate(valid.copy(memoryFacts = (1..30).map { "x".repeat(500) })))
    }

    @Test
    fun `items are validated`() {
        assertNotNull(Validation.validate(valid.copy(items = (1..51).map { ItemPayload(name = "سلعة $it") })))
        assertNotNull(Validation.validate(valid.copy(items = listOf(ItemPayload(name = " ")))))
        assertNotNull(Validation.validate(valid.copy(items = listOf(ItemPayload(name = "x".repeat(201))))))
        assertNotNull(Validation.validate(valid.copy(items = listOf(ItemPayload(name = "سكر", quantity = -1.0)))))
        assertNotNull(Validation.validate(valid.copy(items = listOf(ItemPayload(name = "سكر", quantity = Double.NaN)))))
        assertNotNull(Validation.validate(valid.copy(items = listOf(ItemPayload(name = "سكر", unit = "x".repeat(41))))))
        assertNotNull(Validation.validate(valid.copy(items = listOf(ItemPayload(name = "سكر", supplier = "x".repeat(121))))))
        assertNotNull(Validation.validate(valid.copy(items = listOf(ItemPayload(name = "سكر", aliases = (1..21).map { "a" })))))
        assertNotNull(Validation.validate(valid.copy(items = listOf(ItemPayload(name = "سكر", shortageCount = -1)))))
        assertNotNull(Validation.validate(valid.copy(items = listOf(ItemPayload(name = "سكر", lastBoughtAt = -5L)))))
        assertNull(Validation.validate(valid.copy(items = listOf(ItemPayload(name = "سكر", quantity = 0.0, supplier = null)))))
    }

    @Test
    fun `metadata lengths are limited`() {
        assertNotNull(Validation.validate(valid.copy(now = "x".repeat(65))))
        assertNotNull(Validation.validate(valid.copy(timezone = "x".repeat(65))))
        assertNotNull(Validation.validate(valid.copy(persona = "x".repeat(33))))
    }
}
