package dev.silly.flight

import android.app.Activity
import android.os.Looper
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class KeyboardDismissTest {
    @Test fun outsideTapHidesNativeKeyboardButEditorTapDoesNot() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val web = SessionWebView(activity)
        activity.setContentView(web)
        web.keyboardGuardReady = true
        val imm = activity.getSystemService(InputMethodManager::class.java)
        val shadow = shadowOf(imm)
        fun tap() {
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(0, 0, action, 20f, 20f, 0)
                web.dispatchTouchEvent(event)
                event.recycle()
            }
            shadowOf(Looper.getMainLooper()).idle()
        }
        try {
            imm.showSoftInput(web, 0)
            assertTrue(shadow.isSoftInputVisible)
            tap()
            assertTrue(shadowOf(web).lastEvaluatedJavascript.contains("shouldDismissKeyboard"))
            shadowOf(web).lastEvaluatedJavascriptCallback.onReceiveValue("false")
            assertTrue("Tapping an editor keeps the IME", shadow.isSoftInputVisible)
            tap()
            shadowOf(web).lastEvaluatedJavascriptCallback.onReceiveValue("true")
            assertFalse("Outside activation explicitly hides the IME", shadow.isSoftInputVisible)

            imm.showSoftInput(web, 0)
            tap()
            val stale = shadowOf(web).lastEvaluatedJavascriptCallback
            tap()
            stale.onReceiveValue("true")
            assertTrue("A later tap cancels the old dismissal", shadow.isSoftInputVisible)
            shadowOf(web).lastEvaluatedJavascriptCallback.onReceiveValue("false")
            assertTrue(shadow.isSoftInputVisible)
        } finally {
            web.destroy()
            controller.pause().stop().destroy()
        }
    }
}
