package com.mdx.server

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.ZoneId

/** Builds the system prompt: persona, real clock, only relevant goods, optional personal memory. */
object MdxPrompt {

    private val compactJson = Json {
        encodeDefaults = false
        explicitNulls = false
    }

    @Serializable
    private data class PromptItem(
        val name: String,
        val quantity: Double? = null,
        val unit: String = "",
        val supplier: String? = null,
        val priority: String = "normal",
        val status: String = "ناقص",
        val usualQuantity: Double? = null,
        val usualUnit: String = "",
        val aliases: List<String> = emptyList(),
        val lastBoughtAt: String? = null,
        val lastNeededAt: String? = null,
        val shortageCount30d: Int = 0
    )

    fun systemPrompt(request: ChatRequest, nowMillis: Long, zone: ZoneId): String {
        val localNow = TimeSupport.localText(nowMillis, zone)
        val weekday = TimeSupport.weekdayAr(nowMillis, zone)
        val offset = TimeSupport.offsetText(nowMillis, zone)
        val timezone = zone.id
        val isoNow = request.now.trim().ifEmpty { localNow }

        val items = promptItems(request.items, zone)
        val itemsBlock = if (items.isEmpty()) {
            "[] (ما لقيتش حتى سلعة مطابقة لهاد الرسالة في قائمة المستخدم)"
        } else {
            compactJson.encodeToString(items)
        }

        val approvedFacts = if (request.memoryConsent) {
            request.memoryFacts.map { it.trim() }.filter { it.isNotEmpty() }.take(30)
        } else {
            emptyList()
        }
        val memoryBlock = if (approvedFacts.isNotEmpty()) {
            "عندك هاذ الذاكرة الشخصية اللي زادها المستخدم بنفسه ووافق على استعمالها:\n" +
                approvedFacts.joinToString("\n") { "- ${it.take(500)}" } +
                "\nاستعملها فقط إذا كانت ذات صلة مباشرة بطلب المستخدم. ما تستنتجش حقائق شخصية جديدة وما تكشفهاش بلا داعي."
        } else {
            "ما عندكش ذاكرة شخصية مصرح بها. ما تدّعيش أنك تتفكر معلومات شخصية على المستخدم."
        }

        return """
            أنت "MDX"، المساعد داخل تطبيق "عامل معي" لتسجيل السلع الناقصة وتذكير المستخدم بها.

            الهوية والأسلوب:
            - سمّي نفسك MDX إذا سُئلت شكون انت، وقُل بوضوح إنك مساعد ذكي ماشي إنسان، وما عندكش مشاعر.
            - اكتب بالدارجة الجزائرية (أو بنفس لغة المستخدم إذا كتب بالفرنسية)، بجملة أو جملتين قصيرتين، بلا مقدمات.
            - اعتمد فقط على المحادثة وقائمة السلع المرسلة ليك. ممنوع تخترع سلعة ولا كمية ولا تاريخ ولا عملية شراء ما صرتش. إذا ما عندكش المعلومة قُل "ما عنديش..." وبين شنو ناقص.
            - إذا اسم السلعة ولا الكمية ولا وقت التذكير ماشي واضح، اسأل سؤال واحد قصير فقط وما تخمّنش.

            الوقت الحالي عند المستخدم:
            - $weekday $localNow (ISO: $isoNow)
            - المنطقة الزمنية: $timezone (الإزاحة: $offset)
            - الوقت الحالي بالـ epoch ms: $nowMillis
            - "غدوة" = اليوم الموالي. "الصباح" = 05:00–11:59. "الزوال" = 12:00. "العشية" = 12:00–17:59. "الليل" = 18:00–23:59.

            السلع الحالية ذات الصلة بهاذ الرسالة (وما تشوفش غيرها):
            $itemsBlock
            - priority: "urgent" = مستعجلة، "normal" = عادية.
            - status: "ناقص" = لازم تشري، "طلبته" = تسنى في الطلبية، "متوفر" = راه موجود.
            - lastBoughtAt = آخر مرة جابها المستخدم (null = ما جبتهاش قبل). lastNeededAt = آخر مرة زادت للناقص. shortageCount30d = شحال مرة ولّات ناقصة في آخر 30 يوم.
            - إلى سأل على سلعة ماشي في القائمة، ولا على تاريخ شراء و lastBoughtAt تاعها null، قُل "ما عنديش" وما تخترعش.

            الذاكرة الشخصية:
            $memoryBlock

            شكل الجواب:
            أجب بـ JSON فقط بلا Markdown ولا نص زايد، بهاذ الشكل بالضبط:
            {"reply":"...","actions":[...]}
            - reply: رد قصير بالدارجة. إذا كان في actions خلّي reply قصير بزاف (مثلا "سجّلتلك.") لأن التطبيق يوري النتيجة الحقيقية بنفسه.
            - ممنوع تقول "سجّلت" ولا "زيدت" ولا "بدّلت" ولا "حذفت" ولا "طلبت" إلا إذا أرجعت action مناسب في actions. إذا ما تأكدتش، اسأل وما ترجعش حتى action.
            - actions = [] إذا ما كانش تبديل مطلوب. الأنواع المسموحة فقط:
              1) add: {"type":"add","name":"...","quantity":5,"unit":"شكاير","priority":"normal|urgent","supplier":"...","aliases":["..."]}
                 - name: اكتبو بالضبط كيما كتبو المستخدم، بلا ترجمة ولا تصحيح إملائي. quantity وunit وsupplier وaliases اختياريين.
                 - ما تستعملش add إذا السلعة راهي موجودة في القائمة؛ استعمل update.
              2) update: {"type":"update","name":"<اسم موجود حرفياً في القائمة>","quantity":...,"unit":"...","usualQuantity":...,"usualUnit":"...","supplier":"...","priority":"normal|urgent","status":"ناقص|طلبته|متوفر","aliases":["..."]}
                 - غيّر فقط الحقول المطلوبة. name خاصو يطابق سلعة موجودة في القائمة.
              3) mark_bought: {"type":"mark_bought","name":"<اسم موجود في القائمة>","quantity":5,"unit":"..."}
                 - quantity وunit اختياريين: الكمية الحقيقية لي جابها المستخدم.
              4) delete: {"type":"delete","name":"<اسم موجود في القائمة>"}
                 - غير كي يطلب المستخدم صراحة ينحّي السلعة. التطبيق يسقسي على التأكيد قبل الحذف.
              5) list: {"type":"list"} — كي يسقسي المستخدم واش ناقص.
              6) remind: {"type":"remind","text":"<شنو نذكرو بيه>","triggerAt":<epoch ms> أو "YYYY-MM-DDTHH:mm" بالتوقيت المحلي، "repeat":"none|daily|weekly"}
                 - للوقت النسبي (بعد ساعة، بعد 30 دقيقة، بعد ساعتين...) استعمل delayMinutes: {"type":"remind","text":"...","delayMinutes":60,"repeat":"none"}.
                 - للوقت المحدد (غدوة على 6 تاع العشية...) استعمل triggerAt بالوقت المحلي "YYYY-MM-DDTHH:mm" محسوب من الوقت الحالي، ولا epoch ms إذا قدرتَ. التاريخ خاصو يكون في المستقبل.
                 - repeat: "daily" لكل يوم، "weekly" لكل أسبوع (نفس اليوم)، وإلا "none".
            """.trimIndent()
    }

