package dev.silly.flight

import android.content.SharedPreferences

/** Read at notification time so saved edits apply without reloading the page. */
class NotificationMessages(private val prefs: SharedPreferences) {
    val reply: String get() = prefs.getString(REPLY_KEY, null).orEmpty().ifBlank { DEFAULT_REPLY }
    val translation: String get() = prefs.getString(TRANSLATION_KEY, null).orEmpty().ifBlank { DEFAULT_TRANSLATION }

    val translationOnly: Boolean get() = prefs.getBoolean("notification_translation_only", false)
    val hideOnLockScreen: Boolean get() = prefs.getBoolean("notification_hide_locked", true)

    fun saveOptions(translationOnly: Boolean, hideOnLockScreen: Boolean) {
        prefs.edit().putBoolean("notification_translation_only", translationOnly)
            .putBoolean("notification_hide_locked", hideOnLockScreen).apply()
    }

    fun permits(kind: String): Boolean = kind == "translation" || (kind == "reply" && !translationOnly)

    fun body(kind: String): String = if (kind == "translation") translation else reply

    fun save(reply: String, translation: String) {
        prefs.edit()
            .putString(REPLY_KEY, reply.trim().ifBlank { DEFAULT_REPLY })
            .putString(TRANSLATION_KEY, translation.trim().ifBlank { DEFAULT_TRANSLATION })
            .apply()
    }

    companion object {
        const val DEFAULT_REPLY = "답장했어. 뭐 해? 얼른 와."
        const val DEFAULT_TRANSLATION = "다 됐어. 이제 읽어봐."
        private const val REPLY_KEY = "notification_reply_message"
        private const val TRANSLATION_KEY = "notification_translation_message"
    }
}
