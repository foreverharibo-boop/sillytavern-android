package dev.silly.flight

import android.app.Activity
import android.app.Dialog
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.*

/** A compact, themed login card. Credentials never enter saved view state. */
class LoginDialog(
    activity: Activity,
    host: String,
    theme: NativeTheme,
    private val submit: (String, String, Boolean) -> Unit,
    private val cancelRequest: () -> Unit,
) : Dialog(activity) {
    private fun dp(n: Int) = (n * context.resources.displayMetrics.density).toInt()
    private var finished = false
    private val username: EditText
    private val password: EditText
    private val remember: Switch

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setTitle("서버 로그인")
        val card = object : LinearLayout(context) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                val maximum = (context.resources.displayMetrics.heightPixels * .8f).toInt()
                val allowed = if (View.MeasureSpec.getMode(heightSpec) == View.MeasureSpec.UNSPECIFIED) maximum
                    else minOf(maximum, View.MeasureSpec.getSize(heightSpec))
                super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(allowed, View.MeasureSpec.AT_MOST))
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(16))
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            theme.bind(this, NativeTheme.Role.CARD, 18)
        }
        card.addView(TextView(context).apply {
            text = "서버 로그인"; textSize = 18f; typeface = Typeface.DEFAULT_BOLD
            theme.bind(this, NativeTheme.Role.TEXT)
            if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        })
        card.addView(TextView(context).apply {
            text = host; textSize = 11f; maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            textDirection = View.TEXT_DIRECTION_LTR
            theme.bind(this, NativeTheme.Role.MUTED)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(16) })
        val form = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun field(label: String, secret: Boolean): EditText {
            val heading = TextView(context).apply {
                text = label; textSize = 12f; theme.bind(this, NativeTheme.Role.TEXT)
            }
            form.addView(heading, LinearLayout.LayoutParams(-1, -2).apply {
                if (secret) topMargin = dp(16)
                bottomMargin = dp(7)
            })
            val input = EditText(context).apply {
                id = View.generateViewId(); hint = if (secret) "비밀번호 입력" else "아이디 입력"
                textSize = 14f; setSingleLine(); isSaveEnabled = false
                inputType = InputType.TYPE_CLASS_TEXT or if (secret) InputType.TYPE_TEXT_VARIATION_PASSWORD
                    else InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                imeOptions = if (secret) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NEXT
                minimumHeight = dp(48); gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(13), dp(12), dp(13), dp(12))
                theme.bind(this, NativeTheme.Role.FIELD, 10)
            }
            heading.labelFor = input.id
            form.addView(input, LinearLayout.LayoutParams(-1, -2))
            return input
        }
        username = field("아이디", false)
        password = field("비밀번호", true)
        username.nextFocusForwardId = password.id
        remember = Switch(context).apply {
            text = "로그인 정보 저장"; textSize = 13f; isChecked = true; isSaveEnabled = false
            minimumHeight = dp(48); switchPadding = dp(12)
            theme.bind(this, NativeTheme.Role.SWITCH)
        }
        form.addView(remember, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        form.addView(TextView(context).apply {
            text = "다음 실행부터 자동으로 로그인합니다."; textSize = 11f
            theme.bind(this, NativeTheme.Role.MUTED)
        })
        card.addView(ScrollView(context).apply { addView(form); isFillViewport = false },
            LinearLayout.LayoutParams(-1, -2, 1f))
        val actions = LinearLayout(context)
        fun action(label: String, primary: Boolean, click: () -> Unit) = Button(context).apply {
            text = label; textSize = 13f; isAllCaps = false; stateListAnimator = null
            minWidth = 0; minimumWidth = 0; minHeight = dp(48); minimumHeight = dp(48)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            theme.bind(this, if (primary) NativeTheme.Role.PRIMARY else NativeTheme.Role.SECONDARY, 10)
            setOnClickListener { click() }
        }
        actions.addView(action("취소", false) { cancel() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        actions.addView(action("로그인", true) { submitLogin() }, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        password.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) { submitLogin(); true } else false
        }
        setContentView(card)
        setCanceledOnTouchOutside(false)
        setOnDismissListener {
            username.text.clear(); password.text.clear()
            if (!finished) { finished = true; cancelRequest() }
        }
        window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(minOf(dp(320), context.resources.displayMetrics.widthPixels - dp(40)), -2)
            setGravity(Gravity.CENTER); setDimAmount(.3f); setWindowAnimations(0)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        }
        theme.watch(window)
        card.isFocusableInTouchMode = true; card.requestFocus()
    }

    private fun submitLogin() {
        if (finished) return
        if (username.text.isEmpty()) { username.error = "아이디를 입력해 주세요."; username.requestFocus(); return }
        val user = username.text.toString()
        val secret = password.text.toString()
        val save = remember.isChecked
        finished = true
        dismiss()
        submit(user, secret, save)
    }

    /** Activity recreation/navigation must not cancel a newer or retained challenge. */
    fun dismissSilently() { finished = true; dismiss() }
}
