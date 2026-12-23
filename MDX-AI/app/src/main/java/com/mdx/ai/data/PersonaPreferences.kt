package com.mdx.ai.data

import android.content.Context

class PersonaPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("mdx_persona_v3", Context.MODE_PRIVATE)
    fun style(): String = prefs.getString("style", "comprehensive") ?: "comprehensive"
    fun setStyle(value: String) { prefs.edit().putString("style", value).apply() }
    fun voiceEnabled(): Boolean = prefs.getBoolean("voice_enabled", true)
    fun setVoiceEnabled(value: Boolean) { prefs.edit().putBoolean("voice_enabled", value).apply() }
    // Off by default: no long-term facts are sent unless the user explicitly opts in.
    fun memoryConsent(): Boolean = prefs.getBoolean("memory_consent", false)
    fun setMemoryConsent(value: Boolean) { prefs.edit().putBoolean("memory_consent", value).apply() }
    fun voiceId(): String = prefs.getString("voice_id", "") ?: ""
    fun setVoiceId(value: String) { prefs.edit().putString("voice_id", value).apply() }
}
