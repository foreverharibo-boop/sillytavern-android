package dev.silly.flight

import android.os.Looper
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class WebDialogActivityTest {
    private fun dialog(activity: MainActivity) = MainActivity::class.java.getDeclaredField("webPageDialog")
        .apply { isAccessible = true }.get(activity) as WebPageDialog?

    @Test fun backgroundRequestWaitsForForegroundAndDestructionCancelsIt() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start()
        val activity = controller.get()
        val session = (activity.application as FlightApp).session
        val replies = mutableListOf<Boolean>()
        session.webDialogs.request(WebDialogFlow.Kind.CONFIRM, "http://127.0.0.1:8001", "삭제 확인") { ok, _ -> replies.add(ok) }
        session.changed()
        assertNull(dialog(activity))
        assertTrue(replies.isEmpty())
        controller.resume()
        assertTrue(dialog(activity)?.isShowing == true)
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(false), replies)
        assertNull(session.webDialogs.pending)
    }

    @Test fun clearedRequestDismissesOldWindowWithoutCancellingNextRequest() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val session = (activity.application as FlightApp).session
        val replies = mutableListOf<String>()
        session.webDialogs.request(WebDialogFlow.Kind.CONFIRM, "http://127.0.0.1:8001", "first") { ok, _ -> replies.add("first:$ok") }
        session.changed()
        val first = dialog(activity)!!
        session.webDialogs.reset()
        session.webDialogs.request(WebDialogFlow.Kind.PROMPT, "http://127.0.0.1:8001", "second") { ok, _ -> replies.add("second:$ok") }
        session.changed()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(first.isShowing)
        assertNotSame(first, dialog(activity))
        assertTrue(dialog(activity)!!.isShowing)
        assertEquals("second", session.webDialogs.pending!!.message)
        assertEquals(listOf("first:false"), replies)
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("first:false", "second:false"), replies)
    }
}