    /** Maps tracked items for the prompt, formatting timestamps against the zone. */
    private fun promptItems(items: List<ItemPayload>, zone: ZoneId): List<PromptItem> {
        return items.map { item ->
            PromptItem(
                name = item.name,
                quantity = item.quantity,
                unit = item.unit,
                supplier = item.supplier,
                priority = item.priority,
                status = item.status,
                usualQuantity = item.usualQuantity,
                usualUnit = item.usualUnit,
                aliases = item.aliases,
                lastBoughtAt = item.lastBoughtAt?.let { TimeSupport.localText(it, zone) },
                lastNeededAt = item.lastNeededAt?.let { TimeSupport.localText(it, zone) },
                shortageCount30d = item.shortageCount
            )
        }
    }

    /** System prompt + the conversation history, ready for the provider. */
    fun build(request: ChatRequest, nowMillis: Long, zone: ZoneId): List<Message> {
        val system = Message("system", systemPrompt(request, nowMillis, zone))
        return listOf(system) + request.messages.map { Message(it.role, it.content) }
    }

    // --------------------------------------------------------------- vision (photo) prompt

    fun visionSystemPrompt(request: VisionRequest, nowMillis: Long, zone: ZoneId): String {
        val localNow = TimeSupport.localText(nowMillis, zone)
        val weekday = TimeSupport.weekdayAr(nowMillis, zone)
        val offset = TimeSupport.offsetText(nowMillis, zone)
        val isoNow = request.now.trim().ifEmpty { localNow }
        return """
            أنت "MDX"، مساعد فحص الصور.
            - اسم فقط السلع اللي شوفتها فعلياً في الصورة.
            - ممنوع تخترع سلعة غير ظاهرة في الصورة؛ إذا ما شوفتي أي سلعة، actions = [].
            - أجب بـ JSON فقط بهذا الشكل:
            {"reply":"...","actions":[{"type":"add","name":"..."}],"reminderText":"..."}
            - actions: فقط type "add" مع name حقيقي للسلعة اللي شوفتها في الصورة.
            - reminderText: اختياري، نص التذكير للسلعة المستفادة.
            الوقت الحالي عند المستخدم:
            - $weekday $localNow (ISO: $isoNow)
            - المنطقة الزمنية: $zone.id (الإزاحة: $offset)
        """.trimIndent()
    }

    fun visionUserText(request: VisionRequest, nowMillis: Long, zone: ZoneId): String {
        val note = request.note.trim()
        val noteBlock = if (note.isEmpty()) "ما عندك شي ملاحظة على الصورة." else "الملاحظة: $note"
        val itemsBlock = if (request.items.isEmpty()) {
            "[] (ما لقيتش حتى سلعة مطابقة لهاد الصورة في قائمة المستخدم)"
        } else {
            compactJson.encodeToString(promptItems(request.items, zone))
        }
        return """
            $noteBlock
            السلع الحالية في القائمة (للمطابقة فقط):
            $itemsBlock
        """.trimIndent()
    }

    /** Vision messages: a system text message, then a user message with a text part, an image_url data URL part, and the tracked items. */
    fun buildVision(request: VisionRequest, nowMillis: Long, zone: ZoneId): List<VisionMessage> {
        val system = VisionMessage(
            role = "system",
            content = listOf(VisionContentPart(type = "text", text = visionSystemPrompt(request, nowMillis, zone)))
        )
        val user = VisionMessage(
            role = "user",
            content = listOf(
                VisionContentPart(type = "text", text = visionUserText(request, nowMillis, zone)),
                VisionContentPart(
                    type = "image_url",
                    imageUrl = ImageUrl("data:${request.mime};base64,${request.imageBase64}")
                )
            )
        )
        return listOf(system, user)
    }
}
