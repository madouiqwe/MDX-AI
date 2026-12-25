package com.mdx.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class VisionTest {

    private val zone = ZoneId.of("UTC")
    private val now = System.currentTimeMillis()

    private fun visionRequest(
        imageBase64: String = "aGVsbG8=",
        mime: String = "image/jpeg",
        note: String = "",
        items: List<ItemPayload> = emptyList()
    ): VisionRequest = VisionRequest(imageBase64 = imageBase64, mime = mime, note = note, items = items)

    @Test
    fun `validateVision rejects invalid base64`() {
        assertTrue(Validation.validateVision(visionRequest(imageBase64 = "not base64!")) != null)
    }

    @Test
    fun `validateVision rejects unsupported mime`() {
        assertTrue(Validation.validateVision(visionRequest(mime = "image/gif")) != null)
    }

    @Test
    fun `validateVision rejects long note`() {
        assertTrue(Validation.validateVision(visionRequest(note = "x".repeat(301))) != null)
    }

    @Test
    fun `validateVision reuses item validation`() {
        assertTrue(Validation.validateVision(visionRequest(items = listOf(ItemPayload(name = "")))) != null)
        assertTrue(Validation.validateVision(visionRequest(items = listOf(ItemPayload(name = "زيت", quantity = -1.0)))) != null)
        assertNull(Validation.validateVision(visionRequest(items = listOf(ItemPayload(name = "زيت")))))
    }

    @Test
    fun `buildVision sends image_url data url in the user message`() {
        val messages = MdxPrompt.buildVision(visionRequest(imageBase64 = "aGk="), now, zone)
        val user = messages.single { it.role == "user" }
        val parts = user.content.filterIsInstance<VisionContentPart>()
        val imagePart = parts.single { it.type == "image_url" }
        assertEquals("data:image/jpeg;base64,aGk=", imagePart.imageUrl?.url)
        assertTrue(parts.any { it.type == "text" && it.text?.contains("السلع الحالية") == true })
    }

    @Test
    fun `parseVision keeps only add actions and drops others`() {
        val content = """{"reply":"شوفت سكر و زيت.","actions":[
            {"type":"update","name":"زيت"},
            {"type":"delete","name":"زيت"},
            {"type":"add","name":"السكر","quantity":5,"unit":"شكاير"},
            {"type":"add","name":"الزيت","priority":"urgent"}
        ]}"""
        val response = ReplyParser.parseVision(content, now, zone)
        assertEquals("شوفت سكر و زيت.", response.reply)
        assertEquals(listOf("add", "add"), response.actions.map { it.type })
        assertEquals(listOf("السكر", "الزيت"), response.actions.map { it.name })
        assertNull(response.reminderText)
    }

    @Test
    fun `parseVision rejects add actions with long names`() {
        val longName = "ن".repeat(201)
        val content = """{"reply":"x","actions":[{"type":"add","name":"$longName"}]}"""
        val response = ReplyParser.parseVision(content, now, zone)
        assertTrue(response.actions.isEmpty())
    }

    @Test
    fun `parseVision caps actions at eight`() {
        val actions = (1..10).joinToString(",") { """{"type":"add","name":"س${it}"}""" }
        val content = """{"reply":"x","actions":[$actions]}"""
        val response = ReplyParser.parseVision(content, now, zone)
        assertEquals(8, response.actions.size)
    }

    @Test
    fun `parseVision cleans and truncates reminder text at two hundred`() {
        val long = "ت".repeat(250)
        val content = """{"reply":"x","actions":[],"reminderText":"  $long  "}"""
        val response = ReplyParser.parseVision(content, now, zone)
        assertEquals(200, response.reminderText?.length)
        assertEquals("ت".repeat(200), response.reminderText)
    }

    @Test
    fun `parseVision blanks reply when no add action exists and the reply claims completion`() {
        val content = """{"reply":"سجّلت: السكر، 5 شكاير.","actions":[]}"""
        val response = ReplyParser.parseVision(content, now, zone)
        assertEquals("", response.reply)
        assertTrue(response.actions.isEmpty())
    }

    @Test
    fun `parseVision keeps honest reply without add actions`() {
        val content = """{"reply":"ما شوفتش أي سلعة في الصورة.","actions":[]}"""
        val response = ReplyParser.parseVision(content, now, zone)
        assertEquals("ما شوفتش أي سلعة في الصورة.", response.reply)
        assertTrue(response.actions.isEmpty())
    }
}
