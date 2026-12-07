package dev.silly.flight

import android.app.Activity
import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, qualifiers = "w360dp-h640dp-mdpi")
class WebPageDialogTest {
    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup)
        (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
    private fun request(kind: WebDialogFlow.Kind, message: String = "메시지 2986개에서 2985개로 줄어듭니다.\n이 삭제를 저장할까요?") =
        WebDialogFlow().apply { request(kind, "http://127.0.0.1:8001", message, "원래 값") { _, _ -> } }.pending!!

    @Test fun confirmationKeepsMessageAndNeedsExplicitApproval() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get().apply { setTheme(R.style.AppTheme) }
        val replies = mutableListOf<Boolean>()
        val req = request(WebDialogFlow.Kind.CONFIRM)
        val dialog = WebPageDialog(activity, req, NativeTheme()) { ok, _ -> replies.add(ok) }
        dialog.show()
        val root = dialog.window!!.decorView
        assertTrue(views(root).filterIsInstance<TextView>().any { it.text.toString() == req.message })
        assertTrue(replies.isEmpty())
        val confirm = views(root).filterIsInstance<Button>().single { it.text == "확인" }
        confirm.performClick(); confirm.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(true), replies)
        assertFalse(dialog.isShowing)
        controller.pause().stop().destroy()
    }

    @Test fun cancelAndDismissReplyFalseOnce() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get().apply { setTheme(R.style.AppTheme) }
        for (mode in listOf("button", "back", "lifecycle")) {
            val replies = mutableListOf<Boolean>()
            val dialog = WebPageDialog(activity, request(WebDialogFlow.Kind.CONFIRM), NativeTheme()) { ok, _ -> replies.add(ok) }
            dialog.show()
            when (mode) {
                "button" -> views(dialog.window!!.decorView).filterIsInstance<Button>().single { it.text == "취소" }.performClick()
                "back" -> dialog.onBackPressed()
                else -> dialog.dismiss()
            }
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(mode, listOf(false), replies)
        }
        controller.pause().stop().destroy()
    }

    @Test fun promptDoesNotAutoFocusAndThemeChangePreservesDraft() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get().apply { setTheme(R.style.AppTheme) }
        val theme = NativeTheme()
        var answer: Pair<Boolean, String>? = null
        val dialog = WebPageDialog(activity, request(WebDialogFlow.Kind.PROMPT), theme) { ok, value -> answer = ok to value }
        dialog.show()
        val root = dialog.window!!.decorView
        val field = views(root).filterIsInstance<EditText>().single()
        assertEquals("원래 값", field.text.toString())
        assertFalse(field.hasFocus())
        field.requestFocus(); field.setText("  새 값 🪐  ")
        theme.update(DialogPalette.from(listOf(25, 30, 35, 100)))
        assertEquals("  새 값 🪐  ", field.text.toString())
        assertEquals(theme.palette.foreground, field.currentTextColor)
        views(root).filterIsInstance<Button>().single { it.text == "확인" }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(true to "  새 값 🪐  ", answer)
        controller.pause().stop().destroy()
    }

    @Test
    @Config(qualifiers = "w320dp-h480dp-mdpi")
    fun longMessageScrollsWhileButtonsStayInsideKeyboardSizedWindow() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get().apply { setTheme(R.style.AppTheme) }
        val config = android.content.res.Configuration(activity.resources.configuration).apply { fontScale = 1.5f }
        @Suppress("DEPRECATION")
        activity.resources.updateConfiguration(config, activity.resources.displayMetrics)
        val dialog = WebPageDialog(activity, request(WebDialogFlow.Kind.CONFIRM, "긴 안내 문장입니다.\n".repeat(80)), NativeTheme()) { _, _ -> }
        dialog.show()
        assertEquals(288, dialog.window!!.attributes.width)
        val root = dialog.window!!.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(288, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.AT_MOST))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        assertTrue(root.measuredHeight <= 300)
        val scroll = views(root).filterIsInstance<ScrollView>().single()
        assertTrue(scroll.height > 0)
        assertTrue(scroll.canScrollVertically(1))
        for (button in views(root).filterIsInstance<Button>()) {
            val rect = android.graphics.Rect(0, 0, button.width, button.height)
            (root as ViewGroup).offsetDescendantRectToMyCoords(button, rect)
            assertTrue("button bounds $rect must stay inside ${root.width}x${root.height}",
                rect.top >= 0 && rect.bottom <= root.height && rect.left >= 0 && rect.right <= root.width)
            assertTrue(button.height >= 48)
        }
        dialog.dismiss(); shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    @Test fun alertAndBeforeUnloadHaveCorrectActions() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get().apply { setTheme(R.style.AppTheme) }
        for ((kind, labels) in listOf(WebDialogFlow.Kind.ALERT to listOf("확인"), WebDialogFlow.Kind.BEFORE_UNLOAD to listOf("머무르기", "떠나기"))) {
            val dialog = WebPageDialog(activity, request(kind), NativeTheme()) { _, _ -> }
            dialog.show()
            assertEquals(labels, views(dialog.window!!.decorView).filterIsInstance<Button>().map { it.text.toString() })
            dialog.dismiss(); shadowOf(Looper.getMainLooper()).idle()
        }
        controller.pause().stop().destroy()
    }
}
