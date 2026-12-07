package dev.silly.flight

import android.app.Activity
import android.app.Dialog
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.*

/** Native JavaScript dialogs using the same compact card styling as SaveFileDialog. */
class WebPageDialog(
    activity: Activity,
    request: WebDialogFlow.Request,
    private val theme: NativeTheme,
    private val reply: (Boolean, String) -> Unit,
) : Dialog(activity) {
    private fun dp(n: Int) = (n * context.resources.displayMetrics.density).toInt()
    private var replied = false
    private fun finish(accepted: Boolean, value: String = "") {
        if (replied) return
        replied = true
        // Remove the old window before replying; the next JS dialog may open immediately.
        dismiss()
        reply(accepted, value)
    }

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        val card = object : LinearLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val maximum = (context.resources.displayMetrics.heightPixels * .8f).toInt()
                val allowed = if (View.MeasureSpec.getMode(heightMeasureSpec) == View.MeasureSpec.UNSPECIFIED) maximum
                    else minOf(maximum, View.MeasureSpec.getSize(heightMeasureSpec))
                super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(allowed, View.MeasureSpec.AT_MOST))
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(20), dp(22), dp(16))
            theme.bind(this, NativeTheme.Role.CARD, 20)
        }
        val title = when (request.kind) {
            WebDialogFlow.Kind.ALERT -> "페이지 알림"
            WebDialogFlow.Kind.CONFIRM -> "확인해 주세요"
            WebDialogFlow.Kind.PROMPT -> "입력해 주세요"
            WebDialogFlow.Kind.BEFORE_UNLOAD -> "페이지를 떠날까요?"
        }
        setTitle(title)
        card.addView(TextView(context).apply {
            text = title; textSize = 18f; theme.bind(this, NativeTheme.Role.TEXT); typeface = Typeface.DEFAULT_BOLD
            if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        })
        // Keep the caller's origin visible, including for dialogs from embedded pages.
        card.addView(TextView(context).apply {
            text = request.origin ?: "웹페이지"
            textSize = 11f; theme.bind(this, NativeTheme.Role.MUTED); setPadding(0, dp(5), 0, dp(14))
            textDirection = View.TEXT_DIRECTION_LTR
        })
        val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val message = TextView(context).apply {
            text = request.message.ifEmpty {
                if (request.kind == WebDialogFlow.Kind.BEFORE_UNLOAD) "저장하지 않은 변경 사항이 있을 수 있습니다." else ""
            }
            textSize = 14f; theme.bind(this, NativeTheme.Role.TEXT); setLineSpacing(dp(3).toFloat(), 1f)
            setTextIsSelectable(true)
        }
        content.addView(message)
        val input = if (request.kind == WebDialogFlow.Kind.PROMPT) EditText(context).apply {
            id = View.generateViewId(); textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine(); setText(request.defaultValue); setSelection(text.length)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            theme.bind(this, NativeTheme.Role.FIELD)
            contentDescription = "입력 내용"
        } else null
        input?.let { content.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }) }
        card.addView(ScrollView(context).apply { addView(content); isFillViewport = false },
            LinearLayout.LayoutParams(-1, -2, 1f))
        val buttons = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        fun action(label: String, primary: Boolean, handler: () -> Unit) = Button(context).apply {
            text = label; textSize = 14f; isAllCaps = false
            minWidth = 0; minimumWidth = 0; stateListAnimator = null
            minHeight = dp(48); minimumHeight = dp(48); setPadding(dp(8), dp(8), dp(8), dp(8))
            theme.bind(this, if (primary) NativeTheme.Role.PRIMARY else NativeTheme.Role.SECONDARY)
            setOnClickListener { handler() }
        }
        if (request.kind != WebDialogFlow.Kind.ALERT) {
            buttons.addView(action(if (request.kind == WebDialogFlow.Kind.BEFORE_UNLOAD) "머무르기" else "취소", false) {
                finish(false)
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        }
        buttons.addView(action(if (request.kind == WebDialogFlow.Kind.BEFORE_UNLOAD) "떠나기" else "확인", true) {
            finish(true, input?.text?.toString() ?: "")
        }, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(buttons, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        setContentView(card)
        setCanceledOnTouchOutside(false)
        // Back, navigation, and Activity destruction never approve a destructive action.
        setOnDismissListener { if (!replied) { replied = true; reply(false, "") } }
        window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(minOf(dp(360), context.resources.displayMetrics.widthPixels - dp(32)), -2)
            setGravity(Gravity.CENTER); setWindowAnimations(0); setDimAmount(.3f)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        }
        theme.watch(window)
        card.isFocusableInTouchMode = true; card.requestFocus()
    }
}
