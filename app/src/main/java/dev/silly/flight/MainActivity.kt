package dev.silly.flight

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.*
import android.webkit.*
import android.widget.*

class MainActivity : Activity() {
    private lateinit var uiTheme: NativeTheme
    private lateinit var themeMonitor: ThemeMonitor
    private var themePageLoads = -1
    private val themeReadScript by lazy { assets.open("dialog-theme.js").bufferedReader().use { it.readText() } }
    private lateinit var updateDialog: UpdateDialog
    private val session get() = (application as FlightApp).session
    private lateinit var webContainer: FrameLayout
    private lateinit var statusText: TextView
    private lateinit var modeButton: TextView
    private var settingsDialog: Dialog? = null
    private var settingsStatus: TextView? = null
    private lateinit var emptyState: LinearLayout
    private lateinit var header: LinearLayout
    private var toolbarHidden = true
    private var pendingFiles: ValueCallback<Array<Uri>>? = null
    private var pendingStart = false
    private var destroyingUi = false
    private var imageDialog: AlertDialog? = null
    private var saveDialog: SaveFileDialog? = null
    private var webPageDialog: WebPageDialog? = null
    private var webPageDialogId: Long? = null
    private var authDialog: AlertDialog? = null
    private var appModal: AppModal? = null
    private var authDialogId: Long? = null
    private var authUsername: EditText? = null
    private var authPassword: EditText? = null
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        uiTheme = NativeTheme(session.nativePalette)
        themeMonitor = ThemeMonitor(read = ::readNativePalette, apply = { palette ->
            session.nativePalette = palette
            uiTheme.update(palette)
        })
        updateDialog = UpdateDialog(this, (application as FlightApp).updater, uiTheme)
        // Retain the existing preference key so upgrades preserve the last toolbar state.
        toolbarHidden = session.prefs.getBoolean("toolbar_hold_hidden", true)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; uiTheme.bind(this, NativeTheme.Role.ROOT) }
        root.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val handledTypes = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime()
                // IME visibility only changes layout. Phone Link / hardware keyboards
                // can hide the soft keyboard while the same editor is still in use.
                // Explicit Back, outside activation and leaving the app reset focus.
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
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), 0, dp(2), 0)
        }
        top.addView(ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(24), dp(24)))
        top.addView(TextView(this).apply {
            text = "SillyTavern"; textSize = 14f; uiTheme.bind(this, NativeTheme.Role.TEXT)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(8), 0, dp(8), 0); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -2, 1f))
        modeButton = TextView(this).apply {
            textSize = 10f; gravity = Gravity.CENTER; isClickable = true; isFocusable = true
            setPadding(dp(6), 0, dp(6), 0)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setOnClickListener { toggleMode() }
        }
        top.addView(modeButton, LinearLayout.LayoutParams(-2, dp(48)))
        top.addView(iconButton(R.drawable.ic_settings, "설정") { showSettings() }, LinearLayout.LayoutParams(dp(48), dp(48)))
        header = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        header.addView(top)
        // Normal connection text belongs in settings, not a permanent second toolbar row.
        statusText = TextView(this).apply {
            textSize = 11f; uiTheme.bind(this, NativeTheme.Role.TEXT); setPadding(dp(16), 0, dp(16), dp(8))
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
            addView(TextView(this@MainActivity).apply { text = "SillyTavern에 연결"; textSize = 22f; gravity = Gravity.CENTER; uiTheme.bind(this, NativeTheme.Role.TEXT) })
            addView(TextView(this@MainActivity).apply {
                text = "터먹스에서 실리를 켜고\n접속 주소를 입력해 주세요."
                textSize = 14f; gravity = Gravity.CENTER; setLineSpacing(dp(4).toFloat(), 1f); uiTheme.bind(this, NativeTheme.Role.MUTED); setPadding(0,dp(18),0,dp(22))
            })
            addView(button("접속 주소 입력") { showAddress() })
        }
        webContainer.addView(emptyState, FrameLayout.LayoutParams(-1,-1))
        applyToolbarState()
        setContentView(root)
        uiTheme.watch(window)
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
        imageDialog?.let { it.show(); uiTheme.watch(it) }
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
            choose = { name -> openSaveLocation(name) },
            theme = uiTheme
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
            toast("파일을 저장할 앱을 찾지 못했습니다.")
            return false
        }
    }
    private fun button(label: String, action: (View) -> Unit) = Button(this).apply {
        text = label; textSize = 14f; isAllCaps = false; setTextColor(Color.WHITE)
        minHeight = dp(48); minWidth = dp(160); setPadding(dp(22), 0, dp(22), 0)
        stateListAnimator = null
        uiTheme.bind(this, NativeTheme.Role.PRIMARY, 14)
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
        if (destroyingUi || isFinishing || isDestroyed) return
        modeButton.text = when {
            session.active -> "● 백그라운드 켜짐"
            session.keepAliveChoice.enabled -> "◌ 백그라운드 대기"
            else -> "○ 백그라운드 꺼짐"
        }
        modeButton.contentDescription = when {
            session.active -> "백그라운드 실행 켜짐. 눌러서 끄기"
            session.keepAliveChoice.enabled -> "백그라운드 켜짐 설정 저장됨. 실행 대기 중. 눌러서 끄기"
            else -> "백그라운드 실행 꺼짐. 눌러서 켜기"
        }
        uiTheme.bind(modeButton, if (session.active) NativeTheme.Role.MODE_ON else NativeTheme.Role.MODE_OFF, 16)
        statusText.text = session.status
        statusText.visibility = if (session.rendererGone || listOf("실패", "확인해", "중단", "취소", "필요합니다").any { session.status.contains(it) }) View.VISIBLE else View.GONE
        settingsStatus?.text = session.status
        if (themePageLoads != session.pageLoads) {
            themePageLoads = session.pageLoads
            themeMonitor.stop()
            if (session.foreground) themeMonitor.start()
        }
        if (session.rendererGone) {
            emptyState.visibility = View.VISIBLE
            emptyState.bringToFront()
        }
        showPendingHttpAuth()
        showPendingWebDialog()
        showSavePicker()
    }
    private fun showPendingWebDialog() {
        val request = session.webDialogs.pending
        if (webPageDialogId != request?.id) {
            val previous = webPageDialog
            webPageDialog = null; webPageDialogId = null
            previous?.dismiss()
        }
        if (request == null || !session.foreground || isFinishing || isDestroyed) return
        if (webPageDialogId == request.id && webPageDialog?.isShowing == true) return
        webPageDialogId = request.id
        webPageDialog = WebPageDialog(this, request, uiTheme) { accepted, value ->
            if (session.webDialogs.finish(request.id, accepted, value)) updateUi()
        }.also { it.show() }
    }
    override fun onResume() {
        super.onResume()
        updateDialog.resume()
        session.foreground = true
        themeMonitor.start()
        session.log("앱 화면 복귀")
        (session.webView as? SessionWebView)?.resumeForForeground()
        session.restoreKeepAlive()
        session.sample { updateUi() }
        updateUi()
    }
    override fun onPause() {
        themeMonitor.stop()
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
        destroyingUi = true
        themeMonitor.stop()
        updateDialog.destroy()
        appModal?.dismiss(); appModal = null
        // Detach before resolving JS: a reply can synchronously request a new window.
        session.listener = null
        webPageDialog?.dismiss(); webPageDialog = null; webPageDialogId = null
        session.webDialogs.reset()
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
            .setMessage("${request.host}\n\n삼성브라우저에서 이 서버에 접속할 때 쓰는 아이디·비밀번호를 입력해 주세요.")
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
                if (username.text.isEmpty()) username.error = "아이디를 입력해 주세요."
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
        uiTheme.watch(dialog)
    }

    private fun toggleMode() {
        if (session.keepAliveChoice.enabled || session.active) { session.disableKeepAlive(); return }
        if (session.webView?.url == null || session.rendererGone) { toast("먼저 실리에 연결해 주세요."); return }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            pendingStart = true
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 20)
        } else confirmStart()
    }
    private fun confirmStart() {
        AlertDialog.Builder(this).setTitle("백그라운드 실행")
            .setMessage("직접 끄기 전까지 설정이 유지됩니다. 새로고침 후에도 유지되며 앱을 다시 열면 자동으로 켜집니다.\n배터리 사용량은 늘어날 수 있습니다.")
            .setPositiveButton("시작") { _, _ ->
                session.enableKeepAlive()
            }.setNegativeButton("취소", null).show().also { uiTheme.watch(it) }
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 43) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) saveDialog?.retryAfterPermission()
            else toast("바로 저장하려면 저장 권한이 필요합니다. ‘다른 위치에 저장’도 사용할 수 있습니다.")
            return
        }
        if (requestCode == 20 && pendingStart) {
            pendingStart = false
            if (grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) toast("알림을 허용해야 답장·번역 완료 알림을 받을 수 있습니다.")
            confirmStart()
        }
    }
    private val ink get() = uiTheme.palette.foreground
    private fun iconButton(icon: Int, label: String, action: () -> Unit) = ImageButton(this).apply {
        setImageResource(icon); setColorFilter(ink); contentDescription = label
        setPadding(dp(14), dp(14), dp(14), dp(14))
        uiTheme.bind(this, NativeTheme.Role.ICON, 24)
        setOnClickListener { action() }
    }
    private fun settingRow(icon: Int, label: String, subtitle: String? = null, action: () -> Unit): View {
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(48)
            setPadding(dp(10), dp(7), dp(8), dp(7))
            uiTheme.bind(this, NativeTheme.Role.ROW)
            isClickable = true; isFocusable = true
            addView(ImageView(this@MainActivity).apply {
                setImageResource(icon); uiTheme.bind(this, NativeTheme.Role.ICON_MUTED); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(12) })
            val words = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            words.addView(TextView(this@MainActivity).apply {
                text = label; textSize = 13f; uiTheme.bind(this, NativeTheme.Role.TEXT)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
            if (subtitle != null) words.addView(TextView(this@MainActivity).apply {
                text = subtitle; textSize = 10f; uiTheme.bind(this, NativeTheme.Role.MUTED); maxLines = 2
                ellipsize = TextUtils.TruncateAt.MIDDLE; setPadding(0, dp(2), 0, 0)
            })
            addView(words, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_chevron); uiTheme.bind(this, NativeTheme.Role.ICON_MUTED)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(16), dp(16)))
            setOnClickListener { action() }
        }
    }
    private fun showSettings() {
        themeMonitor.refresh()
        if (settingsDialog?.isShowing == true) return
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(4), dp(12), dp(12))
            uiTheme.bind(this, NativeTheme.Role.CARD, 20)
        }
        val title = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(4), 0, dp(2)) }
        title.addView(TextView(this).apply {
            text = "설정"; textSize = 18f; uiTheme.bind(this, NativeTheme.Role.TEXT)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        title.addView(iconButton(R.drawable.ic_close, "설정 닫기") { dialog.dismiss() }, LinearLayout.LayoutParams(dp(48), dp(48)))
        card.addView(title)
        settingsStatus = TextView(this).apply {
            text = session.status; textSize = 10f; uiTheme.bind(this, NativeTheme.Role.MUTED); setPadding(dp(12), 0, dp(12), dp(6))
        }
        card.addView(settingsStatus)
        val tabs = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        card.addView(tabs)
        card.addView(View(this).apply { uiTheme.bind(this, NativeTheme.Role.DIVIDER) }, LinearLayout.LayoutParams(-1, dp(1)))
        val pages = List(3) { LinearLayout(this).apply { orientation = LinearLayout.VERTICAL } }
        pages.forEach { card.addView(it) }
        val tabButtons = listOf("일반", "알림", "관리").mapIndexed { index, name ->
            TextView(this).apply {
                text = name; textSize = 12f; gravity = Gravity.CENTER
                minHeight = dp(48); isClickable = true; isFocusable = true
                setPadding(dp(4), dp(8), dp(4), dp(8))
                setOnClickListener {
                    pages.forEachIndexed { i, page -> page.visibility = if (i == index) View.VISIBLE else View.GONE }
                    for (i in 0 until tabs.childCount) {
                        val tab = tabs.getChildAt(i) as TextView
                        tab.isSelected = i == index
                        tab.typeface = Typeface.create("sans-serif", if (i == index) Typeface.BOLD else Typeface.NORMAL)
                        uiTheme.bind(tab, if (i == index) NativeTheme.Role.TAB_SELECTED else NativeTheme.Role.TAB, 8)
                    }
                }
                tabs.addView(this, LinearLayout.LayoutParams(0, -2, 1f))
            }
        }
        pages[0].addView(settingRow(R.drawable.ic_server, "접속 주소", session.target) { dialog.dismiss(); showAddress() })
        pages[0].addView(settingRow(R.drawable.ic_dice, "캐릭터 랜덤 뽑기", "안 해본 캐 · 해본 캐 · 전체") { dialog.dismiss(); showRandomCharacter() })
        pages[0].addView(settingRow(R.drawable.ic_refresh, "화면 새로고침") {
            dialog.dismiss(); showRefreshConfirmation()
        })
        pages[0].addView(settingRow(R.drawable.ic_hide, "상단바 숨기기", "다시 보려면 뒤로가기") { dialog.dismiss(); setToolbarHidden(true) })
        pages[1].addView(settingRow(R.drawable.ic_bell, "알림 설정", "캐릭터 프사 · 잠금화면 · 번역 완료 알림") {
            dialog.dismiss(); showNotificationMessages()
        })
        pages[1].addView(settingRow(R.drawable.ic_bell, "알림 · 배터리", "Android 시스템 설정 열기") {
            dialog.dismiss(); startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })
        pages[2].addView(settingRow(R.drawable.ic_update, "앱 업데이트", "현재 ${(application as FlightApp).updater.currentVersion}") {
            dialog.dismiss(); updateDialog.show()
        })
        pages[2].addView(View(this).apply { uiTheme.bind(this, NativeTheme.Role.DIVIDER) }, LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(4); bottomMargin = dp(4) })
        val advanced = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val more = TextView(this).apply {
            text = "문제 해결  ›"; textSize = 12f; uiTheme.bind(this, NativeTheme.Role.MUTED)
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(14), 0)
            minHeight = dp(48); isClickable = true; isFocusable = true
            setOnClickListener {
                val open = advanced.visibility != View.VISIBLE
                advanced.visibility = if (open) View.VISIBLE else View.GONE
                text = if (open) "문제 해결  ⌄" else "문제 해결  ›"
                contentDescription = if (open) "문제 해결 접기" else "문제 해결 펼치기"
            }
        }
        pages[2].addView(more)
        advanced.addView(settingRow(R.drawable.ic_diagnostic, "진단 기록") { dialog.dismiss(); showDiagnostics() })
        advanced.addView(settingRow(R.drawable.ic_reset, "저장된 로그인 지우기") {
            dialog.dismiss()
            session.forgetSavedLogin()
            toast("저장된 로그인 정보를 삭제했습니다. 다음 실행 때 다시 로그인해 주세요.")
        })
        pages[2].addView(advanced)
        tabButtons[0].performClick()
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
        uiTheme.watch(dialog.window)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(.25f)
        }
    }
    private fun showRefreshConfirmation() {
        withDialogTheme {
            val modal = AppModal(this, "화면 새로고침", uiTheme)
            modal.body.addView(modal.note("화면을 새로고침하시겠어요?\n진행 중인 답장·번역 작업이 중단될 수 있습니다.", 14f))
            modal.actions("새로고침") { session.reload(this); attachWeb() }
            showAppModal(modal)
        }
    }
    private fun showRandomCharacter() {
        val web = session.webView
        val load = session.pageLoads
        if (web == null || !UrlRules.sameOrigin(web.url, session.target)) {
            toast("실리태번에 연결한 뒤 사용해 주세요."); return
        }
        val palette = assets.open("popup-palette.js").bufferedReader().use { it.readText() }
        val picker = assets.open("random-character.js").bufferedReader().use { it.readText() }
        web.evaluateJavascript(palette + "\n" + picker + "\nBoolean(window.__sillyFlightRandomCharacterV1?.open())") { result ->
            if (web === session.webView && load == session.pageLoads && result != "true")
                toast("캐릭터 목록을 불러온 뒤 다시 열어 주세요.")
        }
    }
    private fun readNativePalette(done: (DialogPalette?) -> Unit) {
        val web = session.webView
        val load = session.pageLoads
        if (web == null || !UrlRules.sameOrigin(web.url, session.target)) { done(null); return }
        web.evaluateJavascript(themeReadScript) { result ->
            if (web !== session.webView || load != session.pageLoads) { done(null); return@evaluateJavascript }
            val palette = try {
                val json = org.json.JSONObject(result ?: "{}")
                fun color(name: String): List<Int>? = json.optJSONArray(name)?.let { value ->
                    if (value.length() != 4) null else (0..3).map { value.getInt(it) }
                }
                val bg = color("background"); val fg = color("foreground")
                if (bg == null && fg == null) null else DialogPalette.from(bg, fg)
            } catch (_: Exception) { null }
            done(palette)
        }
    }
    private fun withDialogTheme(show: () -> Unit) {
        themeMonitor.refresh()
        if (!isFinishing && !isDestroyed && session.foreground) show()
    }
    private fun showAppModal(modal: AppModal) {
        appModal?.dismiss()
        appModal = modal
        modal.setOnDismissListener { if (appModal === modal) appModal = null }
        modal.show()
    }
    private fun showNotificationMessages() = withDialogTheme {
        val messages = NotificationMessages(session.prefs)
        val modal = AppModal(this, "알림 설정", uiTheme)
        modal.body.addView(modal.note("캐릭터 이름과 사진이 함께 표시됩니다.\n사진을 불러올 수 없으면 기본 아이콘을 사용합니다."),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        val translationOnly = modal.option("번역 완료만 받기",
            "일반·스와이프 답장은 번역 적용 후 알려드립니다. 시뮬레이션 완료 알림은 별도로 받습니다.", messages.translationOnly)
        val hideLocked = modal.option("잠금화면에서 알림 숨기기",
            "이름·내용·사진을 포함한 알림 전체를 숨깁니다. 끄면 휴대폰의 알림 설정을 따릅니다.", messages.hideOnLockScreen)
        modal.body.addView(View(this).apply { uiTheme.bind(this, NativeTheme.Role.DIVIDER) },
            LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(6); bottomMargin = dp(4) })
        val reply = modal.field("답장 알림 문구", messages.reply)
        val translation = modal.field("번역 알림 문구", messages.translation)
        val swipe = modal.field("스와이프 답장 알림 문구", messages.swipe)
        val simulation = modal.field("시뮬레이션 답장 알림 문구", messages.simulation)
        modal.body.addView(modal.note("빈칸으로 저장하면 기본 문구를 사용합니다."),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        modal.body.addView(modal.action("기본 문구로 되돌리기") {
            reply.setText(NotificationMessages.DEFAULT_REPLY)
            translation.setText(NotificationMessages.DEFAULT_TRANSLATION)
            swipe.setText(NotificationMessages.DEFAULT_SWIPE)
            simulation.setText(NotificationMessages.DEFAULT_SIMULATION)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        modal.actions("저장") {
            messages.save(reply.text.toString(), translation.text.toString(), swipe.text.toString(), simulation.text.toString())
            messages.saveOptions(translationOnly.isChecked, hideLocked.isChecked)
            session.refreshNotificationOptions()
            toast("저장했습니다. 다음 알림부터 적용됩니다.")
        }
        showAppModal(modal)
    }
    private fun showAddress() {
        if (session.active || session.keepAliveChoice.starting) { toast("유지 모드를 끈 다음 주소를 변경해 주세요."); return }
        val field = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(); setText(session.target); selectAll(); setPadding(dp(20),dp(12),dp(20),dp(12))
        }
        val dialog = AlertDialog.Builder(this).setTitle("접속 주소")
            .setMessage("같은 휴대폰에서 기본 포트를 사용하면 http://127.0.0.1:8000/ 입니다. 브라우저에서 사용하던 실리 주소를 입력하셔도 됩니다.")
            .setView(field).setPositiveButton("연결", null).setNegativeButton("취소",null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    val target = UrlRules.normalize(field.text.toString())
                    if (session.webView?.url != null && target == session.target && !session.rendererGone) {
                        dialog.dismiss(); toast("이미 같은 실리가 열려 있습니다. 새로고침은 메뉴에서 해 주세요."); return@setOnClickListener
                    }
                    val connect = {
                        session.connect(this, target); attachWeb(); dialog.dismiss()
                    }
                    if (session.webView?.url != null) {
                        AlertDialog.Builder(this).setTitle("다른 서버로 연결")
                            .setMessage("현재 웹 화면과 진행 중인 작업이 종료됩니다. 접속 주소를 변경하시겠어요?")
                            .setPositiveButton("변경") { _, _ -> connect() }.setNegativeButton("취소",null).show().also { uiTheme.watch(it) }
                    } else connect()
                } catch (e: IllegalArgumentException) { field.error = e.message }
                catch (e: IllegalStateException) { field.error = e.message }
            }
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        dialog.show()
        uiTheme.watch(dialog)
    }
    private fun showDiagnostics() {
        session.sample {
            if (isFinishing || isDestroyed) return@sample
            val report = session.report()
            val text = TextView(this).apply { this.text = report; textSize = 12f; setTextIsSelectable(true); setPadding(dp(20),dp(12),dp(20),dp(12)) }
            AlertDialog.Builder(this).setTitle("진단 기록")
                .setView(ScrollView(this).apply { addView(text) })
                .setPositiveButton("복사") { _, _ ->
                    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("SillyTavern 진단",report)); toast("진단 기록을 복사했습니다.")
                }.setNegativeButton("닫기",null).show().also { uiTheme.watch(it) }
        }
    }
    @Suppress("DEPRECATION")
    private fun openFilePicker(cb: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
        pendingFiles?.onReceiveValue(null)
        pendingFiles = cb
        return try { startActivityForResult(params.createIntent(), 30); true }
        catch (_: ActivityNotFoundException) {
            pendingFiles = null
            cb.onReceiveValue(null)
            toast("파일을 선택할 앱을 찾지 못했습니다.")
            true
        }
    }
    @Deprecated("Platform file chooser compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 42) {
            session.downloads.complete(if (resultCode == RESULT_OK) data?.data else null)
            return
        }
        if (requestCode == 30) {
            val callback = pendingFiles
            pendingFiles = null
            if (callback == null) return
            val files = FilePickerResult.parse(resultCode, data)
            session.log("파일 선택 결과 · 성공=${resultCode == RESULT_OK} · 개수=${files?.size ?: 0}")
            callback.onReceiveValue(files)
            if (resultCode == RESULT_OK && files == null) {
                toast("선택한 파일을 전달받지 못했습니다. 다시 선택해 주세요.")
            }
        }
    }
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
