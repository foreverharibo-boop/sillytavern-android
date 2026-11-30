package dev.silly.flight

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.graphics.Bitmap
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.view.View
import android.widget.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class NativeThemeTest {
    private val dark = DialogPalette.from(listOf(24, 35, 29, 200), listOf(240, 240, 240, 255))
    @Test fun openModalChangesColorWithoutLosingDraftSelectionFocusOrToggle() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get().apply { setTheme(R.style.AppTheme) }
        val theme = NativeTheme()
        val modal = AppModal(activity, "알림 설정", theme)
        val field = modal.field("알림 문구", "수정 중인 알림 문구")
        val toggle = modal.option("번역 완료만 받기", "번역이 적용되면 알려드립니다.", true)
        modal.actions("저장") {}; modal.show()
        field.requestFocus(); field.setSelection(2, 5)
        assertTrue(theme.update(dark))
        assertTrue(modal.isShowing); assertTrue(field.hasFocus()); assertTrue(toggle.isChecked)
        assertEquals("수정 중인 알림 문구", field.text.toString())
        assertEquals(2, field.selectionStart); assertEquals(5, field.selectionEnd)
        assertEquals(dark.foreground, field.currentTextColor)
        assertEquals(dark.foreground, toggle.currentTextColor)
        val painted = field.background
        assertFalse(theme.update(dark)); assertSame(painted, field.background)
        modal.dismiss(); controller.pause().stop().destroy()
    }
    @Test fun toolbarAndAlertFollowThemeWithoutReplacingConfirmationHandler() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get().apply { setTheme(R.style.AppTheme) }
        val theme = NativeTheme()
        val root = theme.bind(LinearLayout(activity), NativeTheme.Role.ROOT)
        val title = theme.bind(TextView(activity), NativeTheme.Role.TEXT)
        val mode = theme.bind(TextView(activity), NativeTheme.Role.MODE_ON)
        root.addView(title); root.addView(mode); activity.setContentView(root); theme.watch(activity.window)
        val field = EditText(activity).apply { setText("사용자 입력"); setSelection(3) }
        var accepted = 0
        val dialog = AlertDialog.Builder(activity).setTitle("접속 주소").setView(field).setPositiveButton("연결", null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { accepted++ } }
        dialog.show(); shadowOf(Looper.getMainLooper()).idle(); theme.watch(dialog)
        theme.update(dark)
        assertEquals(dark.background, (root.background as ColorDrawable).color)
        assertEquals(dark.foreground, title.currentTextColor)
        assertEquals(dark.background, mode.currentTextColor)
        assertEquals(dark.background, activity.window.statusBarColor)
        assertEquals("사용자 입력", field.text.toString()); assertEquals(3, field.selectionStart)
        assertEquals(dark.foreground, field.currentTextColor)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); assertEquals(1, accepted)
        assertTrue(dialog.isShowing)
        dialog.dismiss(); controller.pause().stop().destroy()
    }
    @Test fun filePhotosStayUntintedWhenThemeChanges() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val theme = NativeTheme()
        val image = ImageView(controller.get()).apply { setImageBitmap(Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)) }
        theme.bind(image, NativeTheme.Role.PREVIEW, 16)
        theme.update(dark)
        assertNull(image.colorFilter)
        controller.pause().stop().destroy()
    }
    @Test fun imageMenuRowsCreatedAfterShowUseCurrentTheme() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get().apply { setTheme(R.style.AppTheme) }
        val theme = NativeTheme(dark)
        val dialog = theme.show(AlertDialog.Builder(activity).setItems(arrayOf("이미지 저장")) { _, _ -> })
        shadowOf(Looper.getMainLooper()).idle()
        val list = dialog.listView
        list.measure(View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.AT_MOST))
        list.layout(0, 0, list.measuredWidth, list.measuredHeight)
        assertTrue(list.childCount > 0)
        assertEquals(dark.foreground, (list.getChildAt(0) as TextView).currentTextColor)
        dialog.dismiss(); controller.pause().stop().destroy()
    }
    @Test fun monitorReadsOnlyInForegroundAndIgnoresLateReplies() {
        val replies = mutableListOf<(DialogPalette?) -> Unit>()
        val applied = mutableListOf<DialogPalette>()
        val monitor = ThemeMonitor(read = { replies.add(it) }, apply = { applied.add(it) })
        val clock = shadowOf(Looper.getMainLooper())
        monitor.start(); monitor.start(); monitor.refresh()
        assertEquals(1, replies.size)
        clock.idleFor(Duration.ofSeconds(3)); assertEquals(1, replies.size)
        replies[0](dark); assertEquals(listOf(dark), applied)
        clock.idleFor(Duration.ofSeconds(1)); assertEquals(2, replies.size)
        monitor.stop(); replies[1](DialogPalette.from())
        clock.idleFor(Duration.ofSeconds(5)); assertEquals(2, replies.size); assertEquals(1, applied.size)
        monitor.start(); assertEquals(3, replies.size)
        replies[1](DialogPalette.from()); assertEquals(1, applied.size)
        replies[2](dark); assertEquals(2, applied.size)
        monitor.stop()
    }
    @Test fun failedThemeReadKeepsExistingPaletteAndAllowsRetry() {
        var reads = 0; var changes = 0
        val monitor = ThemeMonitor(read = { reads++; if (reads == 1) throw IllegalStateException("not ready") else it(null) }, apply = { changes++ })
        monitor.start(); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertEquals(2, reads); assertEquals(0, changes)
        monitor.stop()
    }
}
