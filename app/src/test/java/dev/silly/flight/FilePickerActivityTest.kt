package dev.silly.flight

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.webkit.ValueCallback
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class FilePickerActivityTest {
    private val card = Uri.parse("content://test.documents/card.png")

    private fun pending(activity: MainActivity, callback: ValueCallback<Array<Uri>>) {
        MainActivity::class.java.getDeclaredField("pendingFiles").apply { isAccessible = true }.set(activity, callback)
    }

    private fun deliver(activity: MainActivity, resultCode: Int, data: Intent?) {
        MainActivity::class.java.getDeclaredMethod("onActivityResult", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Intent::class.java)
            .apply { isAccessible = true }.invoke(activity, 30, resultCode, data)
    }

    @Test fun selectedCardReachesWebViewCallbackOnceAndIsNotCancelledOnDestroy() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create()
        val activity = controller.get()
        val received = mutableListOf<Array<Uri>?>()
        pending(activity, ValueCallback { received.add(it) })
        val result = Intent().apply { clipData = ClipData("card", arrayOf("image/png"), ClipData.Item(card)) }
        deliver(activity, Activity.RESULT_OK, result)
        deliver(activity, Activity.RESULT_OK, result)
        controller.destroy()
        assertEquals(1, received.size)
        assertArrayEquals(arrayOf(card), received.single())
    }

    @Test fun cancelledPickerCompletesCallbackWithNullExactlyOnce() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create()
        val received = mutableListOf<Array<Uri>?>()
        pending(controller.get(), ValueCallback { received.add(it) })
        deliver(controller.get(), Activity.RESULT_CANCELED, Intent().setData(card))
        controller.destroy()
        assertEquals(1, received.size)
        assertNull(received.single())
    }

    @Test fun callbackThatStartsAnotherSelectionKeepsTheNewCallback() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create()
        val activity = controller.get()
        var nextCalls = 0
        pending(activity, ValueCallback {
            pending(activity, ValueCallback { nextCalls++ })
        })
        deliver(activity, Activity.RESULT_OK, Intent().setData(card))
        deliver(activity, Activity.RESULT_OK, Intent().setData(card))
        controller.destroy()
        assertEquals(1, nextCalls)
    }
}
