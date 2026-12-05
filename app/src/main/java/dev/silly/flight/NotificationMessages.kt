package dev.silly.flight

import android.content.SharedPreferences

/** Read at notification time so saved edits apply without reloading the page. */
class NotificationMessages(private val prefs: SharedPreferences) {
    val reply: String get() = prefs.getString(REPLY_KEY, null).orEmpty().ifBlank { DEFAULT_REPLY }
    val translation: String get() = prefs.getString(TRANSLATION_KEY, null).orEmpty().ifBlank { DEFAULT_TRANSLATION }

    val swipe: String get() = prefs.getString(SWIPE_KEY, null).orEmpty().ifBlank { DEFAULT_SWIPE }
    val simulation: String get() = prefs.getString(SIMULATION_KEY, null).orEmpty().ifBlank { DEFAULT_SIMULATION }

    val translationOnly: Boolean get() = prefs.getBoolean("notification_translation_only", false)
    val hideOnLockScreen: Boolean get() = prefs.getBoolean("notification_hide_locked", true)

    fun saveOptions(translationOnly: Boolean, hideOnLockScreen: Boolean) {
        prefs.edit().putBoolean("notification_translation_only", translationOnly)
            .putBoolean("notification_hide_locked", hideOnLockScreen).apply()
    }

    fun permits(kind: String): Boolean = kind == "translation" || kind == "simulation" || (kind in setOf("reply", "swipe") && !translationOnly)

    fun body(kind: String): String = when (kind) {
        "translation" -> translation
        "swipe" -> swipe
        "simulation" -> simulation
        else -> reply
    }

    fun save(reply: String, translation: String, swipe: String = this.swipe, simulation: String = this.simulation) {
        prefs.edit()
            .putString(REPLY_KEY, reply.trim().ifBlank { DEFAULT_REPLY })
            .putString(TRANSLATION_KEY, translation.trim().ifBlank { DEFAULT_TRANSLATION })
            .putString(SWIPE_KEY, swipe.trim().ifBlank { DEFAULT_SWIPE })
            .putString(SIMULATION_KEY, simulation.trim().ifBlank { DEFAULT_SIMULATION })
            .apply()
    }

    companion object {
        const val DEFAULT_REPLY = "새 답장이 도착했습니다."
        const val DEFAULT_TRANSLATION = "번역이 완료되었습니다."
        const val DEFAULT_SWIPE = "새 스와이프 답장이 도착했습니다."
        const val DEFAULT_SIMULATION = "시뮬레이션 답장이 도착했습니다."
        private const val SWIPE_KEY = "notification_swipe_message"
        private const val SIMULATION_KEY = "notification_simulation_message"
        private const val REPLY_KEY = "notification_reply_message"
        private const val TRANSLATION_KEY = "notification_translation_message"
    }
}
