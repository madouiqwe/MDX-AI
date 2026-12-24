package com.mdx.ai.domain

import com.mdx.ai.data.ItemEntity
import com.mdx.ai.data.ItemStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArabicTextTest {

    private fun item(id: Long, name: String, aliases: String = ""): ItemEntity = ItemEntity(
        id = id,
        name = name,
        normalizedName = ArabicText.nameKey(name),
        aliases = aliases,
        createdAt = 0,
        updatedAt = 0,
        status = ItemStatus.NEEDED
    )

    @Test
    fun `normalize removes tashkeel and alef variants`() {
        assertEquals("السكر", ArabicText.normalize("السُّكَّر"))
        assertEquals("زيت الزيتون", ArabicText.normalize("  زَيْتُ   الزَّيْتُونْ  "))
        assertEquals("احمد", ArabicText.normalize("أَحْمَد"))
        assertEquals("10 كغ", ArabicText.normalize("١٠ كغ"))
    }

    @Test
    fun `nameKey strips arabic and french articles`() {
        assertEquals("سكر", ArabicText.nameKey("السكر"))
        assertEquals("سكر", ArabicText.nameKey("سُكّرْ"))
        assertEquals("sucre", ArabicText.nameKey("Sucre"))
        assertEquals("huile", ArabicText.nameKey("l'huile"))
        assertEquals("زيت", ArabicText.nameKey("والزيت"))
        assertEquals("زيت", ArabicText.nameKey("الزيت"))
    }

    @Test
    fun `alias list splits on new lines commas and semicolons`() {
        assertEquals(
            listOf("سكر", "Sugar", "sucre", "سكّر"),
            ArabicText.aliasList("سكر\nSugar, sucre; سكّر")
        )
        assertTrue(ArabicText.aliasList("").isEmpty())
    }

    @Test
    fun `findItem matches article variants and synonyms`() {
        val items = listOf(item(1, "سكر"), item(2, "زيت"))
        assertEquals("سكر", ArabicText.findItem(items, "السكر")?.name)
        assertEquals("سكر", ArabicText.findItem(items, "سُكّر")?.name)
        assertEquals("سكر", ArabicText.findItem(items, "sucre")?.name)
        assertEquals("سكر", ArabicText.findItem(items, "sukkar")?.name)
        assertEquals("زيت", ArabicText.findItem(items, "huile")?.name)
        assertNull(ArabicText.findItem(items, "حليب"))
        assertNull(ArabicText.findItem(items, null))
        assertNull(ArabicText.findItem(items, "   "))
    }

    @Test
    fun `findItem uses learned aliases`() {
        val items = listOf(item(1, "شربة", aliases = "boisson\njus"))
        assertNotNull(ArabicText.findItem(items, "jus"))
        assertNotNull(ArabicText.findItem(items, "JUS"))
        assertNull(ArabicText.findItem(items, "lait"))
    }

    @Test
    fun `findItem does not confuse oil with olives`() {
        val oilOnly = listOf(item(1, "زيت"))
        assertNull(ArabicText.findItem(oilOnly, "زيتون"))
        assertNull(ArabicText.findItem(oilOnly, "زيت الزيتون"))

        val both = listOf(item(1, "زيت"), item(2, "زيتون"), item(3, "زيت زيتون"))
        assertEquals("زيتون", ArabicText.findItem(both, "زيتون")?.name)
        assertEquals("زيت زيتون", ArabicText.findItem(both, "زيت الزيتون")?.name)
        assertEquals("زيت زيتون", ArabicText.findItem(both, "huile d'olive")?.name)
        assertEquals("زيت", ArabicText.findItem(both, "الزيت")?.name)
    }

    @Test
    fun `findItem long name contains query`() {
        val items = listOf(item(1, "قهوة محمصة"))
        assertEquals("قهوة محمصة", ArabicText.findItem(items, "قهوة")?.name)
        assertEquals("قهوة محمصة", ArabicText.findItem(items, "القهوة")?.name)
    }

    @Test
    fun `findItemInText finds item mentioned inside a sentence`() {
        val items = listOf(item(1, "قهوة"), item(2, "سكر"), item(3, "زيت"))
        assertEquals("قهوة", ArabicText.findItemInText(items, "نشري القهوة غدوة")?.name)
        assertEquals("سكر", ArabicText.findItemInText(items, "نشري sucre")?.name)
        assertNull(ArabicText.findItemInText(items, "نشري الزيتون"))
        assertNull(ArabicText.findItemInText(items, "حاجة أخرى"))
    }

    @Test
    fun `mentionedIn respects word boundaries`() {
        val coffee = item(1, "قهوة")
        val oil = item(2, "زيت")
        val sugar = item(3, "سكر", aliases = "sukkar")
        assertTrue(ArabicText.mentionedIn(coffee, ArabicText.normalize("واش خلاص القهوة؟")))
        assertTrue(ArabicText.mentionedIn(coffee, ArabicText.normalize("cafe")))
        assertFalse(ArabicText.mentionedIn(coffee, ArabicText.normalize("خلاص الحليب")))
        assertTrue(ArabicText.mentionedIn(oil, ArabicText.normalize("الزيت")))
        assertFalse(ArabicText.mentionedIn(oil, ArabicText.normalize("نشري الزيتون")))
        assertTrue(ArabicText.mentionedIn(sugar, ArabicText.normalize("sukkar")))
        assertFalse(ArabicText.mentionedIn(oil, ""))
    }

    @Test
    fun `shorten keeps short text and cuts long text`() {
        assertEquals("سلام", ArabicText.shorten("سلام", 10))
        assertEquals(10, ArabicText.shorten("سلام سلام سلام", 10).length)
        assertTrue(ArabicText.shorten("سلام سلام سلام", 10).endsWith("…"))
    }
}
