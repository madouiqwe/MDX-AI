package com.mdx.ai.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTextTest {

    @Test
    fun `markdown and symbols are not read aloud`() {
        val cleaned = VoiceText.clean("**سجّلت:** زيت ✓ 10/2")
        assertTrue(cleaned.contains("سجّلت"))
        assertTrue(!cleaned.contains("*"))
        assertTrue(!cleaned.contains("✓"))
        assertTrue(cleaned.contains("أو"))
    }

    @Test
    fun `sentences split with natural pauses`() {
        val parts = VoiceText.sentences("خلاص السكر. زيد الزيت؟ تمام!")
        assertEquals(3, parts.size)
        assertEquals("خلاص السكر.", parts[0])
    }

    @Test
    fun `blank text produces no sentences`() {
        assertTrue(VoiceText.sentences("   ").isEmpty())
        assertTrue(VoiceText.sentences("✓✓").isEmpty())
    }

    @Test
    fun `percent and units are expanded`() {
        val cleaned = VoiceText.clean("بقى 50% من 5 كغ")
        assertTrue(cleaned.contains("بالمئة"))
        assertTrue(cleaned.contains("كيلوغرام"))
    }
}
