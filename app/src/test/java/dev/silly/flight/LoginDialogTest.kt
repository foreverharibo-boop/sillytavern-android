package dev.silly.flight

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.text.method.PasswordTransformationMethod
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class, qualifiers = "w360dp-h640dp-mdpi")
class LoginDialogTest {
    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup)
        (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
    private fun inputs(dialog: LoginDialog) = views(dialog.window!!.decorView).filterIsInstance<EditText>()
    private fun button(dialog: LoginDialog, text: String) = views(dialog.window!!.decorView).filterIsInstance<Button>().single { it.text == text }

    @Test fun emptyUsernameStaysOpenThenImeSubmitsOnceWithoutSavingSensitiveViewState() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get().apply { setTheme(R.style.AppTheme) }
        var submissions = 0; var cancelled = 0
        val dialog = LoginDialog(activity, "127.0.0.1", NativeTheme(), { user, password, remember ->
            submissions++; assertEquals("user", user); assertEquals(" secret ", password); assertTrue(remember)
        }, { cancelled++ })
        dialog.show()
        val fields = inputs(dialog)
        assertTrue(fields.none { it.isSaveEnabled || it.hasFocus() })
        assertTrue(fields[1].transformationMethod is PasswordTransformationMethod)
        button(dialog, "로그인").performClick()
        assertTrue(dialog.isShowing); assertEquals(0, submissions)
        assertNotNull(fields[0].error)
        fields[0].setText("user"); fields[1].setText(" secret ")
        fields[1].onEditorAction(EditorInfo.IME_ACTION_DONE)
        button(dialog, "로그인").performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, submissions); assertEquals(0, cancelled)
        assertTrue(fields.all { it.text.isEmpty() }); assertFalse(dialog.isShowing)
        controller.pause().stop().destroy()
    }

    @Test fun backAndCancelClearFieldsWhileActivityReplacementDoesNotCancelRetainedChallenge() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get().apply { setTheme(R.style.AppTheme) }
        for (mode in listOf("cancel", "back", "replacement")) {
            var cancelled = 0
            val dialog = LoginDialog(activity, "127.0.0.1", NativeTheme(), { _, _, _ -> fail("cancel must not submit") }, { cancelled++ })
            dialog.show(); val fields = inputs(dialog)
            fields.forEach { it.setText("private") }
            when (mode) {
                "cancel" -> button(dialog, "취소").performClick()
                "back" -> dialog.onBackPressed()
                else -> dialog.dismissSilently()
            }
            dialog.dismiss(); shadowOf(Looper.getMainLooper()).idle()
            assertEquals(if (mode == "replacement") 0 else 1, cancelled)
            assertTrue(fields.all { it.text.isEmpty() })
        }
        controller.pause().stop().destroy()
    }

    @Test fun uncheckedRememberAndThemeChangePreserveTheSubmittedChoiceAndDraft() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get().apply { setTheme(R.style.AppTheme) }
        val theme = NativeTheme(); var submitted = false
        val dialog = LoginDialog(activity, "127.0.0.1", theme, { user, password, remember ->
            submitted = true; assertEquals("user", user); assertEquals("pass", password); assertFalse(remember)
        }, {})
        dialog.show(); val fields = inputs(dialog)
        fields[0].setText("user"); fields[1].setText("pass")
        views(dialog.window!!.decorView).filterIsInstance<Switch>().single().isChecked = false
        theme.update(DialogPalette.from(listOf(28, 29, 35, 255)))
        assertEquals("pass", fields[1].text.toString())
        assertEquals(theme.palette.foreground, fields[0].currentTextColor)
        button(dialog, "로그인").performClick(); assertTrue(submitted)
        controller.pause().stop().destroy()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun fieldsAreSeparatedAndActionsRemainVisibleWithKeyboard() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get().apply { setTheme(R.style.AppTheme) }
        val theme = NativeTheme()
        val dialog = LoginDialog(activity, "127.0.0.1", theme, { _, _, _ -> }, {})
        dialog.show(); shadowOf(Looper.getMainLooper()).idle()
        val root = dialog.window!!.decorView as ViewGroup
        fun layout(height: Int) {
            root.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST))
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        }
        fun bounds(view: View) = Rect(0, 0, view.width, view.height).also { root.offsetDescendantRectToMyCoords(view, it) }
        layout(600)
        val fields = inputs(dialog)
        assertTrue(bounds(fields[1]).top - bounds(fields[0]).bottom >= 30)
        System.getenv("LOGIN_PREVIEW_DIR")?.let { directory ->
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            File(directory).mkdirs()
            File(directory, "login-light.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            theme.update(DialogPalette.from(listOf(28, 29, 35, 255)))
            root.draw(Canvas(bitmap))
            File(directory, "login-dark.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        layout(280)
        assertTrue(root.measuredHeight <= 280)
        assertTrue(views(root).filterIsInstance<ScrollView>().single().canScrollVertically(1))
        for (view in listOf(button(dialog, "취소"), button(dialog, "로그인"))) {
            val rect = bounds(view)
            assertTrue(rect.top >= 0 && rect.bottom <= root.height)
            assertTrue(view.height >= 48)
        }
        dialog.dismissSilently(); controller.pause().stop().destroy()
    }
}
