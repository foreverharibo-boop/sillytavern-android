package dev.silly.flight

import android.content.SharedPreferences
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class NotificationMessagesTest {
    @Test fun customMessagesSurviveUpgradeAndBlankMessagesUsePoliteDefaults() {
        val prefs = preferences()
        val messages = NotificationMessages(prefs)
        messages.save("답장했어. 뭐 해? 얼른 와.", "자기야 빨리 와💗")
        val reopened = NotificationMessages(prefs)
        assertEquals("답장했어. 뭐 해? 얼른 와.", reopened.reply)
        assertEquals("자기야 빨리 와💗", reopened.translation)
        messages.save("  ", "")
        assertEquals("새 답장이 도착했습니다.", reopened.reply)
        assertEquals("번역이 완료되었습니다.", reopened.translation)
    }
    private fun preferences(): SharedPreferences {
        val values = mutableMapOf<String, Any?>()
        val changes = mutableMapOf<String, Any?>()
        val editor = Proxy.newProxyInstance(SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java)) { proxy, method, args ->
            when (method.name) {
                "putString", "putBoolean" -> { changes[args!![0] as String] = args[1]; proxy }
                "apply", "commit" -> { values.putAll(changes); changes.clear(); if (method.name == "commit") true else null }
                else -> error("Unexpected Editor method: ${method.name}")
            }
        } as SharedPreferences.Editor
        return Proxy.newProxyInstance(SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "getString", "getBoolean" -> values[args!![0]] ?: args[1]
                "edit" -> editor
                else -> error("Unexpected preferences method: ${method.name}")
            }
        } as SharedPreferences
    }
    @Test fun defaultsKeepBothNotificationsAndHideLockScreenContent() {
        val messages = NotificationMessages(preferences())
        assertTrue(messages.permits("reply")); assertTrue(messages.permits("translation"))
        assertTrue(messages.hideOnLockScreen)
        assertFalse(messages.permits("ready"))
    }
    @Test fun savedChoicesApplyImmediatelyAndSurviveRecreatingSettings() {
        val prefs = preferences()
        val observer = NotificationMessages(prefs)
        NotificationMessages(prefs).saveOptions(true, false)
        assertFalse(observer.permits("reply")); assertTrue(observer.permits("translation"))
        assertFalse(NotificationMessages(prefs).hideOnLockScreen)
        NotificationMessages(prefs).saveOptions(false, true)
        assertTrue(observer.permits("reply")); assertTrue(observer.hideOnLockScreen)
    }
    @Test fun skippedRepliesAreNotReplayedAfterChangingTheOptionButTranslationStillNotifies() {
        val messages = NotificationMessages(preferences())
        val gate = ReplyAlertGate()
        fun deliver(kind: String) = gate.accept("page", kind, "1", true, false) && messages.permits(kind)
        messages.saveOptions(true, true)
        assertFalse(deliver("reply"))
        messages.saveOptions(false, true)
        assertFalse(deliver("reply"))
        assertTrue(deliver("translation"))
        assertFalse(deliver("translation"))
    }
    @Test fun independentCustomTextsSurviveUpgradeAndRespectTranslationOnly() {
        val prefs = preferences()
        val messages = NotificationMessages(prefs)
        messages.save("원래 답장", "원래 번역")
        assertEquals(NotificationMessages.DEFAULT_SWIPE, messages.body("swipe"))
        assertEquals(NotificationMessages.DEFAULT_SIMULATION, messages.body("simulation"))
        messages.save("원래 답장", "원래 번역", "새로 썼어", "시뮬 왔어")
        val reopened = NotificationMessages(prefs)
        assertEquals("새로 썼어", reopened.body("swipe"))
        assertEquals("시뮬 왔어", reopened.body("simulation"))
        reopened.saveOptions(true, true)
        assertFalse(reopened.permits("reply"))
        assertFalse(reopened.permits("swipe"))
        assertTrue(reopened.permits("translation"))
        assertTrue(reopened.permits("simulation"))
        assertEquals("원래 답장", reopened.body("reply"))
        assertEquals("원래 번역", reopened.body("translation"))
        reopened.save(reopened.reply, reopened.translation, " ", "")
        assertEquals(NotificationMessages.DEFAULT_SWIPE, messages.swipe)
        assertEquals(NotificationMessages.DEFAULT_SIMULATION, messages.simulation)
    }
}
