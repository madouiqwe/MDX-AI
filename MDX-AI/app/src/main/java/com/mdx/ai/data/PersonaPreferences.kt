package com.mdx.ai.data

import android.content.Context

/**
 * App settings. Personal memory stays OFF unless the user explicitly adds facts and enables it.
 * Goods memory (items) is always on and lives in Room, independent from these preferences.
 */
class PersonaPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("mdx_persona_v3", Context.MODE_PRIVATE)

    fun style(): String = prefs.getString("style", "worker") ?: "worker"
    fun setStyle(value: String) { prefs.edit().putString("style", value).apply() }

    fun voiceEnabled(): Boolean = prefs.getBoolean("voice_enabled", true)
    fun setVoiceEnabled(value: Boolean) { prefs.edit().putBoolean("voice_enabled", value).apply() }

    /** Off by default: no personal facts are sent unless the user explicitly opts in. */
    fun memoryConsent(): Boolean = prefs.getBoolean("memory_consent", false)
    fun setMemoryConsent(value: Boolean) { prefs.edit().putBoolean("memory_consent", value).apply() }

    /** Empty means the address built into the APK. */
    fun serverUrl(): String = prefs.getString("server_url", "") ?: ""
    fun serverToken(): String = prefs.getString("server_token", "") ?: ""
    fun setServer(url: String, token: String) {
        prefs.edit().putString("server_url", url).putString("server_token", token).apply()
    }

    fun voiceId(): String = prefs.getString("voice_id", "") ?: ""
    fun setVoiceId(value: String) { prefs.edit().putString("voice_id", value).apply() }

    // ---- last referenced item (used for "جبتها" / "خلاص" without a name)
    fun lastItemId(): Long = prefs.getLong("last_item_id", 0L)
    fun setLastItemId(value: Long) { prefs.edit().putLong("last_item_id", value).apply() }

    // ---- three daily summary moments (before work, noon, evening)
    fun summaryEnabled(slot: Int): Boolean = prefs.getBoolean("summary_enabled_$slot", true)
    fun setSummaryEnabled(slot: Int, value: Boolean) {
        prefs.edit().putBoolean("summary_enabled_$slot", value).apply()
    }

    fun summaryTime(slot: Int): String = prefs.getString("summary_time_$slot", DEFAULT_SUMMARY_TIMES[slot]) ?: DEFAULT_SUMMARY_TIMES[slot]
    fun setSummaryTime(slot: Int, value: String) {
        prefs.edit().putString("summary_time_$slot", value).apply()
    }

    fun notificationAsked(): Boolean = prefs.getBoolean("notification_asked", false)
    fun setNotificationAsked() { prefs.edit().putBoolean("notification_asked", true).apply() }

    companion object {
        const val SLOT_MORNING = 0
        const val SLOT_NOON = 1
        const val SLOT_EVENING = 2
        val DEFAULT_SUMMARY_TIMES = arrayOf("02:30", "12:00", "18:00")
        val SLOT_LABELS = arrayOf("قبل الخروج", "الظهر بعد العمل", "العشية للشراء")
    }
}
