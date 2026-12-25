package com.mdx.ai.voice

/**
 * Prepares a written reply for TextToSpeech: strips markdown/emoji/symbols
 * that engines read aloud awkwardly, and splits the text into short
 * sentences so the voice can pause naturally between them.
 */
object VoiceText {

    fun clean(text: String): String {
        var t = text
        // Markdown links keep only their label; drop emphasis/code/heading marks.
        t = t.replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
        t = t.replace(Regex("[*_`#>|]"), " ")
        // Symbols that sound bad when read literally.
        t = t.replace("✓", " ")
            .replace("✔", " ")
            .replace("•", "، ")
            .replace("·", "، ")
            .replace("/", " أو ")
            .replace("%", " بالمئة ")
            .replace("&", " و ")
            .replace("+", " زائد ")
            .replace("=", " يساوي ")
        // Common unit abbreviations read more clearly expanded.
        t = t.replace(Regex("(?<=\\d)\\s*كغ\\b"), " كيلوغرام")
            .replace(Regex("(?<=\\d)\\s*غ\\b"), " غرام")
        // Drop emoji and other pictographs (keep Arabic/Latin letters, digits, punctuation).
        t = t.filter { ch ->
            ch.isLetterOrDigit() || ch.isWhitespace() ||
                ch in ".,;:!?؟،؛:()«»\"'’‘-–—…" ||
                ch in '\u064B'..'\u065F' || ch == '\u0670' // Arabic diacritics aid pronunciation
        }
        // Normalise repeated punctuation and whitespace.
        t = t.replace(Regex("([.!؟?])\\1+"), "$1")
            .replace(Regex("\\s+"), " ")
            .replace(Regex("\\s+([.,;:!?؟،؛])"), "$1")
            .trim()
        return t
    }

    /** Cleaned text split into speakable sentences (never empty chunks). */
    fun sentences(text: String): List<String> {
        val cleaned = clean(text)
        if (cleaned.isBlank()) return emptyList()
        return cleaned
            .split(Regex("(?<=[.!؟?…])\\s+|\\n+"))
            .map { it.trim() }
            .filter { it.isNotBlank() }
    }
}
