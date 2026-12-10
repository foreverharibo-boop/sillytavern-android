package dev.silly.flight

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = FlightApp::class, qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToolbarLayoutTest {
    @Test fun toolbarRemainsCompactAfterThemeChanges() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val header = MainActivity::class.java.getDeclaredField("header").apply { isAccessible = true }.get(activity) as ViewGroup
        val top = header.getChildAt(0) as ViewGroup
        val theme = MainActivity::class.java.getDeclaredField("uiTheme").apply { isAccessible = true }.get(activity) as NativeTheme
        val session = (activity.application as FlightApp).session
        for ((name, palette) in listOf("light" to DialogPalette.from(), "dark" to DialogPalette.from(listOf(28,29,35,255)))) {
            theme.update(palette)
            session.active = name == "dark"
            session.changed()
            top.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(48, View.MeasureSpec.EXACTLY))
            top.layout(0,0,top.measuredWidth,top.measuredHeight)
            val buttons = (0 until top.childCount).map { top.getChildAt(it) }.filterIsInstance<ImageButton>()
            assertEquals(3, buttons.size)
            assertEquals(72, buttons.last().right - buttons.first().left)
            buttons.zipWithNext().forEach { (left, right) -> assertEquals(left.right + 6, right.left) }
            for ((button, size) in buttons.zip(listOf(8f, 16f, 16f))) {
                val bounds = RectF(button.drawable.bounds)
                button.imageMatrix.mapRect(bounds)
                // Check actual transformed drawable bounds, not padding: CENTER can ignore
                // the available space and keep drawing a full-size icon inside a small cell.
                assertEquals(20, button.width)
                assertEquals(size, bounds.width(), 0.01f)
                assertEquals(size, bounds.height(), 0.01f)
                assertTrue(bounds.left >= 0 && bounds.right <= button.width)
                assertTrue(button.hasOnClickListeners())
            }
            assertTrue(buttons.first().contentDescription.contains(if (session.active) "켜짐" else "꺼짐"))
            System.getenv("LOGIN_PREVIEW_DIR")?.let { directory ->
                val bitmap = Bitmap.createBitmap(top.width,top.height,Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap); canvas.drawColor(palette.background); top.draw(canvas)
                File(directory).mkdirs()
                File(directory,"toolbar-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
                bitmap.recycle()
            }
        }
        controller.pause().stop().destroy()
    }
}
