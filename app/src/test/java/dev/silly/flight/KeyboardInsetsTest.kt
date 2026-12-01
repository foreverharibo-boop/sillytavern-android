package dev.silly.flight

import android.graphics.Insets
import android.view.ViewGroup
import android.view.WindowInsets
import android.webkit.ValueCallback
import android.webkit.WebView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = FlightApp::class)
class KeyboardInsetsTest {
    @Test fun hidingSoftKeyboardKeepsEditorSessionWhileUpdatingLayout() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val session = (activity.application as FlightApp).session
        val scripts = mutableListOf<String>()
        val web = object : WebView(activity) {
            override fun getUrl(): String = session.target
            override fun evaluateJavascript(script: String, callback: ValueCallback<String>?) {
                scripts.add(script)
            }
        }
        val webField = WebSession::class.java.getDeclaredField("webView").apply { isAccessible = true }
        webField.set(session, web)
        try {
            val root = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            fun insets(visible: Boolean) = WindowInsets.Builder()
                .setInsets(WindowInsets.Type.systemBars(), Insets.of(0, 24, 0, 24))
                .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, if (visible) 300 else 0))
                .setVisible(WindowInsets.Type.ime(), visible)
                .build()
            root.dispatchApplyWindowInsets(insets(true))
            assertEquals(300, root.paddingBottom)
            scripts.clear()

            // Phone Link / a physical keyboard can hide the IME during editing.
            root.dispatchApplyWindowInsets(insets(false))
            assertEquals(24, root.paddingBottom)
            assertFalse("IME visibility must not blur the active editor", scripts.any { it.contains("reset()") })

            // Explicitly leaving the app still revokes the previous editor activation.
            controller.pause()
            assertTrue(scripts.any { it.contains("reset()") })
        } finally {
            webField.set(session, null)
            web.destroy()
            controller.stop().destroy()
        }
    }
}
