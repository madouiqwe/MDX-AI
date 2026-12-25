package com.mdx.ai.domain

import com.mdx.ai.data.ApiAction

/**
 * One draft in the photo basket: a product recognized from a photo, waiting for user review.
 * Only recognized "add" actions become drafts; the user can still add drafts manually.
 */
data class BasketDraft(
    val name: String,
    val quantity: Double? = null,
    val unit: String? = null,
    val supplier: String? = null,
    val priority: Int = 0,
    val aliases: List<String> = emptyList(),
    val manual: Boolean = false
)

object BasketMapper {

    const val MAX_RECOGNIZED = 8
    const val MAX_DRAFTS = 12

    /** Maps the model's "add" actions to drafts: dedupes by name key, caps at [MAX_RECOGNIZED]. */
    fun fromActions(actions: List<ApiAction>): List<BasketDraft> {
        val drafts = mutableListOf<BasketDraft>()
        val seen = mutableSetOf<String>()
        for (action in actions) {
            if (action.type?.trim()?.lowercase() != "add") continue
            val name = action.name?.trim().orEmpty()
            if (name.isEmpty() || name.length > 200) continue
            val key = ArabicText.nameKey(name)
            if (key.isBlank() || !seen.add(key)) continue
            val quantity = action.quantity?.takeIf { it.isFinite() && it > 0.0 }
            val unit = action.unit?.trim()?.take(40)?.ifEmpty { null }
            val supplier = action.supplier?.trim()?.take(120)?.ifEmpty { null }
            val priority = if (action.priority == "urgent") 1 else 0
            val aliases = action.aliases.orEmpty()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(20)
            drafts += BasketDraft(
                name = name,
                quantity = quantity,
                unit = unit,
                supplier = supplier,
                priority = priority,
                aliases = aliases
            )
            if (drafts.size >= MAX_RECOGNIZED) break
        }
        return drafts
    }

    /** Creates a draft from a manually added product. */
    fun manualDraft(name: String, quantity: Double?, unit: String?, priority: Int?, aliases: List<String>): BasketDraft {
        val cleanName = name.trim()
        if (cleanName.isEmpty() || cleanName.length > 200) throw IllegalArgumentException("invalid draft name")
        val cleanQty = quantity?.takeIf { it.isFinite() && it > 0.0 }
        val cleanUnit = unit?.trim()?.take(40)?.ifEmpty { null }
        val cleanPriority = if ((priority ?: 0) > 0) 1 else 0
        val cleanAliases = aliases.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(20)
        return BasketDraft(
            name = cleanName,
            quantity = cleanQty,
            unit = cleanUnit,
            priority = cleanPriority,
            aliases = cleanAliases,
            manual = true
        )
    }

    /** The reminder message offered for the basket: the drafts that should be reminded about. */
    fun reminderMessage(drafts: List<BasketDraft>): String? {
        val names = drafts.map { it.name }.filter { it.isNotBlank() }
        if (names.isEmpty()) return null
        return "ما تنساش تشري: " + names.joinToString("، ")
    }
}
