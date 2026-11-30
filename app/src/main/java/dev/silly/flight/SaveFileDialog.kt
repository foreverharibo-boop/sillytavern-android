package dev.silly.flight

import android.app.Activity
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.*

/** A compact confirmation for every export, with an optional system location picker. */
class SaveFileDialog(
    private val activity: Activity,
    private val item: DownloadTransfer.Ready,
    private val bridge: DownloadBridge,
    private val save: (String) -> Boolean,
    private val choose: (String) -> Boolean,
    private val theme: NativeTheme = NativeTheme(),
) : Dialog(activity) {
    private fun dp(n: Int) = (n * context.resources.displayMetrics.density).toInt()
    private val ink get() = theme.palette.foreground
    private val muted get() = theme.palette.muted
    private var bitmap: Bitmap? = null
    private val preview = ImageView(context)
    private val name = EditText(context)
    private lateinit var saveButton: Button
    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(20), dp(22), dp(12))
            theme.bind(this, NativeTheme.Role.CARD, 24)
        }
        val isImage = item.mime.startsWith("image/") || item.name.substringAfterLast('.').lowercase() in setOf("png", "jpg", "jpeg", "webp", "gif", "avif")
        val heading = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        heading.addView(TextView(context).apply {
            text = if (isImage) "이미지 저장" else "파일 저장"
            textSize = 20f; theme.bind(this, NativeTheme.Role.TEXT); typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, -2, 1f))
        heading.addView(ImageButton(context).apply {
            setImageResource(R.drawable.ic_close); setColorFilter(muted)
            theme.bind(this, NativeTheme.Role.ICON_MUTED, 24); contentDescription = "저장 취소"
            setOnClickListener { cancel() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        card.addView(heading)
        preview.apply {
            setImageResource(R.drawable.ic_file); scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(12), dp(12), dp(12), dp(12)); theme.bind(this, NativeTheme.Role.PREVIEW, 16)
            clipToOutline = true
            contentDescription = if (isImage) "저장할 이미지 미리보기" else "저장할 파일"
        }
        card.addView(preview, LinearLayout.LayoutParams(-1, dp(if (isImage) 160 else 76)).apply { topMargin = dp(10) })
        card.addView(TextView(context).apply {
            text = "${item.name.substringAfterLast('.', "파일").uppercase()} · ${Formatter.formatShortFileSize(context, item.file.length())}"
            textSize = 12f; theme.bind(this, NativeTheme.Role.MUTED); gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(16))
        })
        val label = TextView(context).apply { text = "파일 이름"; textSize = 12f; theme.bind(this, NativeTheme.Role.MUTED) }
        card.addView(label)
        name.apply {
            id = View.generateViewId(); setSingleLine(); textSize = 14f; setTextColor(ink)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(item.name); setPadding(dp(12), dp(12), dp(12), dp(12))
            theme.bind(this, NativeTheme.Role.FIELD)
        }
        label.labelFor = name.id
        card.addView(name, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        card.addView(TextView(context).apply {
            text = "다운로드 폴더에 저장됩니다."; textSize = 12f; theme.bind(this, NativeTheme.Role.MUTED)
            setPadding(0, dp(10), 0, dp(16))
        })
        saveButton = Button(context).apply {
            text = "저장"; textSize = 15f; isAllCaps = false; setTextColor(Color.WHITE)
            theme.bind(this, NativeTheme.Role.PRIMARY, 14)
            setOnClickListener { if (save(name.text.toString())) dismiss() }
        }
        card.addView(saveButton, LinearLayout.LayoutParams(-1, dp(50)))
        card.addView(TextView(context).apply {
            text = "다른 위치에 저장"; textSize = 13f; theme.bind(this, NativeTheme.Role.MUTED); gravity = Gravity.CENTER
            isClickable = true; isFocusable = true
            setOnClickListener { if (choose(name.text.toString())) dismiss() }
        }, LinearLayout.LayoutParams(-1, dp(48)))
        val scroll = object : ScrollView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val maximum = (context.resources.displayMetrics.heightPixels * .78f).toInt()
                val allowed = if (View.MeasureSpec.getMode(heightMeasureSpec) == View.MeasureSpec.UNSPECIFIED) maximum
                    else minOf(maximum, View.MeasureSpec.getSize(heightMeasureSpec))
                super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(allowed, View.MeasureSpec.AT_MOST))
            }
        }.apply { isFillViewport = false; addView(card) }
        setContentView(scroll)
        // Configure before Dialog.show() attaches the window, not in its posted
        // onShow callback: otherwise the initial frame can use the theme's bounds.
        window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(minOf(dp(360), context.resources.displayMetrics.widthPixels - dp(32)), -2)
            setGravity(Gravity.CENTER)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
            setWindowAnimations(0)
            setDimAmount(.3f)
        }
        theme.watch(window)
        // Keep the keyboard closed until the user explicitly edits the name.
        card.isFocusableInTouchMode = true; card.requestFocus()
        setOnCancelListener { bridge.discard() }
        setOnDismissListener {
            preview.setImageDrawable(null); bitmap?.recycle(); bitmap = null
        }
        setOnShowListener {
            if (isImage) bridge.preview(item) { image ->
                if (isShowing && !activity.isDestroyed) {
                    if (image != null) { bitmap = image; preview.clearColorFilter(); preview.setImageBitmap(image) }
                } else image?.recycle()
            }
        }
    }
    fun retryAfterPermission() { if (isShowing) saveButton.performClick() }
}
