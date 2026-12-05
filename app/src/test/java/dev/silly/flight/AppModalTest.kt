package dev.silly.flight

import android.app.Activity
import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ScrollView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, qualifiers = "w360dp-h640dp-mdpi")
class AppModalTest {
    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup)
        (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()

    @Test
    @Config(qualifiers = "w320dp-h480dp-mdpi")
    fun smallScreenAndLargeTextAllowScrollingToActions() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get().apply { setTheme(R.style.AppTheme) }
        val config = android.content.res.Configuration(activity.resources.configuration).apply { fontScale = 1.5f }
        @Suppress("DEPRECATION")
        activity.resources.updateConfiguration(config, activity.resources.displayMetrics)
        val modal = AppModal(activity, "알림 설정", DialogPalette.from(listOf(30, 35, 40, 100)))
        modal.option("잠금화면에서 알림 숨기기", "이름·내용·사진을 포함한 알림 전체를 숨깁니다.", true)
        repeat(4) { modal.field("알림 문구", "길게 작성한 알림 문구를 그대로 저장합니다.\n두 번째 줄도 표시합니다.") }
        modal.actions("저장") {}
        modal.show()
        assertEquals(288, modal.window!!.attributes.width)
        val root = modal.window!!.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(288, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(260, View.MeasureSpec.AT_MOST))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val scroll = views(root).filterIsInstance<ScrollView>().single()
        assertTrue(scroll.canScrollVertically(1))
        scroll.fullScroll(View.FOCUS_DOWN)
        assertTrue(scroll.scrollY > 0)
        assertFalse(scroll.canScrollVertically(1))
        modal.dismiss(); controller.pause().stop().destroy()
    }

    @Test fun compactWindowHasReadableFieldsAndNoAutomaticKeyboardFocus() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get().apply { setTheme(R.style.AppTheme) }
        val modal = AppModal(activity, "알림 설정", DialogPalette.from())
        modal.option("번역 완료만 받기", "베르바·긴르바 번역이 적용되면 알려드립니다.", true)
        val field = modal.field("번역 알림 문구", "자기야 빨리 와💗")
        modal.actions("저장") {}
        modal.show()
        assertEquals(328, modal.window!!.attributes.width)
        assertFalse(field.hasFocus())
        val root = modal.window!!.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(328, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(280, View.MeasureSpec.AT_MOST))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        assertTrue(root.measuredHeight <= 280)
        assertEquals("자기야 빨리 와💗", field.text.toString())
        assertTrue(views(root).filterIsInstance<Button>().all { it.minimumHeight >= 48 })
        field.requestFocus()
        assertTrue(field.hasFocus())
        modal.dismiss(); controller.pause().stop().destroy()
    }

    @Test fun cancelDoesNotSaveAndConfirmRunsExactlyOnce() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get().apply { setTheme(R.style.AppTheme) }
        var saves = 0
        fun open() = AppModal(activity, "화면 새로고침", DialogPalette.from()).apply {
            actions("새로고침") { saves++ }; show()
        }
        val cancelled = open()
        views(cancelled.window!!.decorView).filterIsInstance<Button>().single { it.text == "취소" }.performClick()
        assertEquals(0, saves); assertFalse(cancelled.isShowing)
        val confirmed = open()
        views(confirmed.window!!.decorView).filterIsInstance<Button>().single { it.text == "새로고침" }.performClick()
        assertEquals(1, saves); assertFalse(confirmed.isShowing)
        controller.pause().stop().destroy()
    }
}
