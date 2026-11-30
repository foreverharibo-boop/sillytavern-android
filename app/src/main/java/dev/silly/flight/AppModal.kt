package dev.silly.flight

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.*

/** Native controls: page scripts cannot read notification drafts or activate confirmation buttons. */
class AppModal(activity: Activity, title: String, val palette: DialogPalette) : Dialog(activity) {
    fun dp(n: Int) = (n * context.resources.displayMetrics.density).toInt()
    fun surface(color: Int, border: Boolean = false) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(12).toFloat()
        if (border) setStroke(dp(1).coerceAtLeast(1), palette.line)
    }
    val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(12), dp(20), dp(16))
        background = surface(palette.background, true).apply { cornerRadius = dp(20).toFloat() }
    }
    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(context).apply {
            text = title; textSize = 18f; setTextColor(palette.foreground)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(0, dp(6), 0, dp(6))
            if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(ImageButton(context).apply {
            setImageResource(R.drawable.ic_close); setColorFilter(palette.muted)
            contentDescription = "닫기"; setPadding(dp(14), dp(14), dp(14), dp(14))
            background = RippleDrawable(ColorStateList.valueOf(palette.line), null, surface(Color.WHITE))
            setOnClickListener { cancel() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        card.addView(header)
        card.addView(body, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        val scroll = object : ScrollView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val max = (context.resources.displayMetrics.heightPixels * .86f).toInt()
                val allowed = if (View.MeasureSpec.getMode(heightMeasureSpec) == View.MeasureSpec.UNSPECIFIED) max
                    else minOf(max, View.MeasureSpec.getSize(heightMeasureSpec))
                super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(allowed, View.MeasureSpec.AT_MOST))
            }
        }.apply { isFillViewport = false; addView(card); clipToOutline = true; background = surface(palette.background).apply { cornerRadius = dp(20).toFloat() } }
        setContentView(scroll)
        setCanceledOnTouchOutside(true)
        window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(minOf(dp(400), context.resources.displayMetrics.widthPixels - dp(32)), -2)
            setGravity(Gravity.CENTER); setDimAmount(.32f); setWindowAnimations(0)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        }
        card.isFocusableInTouchMode = true; card.requestFocus()
    }
    fun note(text: String, size: Float = 12f) = TextView(context).apply {
        this.text = text; textSize = size; setTextColor(palette.muted)
        setLineSpacing(dp(3).toFloat(), 1f)
    }
    fun option(label: String, description: String, checked: Boolean): Switch {
        val toggle = Switch(context).apply {
            text = label; textSize = 14f; setTextColor(palette.foreground); isChecked = checked
            switchPadding = dp(12); minimumHeight = dp(48)
            thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(palette.foreground, palette.muted))
            trackTintList = ColorStateList.valueOf(palette.line)
        }
        body.addView(toggle, LinearLayout.LayoutParams(-1, -2))
        body.addView(note(description), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        return toggle
    }
    fun field(label: String, value: String): EditText {
        val heading = note(label).apply { setTextColor(palette.foreground); setPadding(0, dp(12), 0, dp(6)) }
        body.addView(heading)
        val field = EditText(context).apply {
            id = View.generateViewId(); textSize = 14f; setTextColor(palette.foreground)
            setHintTextColor(palette.muted); setText(value)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 1; maxLines = 3; minimumHeight = dp(48); gravity = Gravity.TOP or Gravity.START
            setPadding(dp(12), dp(12), dp(12), dp(12)); background = surface(palette.field, true)
        }
        heading.labelFor = field.id; body.addView(field, LinearLayout.LayoutParams(-1, -2))
        return field
    }
    fun action(label: String, primary: Boolean = false, onClick: () -> Unit) = Button(context).apply {
        text = label; textSize = 14f; isAllCaps = false; stateListAnimator = null
        minWidth = 0; minimumWidth = 0; minHeight = dp(48); minimumHeight = dp(48)
        setPadding(dp(10), dp(8), dp(10), dp(8))
        setTextColor(if (primary) palette.background else palette.foreground)
        background = RippleDrawable(ColorStateList.valueOf(palette.line), surface(if (primary) palette.foreground else palette.field, !primary), null)
        setOnClickListener { onClick() }
    }
    fun actions(confirm: String, onConfirm: () -> Unit) {
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(action("취소") { cancel() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        row.addView(action(confirm, true) { onConfirm(); dismiss() }, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })
    }
}
