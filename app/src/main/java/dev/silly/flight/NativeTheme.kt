package dev.silly.flight

import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsetsController
import android.widget.*
import java.util.WeakHashMap

/** Paint existing native views in place; never recreate dialogs or change editable state. */
class NativeTheme(initial: DialogPalette = DialogPalette.from()) {
    var palette = initial; private set
    enum class Role { TEXT, MUTED, ROOT, CARD, SURFACE, PREVIEW, FIELD, PRIMARY, SECONDARY, ICON, ICON_MUTED, ROW, DIVIDER, SWITCH, PROGRESS, MODE_ON, MODE_OFF, STATUS_ON, STATUS_OFF, TAB, TAB_SELECTED }
    private data class Binding(val role: Role, val radius: Int)
    private val views = WeakHashMap<View, Binding>()
    private val windows = WeakHashMap<Window, Boolean>()
    private val alerts = WeakHashMap<AlertDialog, Boolean>()

    fun <T : View> bind(view: T, role: Role, radius: Int = 12): T {
        val binding = Binding(role, radius)
        views[view] = binding; paint(view, binding)
        return view
    }
    fun update(next: DialogPalette): Boolean {
        if (palette == next) return false
        palette = next
        alerts.keys.toList().filter { it.isShowing }.forEach { paintAlert(it) }
        views.entries.toList().forEach { paint(it.key, it.value) }
        windows.keys.toList().forEach { paintWindow(it) }
        return true
    }
    fun watch(window: Window?) { if (window != null) { windows[window] = true; paintWindow(window) } }
    fun watch(dialog: AlertDialog) {
        alerts[dialog] = true; watch(dialog.window)
        // List rows are created after Dialog.show(); color new rows as they attach, too.
        dialog.listView?.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
            override fun onChildViewAdded(parent: View?, child: View?) { child?.let(::paintAlertView) }
            override fun onChildViewRemoved(parent: View?, child: View?) = Unit
        })
        paintAlert(dialog)
    }
    fun show(builder: AlertDialog.Builder): AlertDialog = builder.show().also { watch(it) }
    private fun dp(view: View, n: Int) = (n * view.resources.displayMetrics.density).toInt()
    private fun shape(view: View, color: Int, radius: Int, border: Boolean = false) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(view, radius).toFloat()
        if (border) setStroke(dp(view, 1).coerceAtLeast(1), palette.line)
    }
    private fun paint(view: View, binding: Binding) {
        val p = palette
        when (binding.role) {
            Role.TEXT -> (view as TextView).setTextColor(p.foreground)
            Role.MUTED -> (view as TextView).setTextColor(p.muted)
            Role.ROOT -> view.setBackgroundColor(p.background)
            Role.CARD -> view.background = shape(view, p.background, binding.radius, true)
            Role.SURFACE -> view.background = shape(view, p.field, binding.radius)
            Role.PREVIEW -> (view as ImageView).apply {
                background = shape(view, p.field, binding.radius)
                if (drawable is BitmapDrawable) clearColorFilter() else setColorFilter(p.muted)
            }
            Role.DIVIDER -> view.setBackgroundColor(p.line)
            Role.FIELD -> (view as EditText).apply {
                setTextColor(p.foreground); setHintTextColor(p.muted); highlightColor = p.line
                background = shape(view, p.field, binding.radius, true)
                if (Build.VERSION.SDK_INT >= 29) {
                    textCursorDrawable?.mutate()?.setTint(p.foreground)
                    textSelectHandle?.mutate()?.setTint(p.foreground)
                    textSelectHandleLeft?.mutate()?.setTint(p.foreground)
                    textSelectHandleRight?.mutate()?.setTint(p.foreground)
                }
            }
            Role.PRIMARY, Role.SECONDARY -> (view as TextView).apply {
                val primary = binding.role == Role.PRIMARY
                setTextColor(if (primary) p.background else p.foreground)
                background = RippleDrawable(ColorStateList.valueOf(p.line), shape(view, if (primary) p.foreground else p.field, binding.radius, !primary), null)
            }
            Role.ICON, Role.ICON_MUTED -> (view as ImageView).apply {
                setColorFilter(if (binding.role == Role.ICON) p.foreground else p.muted)
                if (view is ImageButton) background = RippleDrawable(ColorStateList.valueOf(p.line), null, shape(view, Color.WHITE, binding.radius))
            }
            Role.ROW -> view.background = RippleDrawable(ColorStateList.valueOf(p.line), null, shape(view, Color.WHITE, binding.radius))
            Role.STATUS_ON, Role.STATUS_OFF -> (view as ImageView).apply {
                val lightGreen = Color.rgb(106, 218, 153)
                val darkGreen = Color.rgb(24, 126, 72)
                val lit = if (DialogPalette.contrast(p.background, lightGreen) > DialogPalette.contrast(p.background, darkGreen)) lightGreen else darkGreen
                val lightGray = Color.rgb(164, 164, 164)
                val darkGray = Color.rgb(106, 106, 106)
                val unlit = if (DialogPalette.contrast(p.background, lightGray) > DialogPalette.contrast(p.background, darkGray)) lightGray else darkGray
                setColorFilter(if (binding.role == Role.STATUS_ON) lit else unlit)
                background = RippleDrawable(ColorStateList.valueOf(p.line), null, shape(view, Color.WHITE, binding.radius))
            }
            Role.SWITCH -> (view as Switch).apply {
                setTextColor(p.foreground)
                thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(p.foreground, p.muted))
                trackTintList = ColorStateList.valueOf(p.line)
            }
            Role.PROGRESS -> (view as ProgressBar).apply {
                progressTintList = ColorStateList.valueOf(p.foreground)
                progressBackgroundTintList = ColorStateList.valueOf(p.line)
                indeterminateTintList = ColorStateList.valueOf(p.foreground)
            }
            Role.MODE_ON, Role.MODE_OFF -> (view as TextView).apply {
                val active = binding.role == Role.MODE_ON
                setTextColor(if (active) p.foreground else p.muted)
                background = RippleDrawable(ColorStateList.valueOf(p.line), null, shape(view, Color.WHITE, binding.radius))
            }
            Role.TAB, Role.TAB_SELECTED -> (view as TextView).apply {
                val selected = binding.role == Role.TAB_SELECTED
                setTextColor(if (selected) p.foreground else p.muted)
                background = RippleDrawable(ColorStateList.valueOf(p.line),
                    if (selected) shape(view, p.field, binding.radius) else null,
                    shape(view, Color.WHITE, binding.radius))
            }
        }
    }
    private fun paintAlert(dialog: AlertDialog) {
        val root = dialog.window?.decorView ?: return
        dialog.window?.setBackgroundDrawable(shape(root, palette.background, 20, true))
        paintAlertView(root)
    }
    private fun paintAlertView(view: View) {
        when (view) {
            is EditText -> paint(view, Binding(Role.FIELD, 10))
            is Switch -> paint(view, Binding(Role.SWITCH, 12))
            is CompoundButton -> {
                view.setTextColor(palette.foreground)
                view.buttonTintList = ColorStateList.valueOf(palette.foreground)
            }
            is Button -> { view.setTextColor(palette.foreground); paint(view, Binding(Role.ROW, 10)) }
            is TextView -> { view.setTextColor(palette.foreground); view.setHintTextColor(palette.muted) }
            is ProgressBar -> paint(view, Binding(Role.PROGRESS, 0))
            is ImageView -> view.setColorFilter(palette.muted)
            is ViewGroup -> if ((view.background as? ColorDrawable)?.color?.let { Color.alpha(it) > 0 } == true) view.setBackgroundColor(palette.background)
        }
        if (view is AbsListView) view.selector = ColorDrawable(palette.line)
        if (view is ViewGroup) for (i in 0 until view.childCount) paintAlertView(view.getChildAt(i))
    }
    @Suppress("DEPRECATION")
    private fun paintWindow(window: Window) {
        window.statusBarColor = palette.background; window.navigationBarColor = palette.background
        val light = DialogPalette.contrast(palette.background, Color.BLACK) >= DialogPalette.contrast(palette.background, Color.WHITE)
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.apply {
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            setSystemBarsAppearance(if (light) mask else 0, mask)
        } else {
            val mask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            window.decorView.systemUiVisibility = (window.decorView.systemUiVisibility and mask.inv()) or if (light) mask else 0
        }
    }
}
