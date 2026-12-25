package com.mdx.server

/** Request validation: reject oversized or malformed payloads before they reach the model. */
object Validation {
    const val MAX_MESSAGES = 40
    const val MAX_MESSAGE_CHARS = 8_000
    const val MAX_TOTAL_CHARS = 60_000
    const val MAX_FACTS = 30
    const val MAX_FACT_CHARS = 500
    const val MAX_ITEMS = 50
    const val MAX_NAME_CHARS = 200
    const val MAX_UNIT_CHARS = 40
    const val MAX_SUPPLIER_CHARS = 120
    const val MAX_ALIASES = 20
    const val MAX_ALIAS_CHARS = 80
    const val MAX_META_CHARS = 64

    const val MAX_IMAGE_BASE64_CHARS = 4_000_000
    const val MAX_NOTE_CHARS = 300
    private val BASE64_PATTERN = Regex("[A-Za-z0-9+/]*={0,2}")

    /** Validates the tracked item list, shared by chat and vision requests. */
    fun validateItems(items: List<ItemPayload>): String? {
        if (items.size > MAX_ITEMS) return "too many items"
        items.forEachIndexed { index, item ->
            if (item.name.isBlank() || item.name.length > MAX_NAME_CHARS) return "invalid item name at index $index"
            if (item.unit.length > MAX_UNIT_CHARS || item.usualUnit.length > MAX_UNIT_CHARS) return "item unit is too long"
            if ((item.supplier?.length ?: 0) > MAX_SUPPLIER_CHARS) return "item supplier is too long"
            if (item.priority.length > 20 || item.status.length > 20) return "item flags are too long"
            if (item.aliases.size > MAX_ALIASES || item.aliases.any { it.length > MAX_ALIAS_CHARS }) return "item aliases are too long"
            if (item.quantity != null && (!item.quantity.isFinite() || item.quantity < 0.0)) return "invalid item quantity"
            if (item.usualQuantity != null && (!item.usualQuantity.isFinite() || item.usualQuantity < 0.0)) {
                return "invalid usual quantity"
            }
            if (item.shortageCount < 0) return "invalid shortage count"
            if ((item.lastBoughtAt != null && item.lastBoughtAt < 0) || (item.lastNeededAt != null && item.lastNeededAt < 0)) {
                return "invalid item timestamp"
            }
        }
        return null
    }

    /** Validates a vision request: base64 image, mime, note, and the item list. */
    fun validateVision(request: VisionRequest): String? {
        if (!BASE64_PATTERN.matches(request.imageBase64)) return "imageBase64 must be valid base64"
        if (request.imageBase64.length > MAX_IMAGE_BASE64_CHARS) return "image is too large"
        if (request.mime !in setOf("image/jpeg", "image/png", "image/webp")) return "unsupported image mime"
        if (request.note.length > MAX_NOTE_CHARS) return "note is too long"
        return validateItems(request.items)
    }

    /** Returns a short error message, or null when the request is acceptable. */
    fun validate(request: ChatRequest): String? {
        if (request.messages.isEmpty()) return "messages must not be empty"
        if (request.messages.size > MAX_MESSAGES) return "too many messages"
        var total = 0
        request.messages.forEachIndexed { index, message ->
            if (message.role !in setOf("user", "assistant")) return "invalid role at message $index"
            if (message.content.isBlank()) return "empty message at index $index"
            if (message.content.length > MAX_MESSAGE_CHARS) return "message $index is too long"
            total += message.content.length
        }
        if (total > MAX_TOTAL_CHARS) return "conversation is too long"

        if (request.memoryFacts.size > MAX_FACTS) return "too many memory facts"
        if (request.memoryFacts.any { it.length > MAX_FACT_CHARS }) return "memory fact is too long"
        if (request.persona.length > 32) return "persona is too long"
        if (request.now.length > MAX_META_CHARS) return "now is too long"
        if (request.timezone.length > MAX_META_CHARS) return "timezone is too long"

        return validateItems(request.items)
    }
}
