package dev.silly.flight

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.*
import android.webkit.*
import android.widget.*

class MainActivity : Activity() {
    private lateinit var updateDialog: UpdateDialog
    private val termux get() = (application as FlightApp).termux
    private val session get() = (application as FlightApp).session
    private lateinit var webContainer: FrameLayout
    private lateinit var statusText: TextView
    private lateinit var modeButton: TextView
    private var settingsDialog: Dialog? = null
    private var settingsStatus: TextView? = null
    private lateinit var emptyState: LinearLayout
    private lateinit var header: LinearLayout
    private var toolbarHidden = true
    private var keyboardWasVisible = false
    private var pendingFiles: ValueCallback<Array<Uri>>? = null
    private var pendingStart = false
    private var imageDialog: AlertDialog? = null
    private var saveDialog: SaveFileDialog? = null
    private var authDialog: AlertDialog? = null
    private var authDialogId: Long? = null
    private var authUsername: EditText? = null
    private var authPassword: EditText? = null
    private val blue = Color.rgb(65, 107, 198)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updateDialog = UpdateDialog(this, (application as FlightApp).updater)
        // Retain the existing preference key so upgrades preserve the last toolbar state.
        toolbarHidden = session.prefs.getBoolean("toolbar_hold_hidden", true)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE) }
        root.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val handledTypes = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime()
                val imeVisible = insets.isVisible(WindowInsets.Type.ime())
                if (keyboardWasVisible && !imeVisible) session.resetKeyboard()
                keyboardWasVisible = imeVisible
                val bars = insets.getInsets(handledTypes)
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                // The native container already avoids these areas. Forward zero values
                // so WebView cannot apply safe-area/keyboard spacing a second time.
                // Do not return CONSUMED: descendants still need inset-change updates.
                WindowInsets.Builder(insets)
                    .setInsets(handledTypes, android.graphics.Insets.NONE)
                    .build()
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
        }
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(2), dp(4), dp(2))
        }
        top.addView(ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(28), dp(28)))
        top.addView(TextView(this).apply {
            text = "SillyTavern"; textSize = 16f; setTextColor(ink)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(8), 0, dp(8), 0); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -2, 1f))
        modeButton = TextView(this).apply {
            textSize = 11f; gravity = Gravity.CENTER; isClickable = true; isFocusable = true
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setOnClickListener { toggleMode() }
        }
        top.addView(modeButton, LinearLayout.LayoutParams(dp(110), dp(48)))
        top.addView(iconButton(R.drawable.ic_settings, "설정") { showSettings() }, LinearLayout.LayoutParams(dp(48), dp(48)))
        header = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        header.addView(top)
        // Normal connection text belongs in settings, not a permanent second toolbar row.
        statusText = TextView(this).apply {
            textSize = 11f; setTextColor(Color.rgb(153, 68, 53)); setPadding(dp(16), 0, dp(16), dp(8))
            maxLines = 3; visibility = View.GONE
        }
        header.addView(statusText)
        root.addView(header)
        val content = FrameLayout(this)
        webContainer = FrameLayout(this)
        content.addView(webContainer, FrameLayout.LayoutParams(-1, -1))
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        emptyState = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(28), dp(24), dp(28), dp(24))
            addView(ImageView(this@MainActivity).apply { setImageResource(R.mipmap.ic_launcher) }, LinearLayout.LayoutParams(dp(80), dp(80)))
            addView(TextView(this@MainActivity).apply { text = "SillyTavern에 연결"; textSize = 22f; gravity = Gravity.CENTER; setTextColor(Color.rgb(29,43,69)) })
            addView(TextView(this@MainActivity).apply {
                text = "터먹스에서 실리를 켜고\n접속 주소를 입력해 줘."
                textSize = 14f; gravity = Gravity.CENTER; setLineSpacing(dp(4).toFloat(), 1f); setTextColor(Color.rgb(100,113,133)); setPadding(0,dp(18),0,dp(22))
            })
            addView(button("접속 주소 입력") { showAddress() })
        }
        webContainer.addView(emptyState, FrameLayout.LayoutParams(-1,-1))
        applyToolbarState()
        setContentView(root)
        session.listener = { updateUi() }
        session.filePicker = { cb, params -> openFilePicker(cb, params) }
        session.downloads.imageMenu = { url -> showImageMenu(url) }
        if (!handleRestartLaunch(savedInstanceState != null) && session.prefs.getBoolean("configured", false) && !session.rendererGone) attachWeb()
        updateUi()
    }
    private fun showImageMenu(url: String) {
        if (!session.foreground || isFinishing || isDestroyed || imageDialog?.isShowing == true) return
        imageDialog = AlertDialog.Builder(this).setItems(arrayOf("이미지 저장")) { _, _ ->
            if (url.isEmpty()) session.downloads.saveSelectedImage() else session.downloads.request(url, imageOnly = true)
        }.setNegativeButton("취소", null).create()
        imageDialog?.show()
    }
    private fun showSavePicker() {
        val download = session.downloads.ready ?: return
        if (!session.foreground || session.downloads.pickerOpen || isFinishing || isDestroyed) return
        session.downloads.pickerOpen = true
        saveDialog = SaveFileDialog(this, download, session.downloads,
            save = { name ->
                if (Build.VERSION.SDK_INT < 29 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 43)
                    false
                } else {
                    session.downloads.rename(name)
                    session.downloads.saveToDownloads()
                    true
                }
            },
            choose = { name -> openSaveLocation(name) }
        ).also { it.show() }
    }
    private fun openSaveLocation(name: String): Boolean {
        session.downloads.rename(name)
        val download = session.downloads.ready ?: return false
        try {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = download.mime
                putExtra(Intent.EXTRA_TITLE, download.name)
            }, 42)
            return true
        } catch (_: ActivityNotFoundException) {
            toast("파일을 저장할 앱을 찾지 못했어.")
            return false
        }
    }
    private fun button(label: String, action: (View) -> Unit) = Button(this).apply {
        text = label; textSize = 14f; isAllCaps = false; setTextColor(Color.WHITE)
        minHeight = dp(48); minWidth = dp(160); setPadding(dp(22), 0, dp(22), 0)
        stateListAnimator = null
        background = RippleDrawable(ColorStateList.valueOf(0x30ffffff), surface(blue, 14f), null)
        setOnClickListener(action)
    }
    private fun attachWeb() {
        emptyState.visibility = View.GONE
        session.attach(this, webContainer)
    }
    private fun setToolbarHidden(hidden: Boolean) {
        toolbarHidden = hidden
        session.prefs.edit().putBoolean("toolbar_hold_hidden", hidden).apply()
        applyToolbarState()
    }
    private fun applyToolbarState() {
        header.visibility = if (toolbarHidden) View.GONE else View.VISIBLE
    }

    private fun updateUi() {
        if (isFinishing || isDestroyed) return
        modeButton.text = when {
            session.active -> "백그라운드 켜짐"
            session.keepAliveChoice.enabled -> "백그라운드 대기"
            else -> "백그라운드 꺼짐"
        }
        modeButton.contentDescription = when {
            session.active -> "백그라운드 실행 켜짐. 눌러서 끄기"
            session.keepAliveChoice.enabled -> "백그라운드 켜짐 설정 저장됨. 실행 대기 중. 눌러서 끄기"
            else -> "백그라운드 실행 꺼짐. 눌러서 켜기"
        }
        modeButton.setTextColor(if (session.active) blue else muted)
        modeButton.background = InsetDrawable(surface(if (session.active) Color.rgb(237, 243, 255) else Color.rgb(244, 245, 247), 16f), 0, dp(8), 0, dp(8))
        statusText.text = session.status
        statusText.visibility = if (session.rendererGone || listOf("실패", "확인해", "중단", "취소", "필요해").any { session.status.contains(it) }) View.VISIBLE else View.GONE
        settingsStatus?.text = session.status
        if (session.rendererGone) {
            emptyState.visibility = View.VISIBLE
            emptyState.bringToFront()
        }
        session.consumeServerReady(this)
        showPendingHttpAuth()
        showSavePicker()
    }
    override fun onResume() {
        super.onResume()
        updateDialog.resume()
        session.foreground = true
        session.log("앱 화면 복귀")
        (session.webView as? SessionWebView)?.resumeForForeground()
        session.restoreKeepAlive()
        session.sample { updateUi() }
        termux.onOpen(this)
        updateUi()
    }
    override fun onPause() {
        updateDialog.pause()
        session.resetKeyboard()
        session.foreground = false
        (session.webView as? SessionWebView)?.leaveForeground()
        session.log("앱 화면 벗어남 · 유지=${session.active}")
        if (!session.active) session.webView?.onPause()
        // Never call pauseTimers: active tests keep the same WebView and JS context.
        super.onPause()
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!handleRestartLaunch()) session.log("기존 화면으로 알림/실행 복귀 · 재로드 없음")
        updateUi()
    }
    private fun handleRestartLaunch(restored: Boolean = false): Boolean {
        val requested = intent.getBooleanExtra("refresh_after_restart", false)
        // Consume once; a normal resume or activity recreation must not reload again.
        intent.removeExtra("refresh_after_restart")
        if (!requested || restored || !session.prefs.getBoolean("configured", false)) return false
        session.reload(this)
        attachWeb()
        session.log("서버 재시작 명령으로 실행 · 웹 화면 새로고침")
        return true
    }
    override fun onDestroy() {
        updateDialog.destroy()
        // Keep the challenge, but discard entered text and the old Activity's UI.
        dismissAuthDialog()
        pendingFiles?.onReceiveValue(null); pendingFiles = null
        session.listener = null
        session.filePicker = null
        session.downloads.imageMenu = null
        imageDialog?.dismiss(); imageDialog = null
        if (saveDialog?.isShowing == true) {
            saveDialog?.dismiss()
            session.downloads.pickerOpen = false
        }
        saveDialog = null
        settingsDialog?.dismiss(); settingsDialog = null; settingsStatus = null
        session.detach(this)
        super.onDestroy()
    }
    @Deprecated("Toolbar recovery before moving the task to background")
    override fun onBackPressed() {
        session.dismissSelectPopup { dismissed ->
            if (dismissed || isFinishing || isDestroyed) return@dismissSelectPopup
            if (toolbarHidden) {
                setToolbarHidden(false)
                session.log("뒤로가기 · 상단바 복구")
            } else moveTaskToBack(true)
        }
    }

    private fun dismissAuthDialog() {
        authDialog?.setOnCancelListener(null)
        authDialog?.setOnDismissListener(null)
        authUsername?.text?.clear()
        authPassword?.text?.clear()
        authDialog?.dismiss()
        authDialog = null
        authDialogId = null
        authUsername = null
        authPassword = null
    }

    private fun showPendingHttpAuth() {
        val request = session.httpAuth.pending
        if (authDialogId != request?.id) dismissAuthDialog()
        if (request == null || !session.foreground || isFinishing || isDestroyed) return
        if (authDialogId == request.id && authDialog?.isShowing == true) return
        val username = EditText(this).apply {
            hint = "아이디"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            setSingleLine(); isSaveEnabled = false
        }
        val password = EditText(this).apply {
            hint = "비밀번호"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(); isSaveEnabled = false
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        }
        val remember = CheckBox(this).apply {
            text = "로그인 유지"; isChecked = true; isSaveEnabled = false
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            setPadding(dp(22), dp(8), dp(22), dp(8))
            addView(username); addView(password); addView(remember)
        }
        val dialog = AlertDialog.Builder(this).setTitle("실리 서버 로그인")
            .setMessage("${request.host}\n\n삼성브라우저에서 이 서버에 접속할 때 쓰는 아이디·비밀번호를 입력해 줘.")
            .setView(form)
            .setPositiveButton("로그인", null)
            .setNegativeButton("취소") { _, _ -> session.cancelHttpAuth(request.id) }
            .create()
        authDialog = dialog
        authDialogId = request.id
        authUsername = username
        authPassword = password
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnCancelListener { session.cancelHttpAuth(request.id) }
        dialog.setOnDismissListener {
            username.text.clear(); password.text.clear()
            if (session.httpAuth.pending?.id == request.id) session.cancelHttpAuth(request.id)
            if (authDialogId == request.id) {
                authDialog = null; authDialogId = null; authUsername = null; authPassword = null
            }
        }
        dialog.setOnShowListener {
            val submit = {
                if (username.text.isEmpty()) username.error = "아이디를 입력해 줘."
                else {
                    session.submitHttpAuth(request.id, username.text.toString(), password.text.toString(), remember.isChecked)
                    username.text.clear(); password.text.clear()
                    dialog.dismiss()
                }
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { submit() }
            password.setOnEditorActionListener { _, action, _ ->
                if (action == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) { submit(); true } else false
            }
        }
        form.isFocusableInTouchMode = true; form.requestFocus()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        dialog.show()
    }

    private fun toggleMode() {
        if (session.keepAliveChoice.enabled || session.active) { session.disableKeepAlive(); return }
        if (session.webView?.url == null || session.rendererGone) { toast("먼저 실리에 연결해 줘."); return }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            pendingStart = true
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 20)
        } else confirmStart()
    }
    private fun confirmStart() {
        AlertDialog.Builder(this).setTitle("백그라운드 실행")
            .setMessage("한 번 켜면 직접 끌 때까지 설정을 기억해. 새로고침 후에도 유지하고 앱을 다시 열면 자동으로 켜져.\n배터리 사용량은 늘어날 수 있어.")
            .setPositiveButton("시작") { _, _ ->
                session.enableKeepAlive()
            }.setNegativeButton("취소", null).show()
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 44) {
            if (termux.permitted()) { toast("Termux 실행 권한을 허용했어."); termux.onOpen(this) }
            else toast("자동 실행에는 Termux 실행 권한이 필요해. 앱 정보 → 권한에서도 허용할 수 있어.")
            return
        }
        if (requestCode == 43) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) saveDialog?.retryAfterPermission()
            else toast("바로 저장하려면 저장 권한이 필요해. ‘다른 위치에 저장’도 사용할 수 있어.")
            return
        }
        if (requestCode == 20 && pendingStart) {
            pendingStart = false
            if (grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) toast("알림을 허용해야 답장·번역 완료 알림을 받을 수 있어.")
            confirmStart()
        }
    }
    private val ink = Color.rgb(32, 39, 51)
    private val muted = Color.rgb(119, 126, 138)
    private fun surface(color: Int, radius: Float) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius.toInt()).toFloat()
    }
    private fun iconButton(icon: Int, label: String, action: () -> Unit) = ImageButton(this).apply {
        setImageResource(icon); setColorFilter(ink); contentDescription = label
        setPadding(dp(14), dp(14), dp(14), dp(14))
        background = RippleDrawable(ColorStateList.valueOf(0x12000000), null, surface(Color.WHITE, 24f))
        setOnClickListener { action() }
    }
    private fun settingRow(icon: Int, label: String, subtitle: String? = null, action: () -> Unit): View {
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(56)
            setPadding(dp(14), dp(10), dp(12), dp(10))
            background = RippleDrawable(ColorStateList.valueOf(0x10000000), null, surface(Color.WHITE, 12f))
            isClickable = true; isFocusable = true
            addView(ImageView(this@MainActivity).apply {
                setImageResource(icon); setColorFilter(muted); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(16) })
            val words = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            words.addView(TextView(this@MainActivity).apply {
                text = label; textSize = 14f; setTextColor(ink)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
            if (subtitle != null) words.addView(TextView(this@MainActivity).apply {
                text = subtitle; textSize = 11f; setTextColor(muted); maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE; setPadding(0, dp(4), 0, 0)
            })
            addView(words, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_chevron); setColorFilter(muted)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(16), dp(16)))
            setOnClickListener { action() }
        }
    }
    private fun showSettings() {
        if (settingsDialog?.isShowing == true) return
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(18))
            background = surface(Color.WHITE, 24f)
        }
        val title = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(4), 0, dp(2)) }
        title.addView(TextView(this).apply {
            text = "설정"; textSize = 20f; setTextColor(ink)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        title.addView(iconButton(R.drawable.ic_close, "설정 닫기") { dialog.dismiss() }, LinearLayout.LayoutParams(dp(48), dp(48)))
        card.addView(title)
        settingsStatus = TextView(this).apply {
            text = session.status; textSize = 11f; setTextColor(muted); setPadding(dp(12), 0, dp(12), dp(14))
        }
        card.addView(settingsStatus)
        card.addView(settingRow(R.drawable.ic_server, "접속 주소", session.target) { dialog.dismiss(); showAddress() })
        card.addView(settingRow(R.drawable.ic_server, "Termux 자동 실행", if (termux.enabled) "앱을 열면 꺼진 실리 서버 시작" else "사용 안 함") {
            dialog.dismiss(); showTermuxSettings()
        })
        card.addView(settingRow(R.drawable.ic_refresh, "화면 새로고침") {
            dialog.dismiss()
            AlertDialog.Builder(this).setTitle("화면을 새로고침할까?")
                .setMessage("진행 중인 답장·번역 작업이 끊길 수 있어.")
                .setPositiveButton("새로고침") { _, _ -> session.reload(this); attachWeb() }
                .setNegativeButton("취소", null).show()
        })
        card.addView(settingRow(R.drawable.ic_bell, "알림 설정", "캐릭터 프사 · 잠금화면 · 번역 완료 알림") {
            dialog.dismiss(); showNotificationMessages()
        })
        card.addView(settingRow(R.drawable.ic_bell, "알림 · 배터리") {
            dialog.dismiss(); startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })
        card.addView(settingRow(R.drawable.ic_update, "앱 업데이트", "현재 ${(application as FlightApp).updater.currentVersion}") {
            dialog.dismiss(); updateDialog.show()
        })
        card.addView(settingRow(R.drawable.ic_hide, "상단바 숨기기", "다시 보려면 뒤로가기") { dialog.dismiss(); setToolbarHidden(true) })
        card.addView(View(this).apply { setBackgroundColor(Color.rgb(240, 242, 245)) }, LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(8); bottomMargin = dp(4) })
        val advanced = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val more = TextView(this).apply {
            text = "문제 해결  ›"; textSize = 12f; setTextColor(muted)
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(14), 0)
            minHeight = dp(48); isClickable = true; isFocusable = true
            setOnClickListener {
                val open = advanced.visibility != View.VISIBLE
                advanced.visibility = if (open) View.VISIBLE else View.GONE
                text = if (open) "문제 해결  ⌄" else "문제 해결  ›"
                contentDescription = if (open) "문제 해결 접기" else "문제 해결 펼치기"
            }
        }
        card.addView(more)
        advanced.addView(settingRow(R.drawable.ic_diagnostic, "진단 기록") { dialog.dismiss(); showDiagnostics() })
        advanced.addView(settingRow(R.drawable.ic_reset, "저장된 로그인 지우기") {
            dialog.dismiss()
            session.forgetSavedLogin()
            toast("저장된 로그인을 지웠어. 다음 실행 때 다시 로그인해 줘.")
        })
        card.addView(advanced)
        val limit = (resources.displayMetrics.heightPixels * .8f).toInt()
        val scroll = object : ScrollView(this) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.AT_MOST))
            }
        }.apply { isFillViewport = false; isVerticalScrollBarEnabled = false; addView(card) }
        dialog.setContentView(scroll)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setOnDismissListener { if (settingsDialog === dialog) { settingsDialog = null; settingsStatus = null } }
        settingsDialog = dialog
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(.25f)
        }
    }
    private fun showTermuxSettings() {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(8), dp(22), dp(12))
            isFocusableInTouchMode = true
        }
        val enabled = CheckBox(this).apply { text = "앱을 열 때 실리 서버 자동 실행"; isChecked = termux.enabled }
        form.addView(enabled)
        form.addView(TextView(this).apply {
            text = "같은 폰의 localhost / 127.0.0.1 / ::1 서버만 지원해. 서버가 켜져 있으면 다시 실행하지 않아.\n\n실리 폴더에서 bash start.sh를 실행해. psta처럼 앱을 다시 여는 명령은 사용하지 않아."
            textSize = 13f; setTextColor(muted)
        })
        val folder = EditText(this).apply {
            hint = "실리 설치 폴더"; setSingleLine(); setText(termux.directory)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
        }
        form.addView(folder)
        form.addView(TextView(this).apply {
            text = "처음 한 번 설정\n① Termux의 ~/.termux/termux.properties에 allow-external-apps=true 저장 후 termux-reload-settings 실행\n② 아래 버튼으로 이 앱의 Termux 명령 실행 권한 허용\n\n이 권한은 앱이 Termux에서 명령을 실행하도록 허용해. 설정을 켠 경우에만 위 폴더의 start.sh를 실행해. 강제 중지·절전 제한 때문에 실패하면 Termux를 직접 열어 줘."
            textSize = 12f; setTextColor(muted); setPadding(0, dp(10), 0, dp(10))
        })
        form.addView(button("Termux 실행 권한 허용") {
            if (!termux.installed()) toast("먼저 Termux를 설치해 줘.")
            else if (termux.permitted()) toast("이미 허용돼 있어.")
            else requestPermissions(arrayOf(TermuxLauncher.PERMISSION), 44)
        })
        form.addView(button("Termux 열기") {
            val launch = packageManager.getLaunchIntentForPackage("com.termux")
            if (launch == null) toast("Termux를 찾지 못했어.") else startActivity(launch)
        })
        val dialog = AlertDialog.Builder(this).setTitle("Termux 자동 실행")
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("저장", null).setNegativeButton("취소", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    if (enabled.isChecked && TermuxLaunchPolicy.endpoint(session.target) == null) {
                        toast("같은 폰의 실리 주소에서만 자동 실행할 수 있어.")
                        return@setOnClickListener
                    }
                    termux.save(enabled.isChecked, folder.text.toString()); dialog.dismiss()
                    if (enabled.isChecked) termux.onOpen(this)
                } catch (e: IllegalArgumentException) { folder.error = e.message }
            }
        }
        form.requestFocus()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        dialog.show()
    }

    private fun showNotificationMessages() {
        val messages = NotificationMessages(session.prefs)
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(12))
        }
        form.addView(TextView(this).apply {
            text = "위에는 캐릭터 이름, 아래에는 저장한 문구가 표시돼.\n빈칸으로 저장하면 기본 문구를 사용해."
            textSize = 13f; setTextColor(muted)
            setPadding(0, 0, 0, dp(12))
        })
        fun messageField(label: String, value: String): EditText {
            val labelView = TextView(this).apply {
                text = label; textSize = 14f; setTextColor(ink)
                setPadding(0, dp(12), 0, dp(4))
            }
            form.addView(labelView)
            val field = EditText(this).apply {
                id = View.generateViewId()
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                minLines = 2; maxLines = 4; gravity = Gravity.TOP or Gravity.START
                textSize = 15f; setTextColor(ink); setText(value)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = surface(Color.rgb(245, 247, 250), 12f)
            }
            labelView.labelFor = field.id
            form.addView(field, LinearLayout.LayoutParams(-1, -2))
            return field
        }
        form.addView(TextView(this).apply {
            text = "캐릭터 프사는 자동으로 표시돼. 가져올 수 없으면 기본 아이콘을 사용해."
            textSize = 12f; setTextColor(muted)
        })
        val translationOnly = CheckBox(this).apply {
            text = "답장 알림 생략 · 번역 완료만 받기"; isChecked = messages.translationOnly
        }
        val hideLocked = CheckBox(this).apply {
            text = "잠금화면에서 이름 · 내용 · 프사 숨기기"; isChecked = messages.hideOnLockScreen
        }
        form.addView(translationOnly)
        form.addView(TextView(this).apply {
            text = "번역 완료만 켜면 지원되는 Verba 번역이 적용될 때만 알려 줘. 번역하지 않은 답장은 알림이 없어."
            textSize = 12f; setTextColor(muted); setPadding(dp(12), 0, dp(12), dp(8))
        })
        form.addView(hideLocked)
        form.addView(TextView(this).apply {
            text = "켜면 잠금화면에는 이 알림 자체가 표시되지 않아. 끄면 Android의 잠금화면 알림 설정을 따라."
            textSize = 12f; setTextColor(muted); setPadding(dp(12), 0, dp(12), dp(8))
        })
        val reply = messageField("답장 알림", messages.reply)
        val translation = messageField("번역 알림", messages.translation)
        val dialog = AlertDialog.Builder(this).setTitle("알림 설정")
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("저장") { _, _ ->
                messages.save(reply.text.toString(), translation.text.toString())
                messages.saveOptions(translationOnly.isChecked, hideLocked.isChecked)
                session.refreshNotificationOptions()
                toast("저장했어. 다음 알림부터 적용돼.")
            }
            .setNegativeButton("취소", null)
            .setNeutralButton("기본 문구", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                reply.setText(NotificationMessages.DEFAULT_REPLY)
                translation.setText(NotificationMessages.DEFAULT_TRANSLATION)
            }
        }
        form.isFocusableInTouchMode = true; form.requestFocus()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        dialog.show()
    }
    private fun showAddress() {
        if (session.active || session.keepAliveChoice.starting) { toast("유지 모드를 끈 다음 주소를 바꿔 줘."); return }
        val field = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(); setText(session.target); selectAll(); setPadding(dp(20),dp(12),dp(20),dp(12))
        }
        val dialog = AlertDialog.Builder(this).setTitle("접속 주소")
            .setMessage("같은 폰에서 기본 포트를 쓰면 http://127.0.0.1:8000/ 이야. 삼성브라우저에서 쓰던 실리 주소를 입력해도 돼.")
            .setView(field).setPositiveButton("연결", null).setNegativeButton("취소",null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    val target = UrlRules.normalize(field.text.toString())
                    if (session.webView?.url != null && target == session.target && !session.rendererGone) {
                        dialog.dismiss(); toast("이미 같은 실리가 열려 있어. 새로고침은 메뉴에서 해 줘."); return@setOnClickListener
                    }
                    val connect = {
                        session.connect(this, target); attachWeb(); dialog.dismiss()
                    }
                    if (session.webView?.url != null) {
                        AlertDialog.Builder(this).setTitle("다른 서버로 연결")
                            .setMessage("현재 웹 화면과 진행 중인 작업이 종료돼. 주소를 바꿀까?")
                            .setPositiveButton("변경") { _, _ -> connect() }.setNegativeButton("취소",null).show()
                    } else connect()
                } catch (e: IllegalArgumentException) { field.error = e.message }
                catch (e: IllegalStateException) { field.error = e.message }
            }
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        dialog.show()
    }
    private fun showDiagnostics() {
        session.sample {
            if (isFinishing || isDestroyed) return@sample
            val report = session.report()
            val text = TextView(this).apply { this.text = report; textSize = 12f; setTextIsSelectable(true); setPadding(dp(20),dp(12),dp(20),dp(12)) }
            AlertDialog.Builder(this).setTitle("진단 기록")
                .setView(ScrollView(this).apply { addView(text) })
                .setPositiveButton("복사") { _, _ ->
                    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("SillyTavern 진단",report)); toast("진단 기록을 복사했어.")
                }.setNegativeButton("닫기",null).show()
        }
    }
    @Suppress("DEPRECATION")
    private fun openFilePicker(cb: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
        pendingFiles?.onReceiveValue(null)
        pendingFiles = cb
        return try { startActivityForResult(params.createIntent(), 30); true }
        catch (_: ActivityNotFoundException) { pendingFiles = null; cb.onReceiveValue(null); true }
    }
    @Deprecated("Platform file chooser compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 42) {
            session.downloads.complete(if (resultCode == RESULT_OK) data?.data else null)
            return
        }
        if (requestCode == 30) {
            pendingFiles?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
            pendingFiles = null
        }
    }
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
