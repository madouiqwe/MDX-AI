package com.mdx.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ReplyParserTest {

    private val zone = ZoneId.of("Africa/Algiers")
    private val now = LocalDateTime.of(2026, 3, 10, 10, 0).atZone(zone).toInstant().toEpochMilli()

    private fun parse(content: String): ChatResponse = ReplyParser.parse(content, now, zone)

    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long =
        LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `valid add action keeps typed name and fields`() {
        val r = parse(
            """{"reply":"سجّلتلك.","actions":[{"type":"add","name":"السكر","quantity":5,"unit":"شكاير","priority":"urgent","supplier":"عمي صالح","aliases":["سكر","Sucre","سكر"]}]}"""
        )
        assertEquals("سجّلتلك.", r.reply)
        val a = r.actions.single()
        assertEquals("add", a.type)
        assertEquals("السكر", a.name)
        assertEquals(5.0, a.quantity!!, 0.0)
        assertEquals("شكاير", a.unit)
        assertEquals("urgent", a.priority)
        assertEquals("عمي صالح", a.supplier)
        assertEquals(listOf("سكر", "Sucre"), a.aliases)
    }

    @Test
    fun `fenced json block is accepted`() {
        val r = parse("```json\n{\"reply\":\"سلام\",\"actions\":[]}\n```")
        assertEquals("سلام", r.reply)
        assertTrue(r.actions.isEmpty())
    }

    @Test
    fun `json wrapped in prose is accepted`() {
        val r = parse("هاك الجواب: {\"reply\":\"واش ناقص؟\",\"actions\":[{\"type\":\"list\"}]} بلا زيادة")
        assertEquals("واش ناقص؟", r.reply)
        assertEquals("list", r.actions.single().type)
    }

    @Test
    fun `braces inside strings do not break extraction`() {
        val r = parse("""{"reply":"قال {سلام} وخرج","actions":[]}""")
        assertEquals("قال {سلام} وخرج", r.reply)
        assertTrue(r.actions.isEmpty())
    }

    @Test
    fun `malformed or empty output produces blank reply for the review note`() {
        assertEquals("", parse("not json at all").reply)
        assertTrue(parse("not json at all").actions.isEmpty())
        assertEquals("", parse("").reply)
        assertEquals("", parse("[1,2,3]").reply)
        assertEquals("", parse("{\"reply\":").reply)
    }

    @Test
    fun `completion claim without any action is blanked so nothing false is shown`() {
        val r = parse("""{"reply":"سجّلت: سكر، 5 شكاير.","actions":[]}""")
        assertEquals("", r.reply)
        assertTrue(r.actions.isEmpty())

        val r2 = parse("""{"reply":"تم حفظ الزيت بنجاح","actions":[]}""")
        assertEquals("", r2.reply)

        val r3 = parse("""{"reply":"ما سجّلتش حاجة، قولي شحال؟","actions":[]}""")
        assertEquals("ما سجّلتش حاجة، قولي شحال؟", r3.reply)
    }

    @Test
    fun `claim backed by an action is kept`() {
        val r = parse("""{"reply":"سجّلت: زيت.","actions":[{"type":"add","name":"زيت"}]}""")
        assertEquals(1, r.actions.size)
        assertEquals("add", r.actions[0].type)
    }

    @Test
    fun `honest no-data answer stays`() {
        val r = parse("""{"reply":"ما عنديش في السجل وقتاش جبت السكر.","actions":[]}""")
        assertEquals("ما عنديش في السجل وقتاش جبت السكر.", r.reply)
    }

    @Test
    fun `unknown types are dropped and actions are capped at six`() {
        val actions = (1..9).joinToString(",") { """{"type":"add","name":"سلعة $it"}""" }
        val r = parse("""{"reply":"","actions":[$actions,{"type":"drop_table","name":"x"},{"type":"explode"}]}""")
        assertEquals(6, r.actions.size)
        assertTrue(r.actions.all { it.type == "add" })
        assertEquals("سلعة 1", r.actions.first().name)
    }

    @Test
    fun `null or missing actions yields empty list`() {
        assertTrue(parse("""{"reply":"سلام"}""").actions.isEmpty())
        assertTrue(parse("""{"reply":"سلام","actions":null}""").actions.isEmpty())
    }

    @Test
    fun `a single action object is accepted instead of an array`() {
        val r = parse("""{"reply":"","actions":{"type":"list"}}""")
        assertEquals("list", r.actions.single().type)
    }

    @Test
    fun `add without name is dropped and invalid quantity becomes null`() {
        assertTrue(parse("""{"reply":"","actions":[{"type":"add","unit":"كغ"}]}""").actions.isEmpty())
        val r = parse("""{"reply":"","actions":[{"type":"add","name":"سكر","quantity":-3,"unit":"كغ"}]}""")
        assertEquals("سكر", r.actions.single().name)
        assertNull(r.actions.single().quantity)
        assertEquals("كغ", r.actions.single().unit)

        // numeric string is accepted
        val r2 = parse("""{"reply":"","actions":[{"type":"add","name":"سكر","quantity":"2,5","unit":"كغ"}]}""")
        assertEquals(2.5, r2.actions.single().quantity!!, 0.0)
    }

    @Test
    fun `update keeps only allowed changes`() {
        val r = parse(
            """{"reply":"","actions":[{"type":"update","name":"زيت","quantity":3,"unit":"لتر","usualQuantity":2,"usualUnit":"لتر","supplier":"محل","priority":"urgent","status":"طلبته","aliases":["huile"]}]}"""
        )
        val a = r.actions.single()
        assertEquals("update", a.type)
        assertEquals("زيت", a.name)
        assertEquals(3.0, a.quantity!!, 0.0)
        assertEquals("لتر", a.unit)
        assertEquals(2.0, a.usualQuantity!!, 0.0)
        assertEquals("لتر", a.usualUnit)
        assertEquals("محل", a.supplier)
        assertEquals("urgent", a.priority)
        assertEquals("طلبته", a.status)
        assertEquals(listOf("huile"), a.aliases)
    }

    @Test
    fun `update with nothing to change or invalid status is dropped`() {
        assertTrue(parse("""{"reply":"","actions":[{"type":"update","name":"زيت"}]}""").actions.isEmpty())
        assertTrue(
            parse("""{"reply":"","actions":[{"type":"update","name":"زيت","status":"مباع"}]}""").actions.isEmpty()
        )
        assertTrue(
            parse("""{"reply":"","actions":[{"type":"update","name":"زيت","quantity":-1}]}""").actions.isEmpty()
        )
        val normal = parse("""{"reply":"","actions":[{"type":"update","name":"زيت","priority":"عادية"}]}""")
        assertEquals("normal", normal.actions.single().priority)
        assertNull(normal.actions.single().status)
    }

    @Test
    fun `mark bought and delete require a name`() {
        val r = parse(
            """{"reply":"","actions":[{"type":"mark_bought","name":"سكر","quantity":5,"unit":"شكاير"},{"type":"delete","name":"زيت"},{"type":"delete"}]}"""
        )
        assertEquals(2, r.actions.size)
        assertEquals("mark_bought", r.actions[0].type)
        assertEquals(5.0, r.actions[0].quantity!!, 0.0)
        assertEquals("delete", r.actions[1].type)
        assertEquals("زيت", r.actions[1].name)
    }

    @Test
    fun `remind with local ISO datetime uses the user's timezone`() {
        val r = parse("""{"reply":"","actions":[{"type":"remind","text":"نشري القهوة","triggerAt":"2026-03-11T18:00:00","repeat":"none"}]}""")
        val a = r.actions.single()
        assertEquals("remind", a.type)
        assertEquals("نشري القهوة", a.text)
        assertEquals(at(2026, 3, 11, 18, 0), a.triggerAt)
        assertEquals("none", a.repeat)
    }

    @Test
    fun `remind with epoch millis or offset datetime is accepted`() {
        val target = at(2026, 3, 12, 9, 0)
        val r1 = parse("""{"reply":"","actions":[{"type":"remind","text":"x","triggerAt":$target}]}""")
        assertEquals(target, r1.actions.single().triggerAt)
        val r2 = parse("""{"reply":"","actions":[{"type":"remind","text":"x","triggerAt":"2026-03-12T09:00:00+01:00"}]}""")
        assertEquals(target, r2.actions.single().triggerAt)
        val r3 = parse("""{"reply":"","actions":[{"type":"remind","text":"x","triggerAt":"$target"}]}""")
        assertEquals(target, r3.actions.single().triggerAt)
    }

    @Test
    fun `remind with delayMinutes is relative to now`() {
        val r = parse("""{"reply":"","actions":[{"type":"remind","text":"الخبز","delayMinutes":90}]}""")
        assertEquals(now + 90L * 60_000L, r.actions.single().triggerAt)
        val bad = parse("""{"reply":"","actions":[{"type":"remind","text":"x","delayMinutes":0}]}""")
        assertTrue(bad.actions.isEmpty())
    }

    @Test
    fun `remind repeat synonyms are normalised`() {
        val daily = parse("""{"reply":"","actions":[{"type":"remind","text":"الدوا","triggerAt":"2026-03-11T07:00:00","repeat":"كل يوم"}]}""")
        assertEquals("daily", daily.actions.single().repeat)
        val weekly = parse("""{"reply":"","actions":[{"type":"remind","text":"x","triggerAt":"2026-03-13T14:00:00","repeat":"weekly"}]}""")
        assertEquals("weekly", weekly.actions.single().repeat)
        val none = parse("""{"reply":"","actions":[{"type":"remind","text":"x","triggerAt":"2026-03-11T07:00:00","repeat":"hourly"}]}""")
        assertEquals("none", none.actions.single().repeat)
    }

    @Test
    fun `remind in the past or far future or without time is dropped`() {
        val past = parse("""{"reply":"ما عنديش وقت.","actions":[{"type":"remind","text":"x","triggerAt":"2026-03-10T09:00:00"}]}""")
        assertTrue(past.actions.isEmpty())
        assertEquals("ما عنديش وقت.", past.reply)

        val far = parse("""{"reply":"","actions":[{"type":"remind","text":"x","triggerAt":"2029-03-10T10:00:00"}]}""")
        assertTrue(far.actions.isEmpty())

        val noTime = parse("""{"reply":"وقتاش؟","actions":[{"type":"remind","text":"x"}]}""")
        assertTrue(noTime.actions.isEmpty())
        assertEquals("وقتاش؟", noTime.reply)
    }

    @Test
    fun `remind without text defaults to a generic reminder`() {
        val r = parse("""{"reply":"","actions":[{"type":"remind","triggerAt":"2026-03-11T07:00:00"}]}""")
        assertEquals("تذكير", r.actions.single().text)
    }

    @Test
    fun `aliases are trimmed deduplicated and capped`() {
        val aliases = (1..20).joinToString(",") { "\"a$it\"" }
        val r = parse("""{"reply":"","actions":[{"type":"add","name":"سكر","aliases":[$aliases,"a1","  ","b1"]}]}""")
        val a = r.actions.single().aliases!!
        assertEquals(10, a.size)
        assertTrue(a.none { it.isBlank() })
        assertEquals("a1", a.first())

        val empty = parse("""{"reply":"","actions":[{"type":"add","name":"سكر","aliases":[]}]}""")
        assertNull(empty.actions.single().aliases)
    }

    @Test
    fun `long reply and long names are truncated`() {
        val r = parse("""{"reply":"${"x".repeat(900)}","actions":[{"type":"add","name":"${"n".repeat(300)}"}]}""")
        assertEquals(600, r.reply.length)
        assertEquals(200, r.actions.single().name!!.length)
        assertNotNull(r.actions.single())
    }
}
