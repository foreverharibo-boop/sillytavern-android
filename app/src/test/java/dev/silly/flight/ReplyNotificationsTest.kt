package dev.silly.flight

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.Person
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Bundle
import android.util.Base64
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class ReplyNotificationsTest {
    @Test fun fourKindsHaveSeparateChannelsCustomMessagesAndCharacterPortraits() {
        val app = RuntimeEnvironment.getApplication()
        val settings = NotificationMessages(app.getSharedPreferences("flight", Context.MODE_PRIVATE))
        settings.save("기존 답장", "기존 번역", "새 스와이프", "새 시뮬")
        val bytes = ByteArrayOutputStream()
        Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, bytes)
        val avatar = "data:image/png;base64," + Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
        val notifications = ReplyNotifications(app)
        val manager = app.getSystemService(NotificationManager::class.java)
        for (kind in listOf("reply", "translation", "swipe", "simulation")) {
            assertTrue(notifications.show(kind, "Alex", avatar))
        }
        val posted = manager.activeNotifications
        assertEquals(4, posted.size)
        assertEquals(4, posted.map { it.notification.channelId }.toSet().size)
        assertEquals(setOf("기존 답장", "기존 번역", "새 스와이프", "새 시뮬"), posted.map {
            val n = it.notification
            assertEquals(Notification.VISIBILITY_SECRET, n.visibility)
            val message = n.extras.getParcelableArray(Notification.EXTRA_MESSAGES)!!.single() as Bundle
            val sender = message.getParcelable<Person>("sender_person")!!
            assertEquals("Alex", sender.name.toString())
            assertEquals(Icon.TYPE_BITMAP, sender.icon!!.type)
            message.getCharSequence("text").toString()
        }.toSet())
        notifications.refreshOptions()
        assertEquals(0, manager.activeNotifications.size)
    }
}
