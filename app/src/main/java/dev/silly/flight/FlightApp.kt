package dev.silly.flight

import android.annotation.SuppressLint
import android.app.Application
import android.content.*
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.*
import android.webkit.*
import android.view.ViewGroup
import org.json.JSONObject

class FlightApp : Application() {
    val updater: AppUpdater by lazy { AppUpdater(this) }
    lateinit var session: WebSession
    override fun onCreate() {
        super.onCreate()
        WebView.setWebContentsDebuggingEnabled(false)
        session = WebSession(this)
    }
}

class WebSession(private val app: FlightApp) {
    val prefs = app.getSharedPreferences("flight", Context.MODE_PRIVATE)
    var webView: WebView? = null
        private set
    private var wrappedContext: MutableContextWrapper? = null
    private var loadRequested = false
    private var mainPageFailed = false
    var target: String = prefs.getString("server", "http://127.0.0.1:8000/")!!
        private set
    val keepAliveChoice = KeepAliveChoice(prefs.getBoolean("keep_alive_enabled", false)) {
        prefs.edit().putBoolean("keep_alive_enabled", it).apply()
    }
    var nativePalette = DialogPalette.from()
    var active = false
    var foreground = false
    var pageLoads = 0
    var status = "터먹스에서 실리를 실행하고 연결해 주세요."
    var rendererGone = false
    var lastProbe: JSONObject? = null
    var listener: (() -> Unit)? = null
    var filePicker: ((ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams) -> Boolean)? = null
    val httpAuth = HttpAuthFlow()
    val webDialogs = WebDialogFlow()
    val downloads = DownloadBridge(app, this)
    private val replyNotifications = ReplyNotifications(app)
    private val replyGate = ReplyAlertGate()
    private var alertPort: WebMessagePort? = null
    private var alertToken: String? = null
    private var alertLoad = -1
    private var alertBridgeReady = false
    private var receivedAlertEvents = 0
    private var translationAlertEvents = 0
    private var swipeAlertEvents = 0
    private var simulationAlertEvents = 0
    private var postedAlerts = 0
    private val rememberedAuth = RememberedHttpAuth(AndroidLoginVault(app))
    private val records = ArrayDeque<String>()
    private val memoryHistory = ArrayDeque<String>()
    private val started = SystemClock.elapsedRealtime()
    private var lastMemoryAt = -60000L
    private fun recordMemory(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastMemoryAt < 60000) return
        lastMemoryAt = now
        val runtime = Runtime.getRuntime()
        val heap = (runtime.totalMemory() - runtime.freeMemory()) / 1048576L
        val native = Debug.getNativeHeapAllocatedSize() / 1048576L
        memoryHistory.addLast("${(now - started) / 1000}s $heap/$native")
        while (memoryHistory.size > 8) memoryHistory.removeFirst()
    }
    private val handler = Handler(Looper.getMainLooper())
    private val keyboardScript by lazy { app.assets.open("keyboard-guard.js").bufferedReader().use { it.readText() } }
    fun refreshNotificationOptions() { replyNotifications.refreshOptions() }
    fun resetKeyboard() {
        webView?.let { web ->
            if (UrlRules.sameOrigin(web.url, target)) web.evaluateJavascript("window.__sillyFlightKeyboardV1?.reset()", null)
        }
    }

    fun enableKeepAlive() {
        keepAliveChoice.choose(true)
        restoreKeepAlive()
        changed()
    }
    fun disableKeepAlive() {
        keepAliveChoice.choose(false)
        app.stopService(Intent(app, KeepAliveService::class.java))
        changed()
    }
    fun restoreKeepAlive() {
        if (foreground) recordMemory()
        val ready = webView != null && !rendererGone && prefs.getBoolean("configured", false)
        if (!keepAliveChoice.beginStart(foreground, ready, active)) return
        try {
            app.startForegroundService(Intent(app, KeepAliveService::class.java))
            log("저장된 유지 설정으로 서비스 시작 요청")
        } catch (_: RuntimeException) {
            keepAliveChoice.startFinished()
            status = "유지 모드 시작 실패. 앱을 다시 열면 재시도합니다."
            log("유지 서비스 시작 요청 실패 · 켜짐 설정 보존")
        }
    }

    fun log(message: String) {
        records.addLast("${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.KOREA).format(java.util.Date())} $message")
        while (records.size > 60) records.removeFirst()
    }
    fun changed() { listener?.invoke() }

    @SuppressLint("SetJavaScriptEnabled")
    fun ensure(context: Context): WebView {
        webView?.let { wrappedContext?.baseContext = context; return it }
        val wrapper = MutableContextWrapper(context)
        wrappedContext = wrapper
        return SessionWebView(wrapper).also { view ->
            webView = view
            view.windowStateChanged = { actual, reported ->
                log("웹뷰 창 실제=$actual / 전달=$reported / 유지=${view.keepRunning}")
            }
            view.keepSessionRunning(active)
            view.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = true
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                setSupportMultipleWindows(false)
                mediaPlaybackRequiresUserGesture = true
                builtInZoomControls = false
            }
            CookieManager.getInstance().setAcceptCookie(true)
            view.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
            view.webChromeClient = object : WebChromeClient() {
                override fun onJsAlert(web: WebView, url: String, message: String, result: JsResult): Boolean {
                    return requestWebDialog(web, WebDialogFlow.Kind.ALERT, url, message) { accepted, _ ->
                        if (accepted) result.confirm() else result.cancel()
                    }
                }
                override fun onJsConfirm(web: WebView, url: String, message: String, result: JsResult): Boolean {
                    return requestWebDialog(web, WebDialogFlow.Kind.CONFIRM, url, message) { accepted, _ ->
                        if (accepted) result.confirm() else result.cancel()
                    }
                }
                override fun onJsPrompt(web: WebView, url: String, message: String, defaultValue: String?, result: JsPromptResult): Boolean {
                    return requestWebDialog(web, WebDialogFlow.Kind.PROMPT, url, message, defaultValue ?: "") { accepted, value ->
                        if (accepted) result.confirm(value) else result.cancel()
                    }
                }
                override fun onJsBeforeUnload(web: WebView, url: String, message: String, result: JsResult): Boolean {
                    return requestWebDialog(web, WebDialogFlow.Kind.BEFORE_UNLOAD, url, message) { accepted, _ ->
                        if (accepted) result.confirm() else result.cancel()
                    }
                }
                override fun onShowFileChooser(web: WebView?, cb: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                    if (!foreground) { cb.onReceiveValue(null); return true }
                    return filePicker?.invoke(cb, params) ?: false
                }
            }
            view.setDownloadListener { url, _, disposition, mime, _ ->
                val name = URLUtil.guessFileName(url, disposition, mime)
                downloads.request(url, name)
            }
            view.setOnLongClickListener {
                val hit = view.hitTestResult
                if (foreground && hit.type in setOf(WebView.HitTestResult.IMAGE_TYPE, WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)
                    && !hit.extra.isNullOrBlank() && downloads.imageMenu != null) {
                    downloads.showImageMenu(hit.extra!!); true
                } else false // Leave text selection, dragging and editing to WebView.
            }
            view.webViewClient = object : WebViewClient() {
                override fun onReceivedHttpAuthRequest(web: WebView, auth: HttpAuthHandler, host: String, realm: String) {
                    if (!UrlRules.isExpectedAuthHost(target, host) || !UrlRules.sameOrigin(web.url ?: target, target)) {
                        auth.cancel()
                        log("외부 리소스 인증 요청 차단")
                        return
                    }
                    val retry = httpAuth.phase == HttpAuthFlow.Phase.SUBMITTED
                    val scope = AuthScope(UrlRules.origin(target)!!, realm)
                    val saved = rememberedAuth.challenge(scope, auth.useHttpAuthUsernamePassword())
                    val challenge = httpAuth.request(host, realm, { user, password -> auth.proceed(user, password) }, { auth.cancel() })
                    if (saved != null) {
                        mainPageFailed = false
                        status = "저장된 정보로 로그인 중…"
                        httpAuth.submit(challenge.id, saved.username, saved.password)
                        changed()
                        return
                    }
                    mainPageFailed = true
                    status = if (retry) "서버가 로그인을 다시 요청했습니다. 아이디·비밀번호를 확인해 주세요." else "서버 로그인이 필요합니다. 아이디·비밀번호를 입력해 주세요."
                    log("서버 인증 입력 대기")
                    changed()
                }
                override fun shouldOverrideUrlLoading(web: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame) return false
                    val url = request.url.toString()
                    if (UrlRules.sameOrigin(url, target)) return false
                    if (request.url.scheme in listOf("http", "https")) {
                        try { app.startActivity(Intent(Intent.ACTION_VIEW, request.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        catch (_: ActivityNotFoundException) { status = "외부 링크를 열 브라우저를 찾지 못했습니다."; changed() }
                    }
                    return true
                }
                override fun onPageStarted(web: WebView, url: String?, favicon: Bitmap?) {
                    if (web !== webView) return
                    webDialogs.reset()
                    closeAlertBridge()
                    downloads.close()
                    (web as? SessionWebView)?.keyboardGuardReady = false
                    if (UrlRules.sameOrigin(url, target)) {
                        web.evaluateJavascript(keyboardScript, null)
                    }
                    mainPageFailed = httpAuth.blocksPageSuccess
                    pageLoads++
                    lastProbe = null
                    status = "실리에 연결 중…"
                    log("페이지 로드 #$pageLoads")
                    changed()
                }
                override fun onPageFinished(web: WebView, url: String?) {
                    if (web !== webView || !UrlRules.sameOrigin(url, target) || mainPageFailed || httpAuth.blocksPageSuccess) return
                    val load = pageLoads
                    web.evaluateJavascript(keyboardScript + "\nBoolean(window.__sillyFlightKeyboardV1)") { ready ->
                        if (web === webView && load == pageLoads && ready == "true")
                            (web as? SessionWebView)?.keyboardGuardReady = true
                    }
                    // Read only booleans; never return page text or credentials to diagnostics.
                    web.evaluateJavascript("""
                        (() => ({
                            unauthorized: document.querySelector('h1')?.textContent?.trim() === 'Unauthorized'
                                && !!document.body?.textContent?.includes('basicAuthUser'),
                            ready: typeof window.SillyTavern?.getContext === 'function'
                        }))()
                    """.trimIndent()) { result ->
                        if (web !== webView || load != pageLoads || mainPageFailed || httpAuth.blocksPageSuccess) return@evaluateJavascript
                        val info = try { JSONObject(result ?: "{}") } catch (_: Exception) { JSONObject() }
                        if (info.optBoolean("unauthorized")) {
                            rememberedAuth.reject()
                            mainPageFailed = true
                            status = "서버 인증이 필요합니다. 메뉴의 새로고침으로 다시 로그인해 주세요."
                            changed()
                            return@evaluateJavascript
                        }
                        if (!httpAuth.completePage()) return@evaluateJavascript
                        val loginSaved = rememberedAuth.accepted()
                        status = if (info.optBoolean("ready")) "실리 연결됨" else "서버 페이지 열림"
                        if (!loginSaved) status += " · 로그인 저장 실패, 다음 실행 때 다시 입력해 주세요."
                        rendererGone = false
                        val script = app.assets.open("probe.js").bufferedReader().use { it.readText() }
                        web.evaluateJavascript(script, null)
                        val toastLayer = app.assets.open("toast-layer.js").bufferedReader().use { it.readText() }
                        web.evaluateJavascript(toastLayer, null)
                        val selectPopup = app.assets.open("select-popup.js").bufferedReader().use { it.readText() }
                        val popupPalette = app.assets.open("popup-palette.js").bufferedReader().use { it.readText() }
                        web.evaluateJavascript(popupPalette + "\n" + selectPopup, null)
                        installAlertBridge(web, load)
                        downloads.install(web, load)
                        CookieManager.getInstance().flush()
                        changed()
                    }
                }
                override fun onReceivedError(web: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) {
                        mainPageFailed = true
                        rememberedAuth.cancel()
                        status = "연결 실패. 터먹스 실행과 주소를 확인해 주세요. 자동으로 새로고침하지 않습니다."
                        log("메인 페이지 오류 ${error.errorCode}")
                        changed()
                    }
                }
                override fun onReceivedHttpError(web: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (request.isForMainFrame) {
                        mainPageFailed = true
                        if (response.statusCode == 401) rememberedAuth.reject() else rememberedAuth.cancel()
                        status = if (response.statusCode == 401) "서버 인증이 필요합니다. 로그인하거나 메뉴에서 다시 새로고침해 주세요." else "서버 응답 ${response.statusCode} · 실리 설정을 확인해 주세요."
                        changed()
                    }
                }
                override fun onReceivedSslError(web: WebView, handler: SslErrorHandler, error: SslError) {
                    handler.cancel()
                    rememberedAuth.cancel()
                    mainPageFailed = true
                    status = "서버 인증서를 확인하지 못했습니다. 연결을 중단했습니다."
                    changed()
                }
                override fun onRenderProcessGone(web: WebView, detail: RenderProcessGoneDetail): Boolean {
                    if (web !== webView) return true
                    webDialogs.reset()
                    closeAlertBridge()
                    downloads.close()
                    httpAuth.reset()
                    rememberedAuth.reset()
                    (web.parent as? ViewGroup)?.removeView(web)
                    web.destroy()
                    webView = null
                    loadRequested = false
                    wrappedContext = null
                    rendererGone = true
                    status = "웹 화면이 종료되었습니다. 메뉴에서 직접 다시 연결해 주세요."
                    log("웹뷰 종료 · 자동 복구/재요청 없음")
                    app.stopService(Intent(app, KeepAliveService::class.java))
                    changed()
                    return true
                }
            }
        }
    }

    private fun requestWebDialog(web: WebView, kind: WebDialogFlow.Kind, url: String,
                                 message: String, defaultValue: String = "",
                                 reply: (Boolean, String) -> Unit): Boolean {
        if (web !== webView || rendererGone) { reply(false, ""); return true }
        webDialogs.request(kind, url, message, defaultValue, reply)
        // A background page waits for the foreground Activity instead of opening a window.
        changed()
        return true
    }

    private fun closeAlertBridge() {
        try { alertPort?.close() } catch (_: RuntimeException) { }
        alertPort = null; alertToken = null; alertLoad = -1; alertBridgeReady = false
    }

    private fun installAlertBridge(web: WebView, load: Int) {
        if (alertLoad == load && alertPort != null) return
        closeAlertBridge()
        val token = java.util.UUID.randomUUID().toString()
        alertToken = token; alertLoad = load
        val script = app.assets.open("reply-alerts.js").bufferedReader().use { it.readText() }
        web.evaluateJavascript("(function(nativeToken) {\n" + script + "\n})(" + JSONObject.quote(token) + ");") {
            if (web !== webView || load != pageLoads || alertToken != token || !UrlRules.sameOrigin(web.url, target)) return@evaluateJavascript
            try {
                val ports = web.createWebMessageChannel()
                alertPort = ports[0]
                ports[0].setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
                    override fun onMessage(port: WebMessagePort, message: WebMessage?) {
                        if (port !== alertPort || alertToken != token || web !== webView || !UrlRules.sameOrigin(web.url, target)) return
                        val raw = message?.data ?: return
                        if (raw.length > 102_000) return
                        val event = try { JSONObject(raw) } catch (_: Exception) { return }
                        if (event.optInt("v") != 1 || event.optString("token") != token) return
                        val kind = event.optString("kind")
                        if (kind == "ready") { alertBridgeReady = true; log("자동 알림 연결됨"); return }
                        if (kind !in setOf("reply", "translation", "swipe", "simulation")) return
                        when (kind) {
                            "reply" -> receivedAlertEvents++
                            "translation" -> translationAlertEvents++
                            "swipe" -> swipeAlertEvents++
                            "simulation" -> simulationAlertEvents++
                        }
                        if (!replyGate.accept(token, kind, event.optString("key"), active, foreground)) return
                        if (replyNotifications.show(kind, event.optString("name"), event.optString("avatar"))) {
                            postedAlerts++
                            log(when (kind) {
                                "swipe" -> "스와이프 답장 알림 게시"
                                "simulation" -> "시뮬레이션 답장 알림 게시"
                                "translation" -> "베르바·긴르바 번역 적용 알림 게시"
                                else -> "답장 도착 알림 게시"
                            })
                        } else if (kind in setOf("reply", "swipe") && NotificationMessages(prefs).translationOnly) log("답장 알림 생략 · 번역 완료 대기")
                        else log("자동 알림 차단됨 · 알림 권한/채널 설정 확인")
                    }
                })
                // Transfer only to the configured origin's main frame. No wildcard or Java interface.
                web.postWebMessage(WebMessage(token, arrayOf(ports[1])), Uri.parse(UrlRules.origin(target)))
            } catch (_: RuntimeException) {
                closeAlertBridge(); log("자동 알림 연결 실패")
            }
        }
    }

    fun dismissSelectPopup(done: (Boolean) -> Unit) {
        val web = webView
        if (web == null || !UrlRules.sameOrigin(web.url, target)) { done(false); return }
        var delivered = false
        val fallback = Runnable { if (!delivered) { delivered = true; done(false) } }
        handler.postDelayed(fallback, 250)
        web.evaluateJavascript("Boolean(window.__sillyFlightSelectPopupV1?.closeIfOpen?.())") { result ->
            if (!delivered) {
                delivered = true; handler.removeCallbacks(fallback); done(result == "true")
            }
        }
    }

    fun connect(context: Context, raw: String) {
        val url = UrlRules.normalize(raw)
        if (active || keepAliveChoice.starting) throw IllegalStateException("유지 모드를 끈 다음 주소를 변경해 주세요.")
        webDialogs.reset()
        closeAlertBridge()
        downloads.close()
        httpAuth.reset()
        rememberedAuth.reset()
        if (url != target && webView != null) {
            val old = webView!!
            (old.parent as? ViewGroup)?.removeView(old)
            old.destroy(); webView = null; wrappedContext = null
            loadRequested = false
        }
        target = url
        prefs.edit().putString("server", url).putBoolean("configured", true).apply()
        rendererGone = false
        val web = ensure(context)
        loadRequested = true
        web.loadUrl(url)
    }

    // Explicit user confirmation only. Do not restart the service, wipe cookies,
    // inject chat content, kill other WebViews, or replay a pending request.
    fun reopenWebView(context: Context, container: ViewGroup): Boolean {
        val old = webView ?: return false
        if (!foreground || old.parent !== container || webDialogs.pending != null ||
            httpAuth.pending != null || downloads.busy || !prefs.getBoolean("configured", false)) return false
        closeAlertBridge()
        downloads.close()
        httpAuth.reset()
        rememberedAuth.reset()
        webView = null
        wrappedContext = null
        loadRequested = false
        lastProbe = null
        (old as? SessionWebView)?.leaveForeground()
        old.webChromeClient = null
        old.webViewClient = WebViewClient()
        old.setDownloadListener(null)
        old.setOnLongClickListener(null)
        old.stopLoading()
        container.removeView(old)
        old.destroy()
        log("사용자 요청으로 웹뷰 교체 · 유지=$active")
        attach(context, container)
        return true
    }

    fun reload(context: Context) {
        webDialogs.reset()
        closeAlertBridge()
        downloads.close()
        httpAuth.reset()
        rememberedAuth.reset()
        if (webView == null) { rendererGone = false; val web = ensure(context); loadRequested = true; web.loadUrl(target) }
        else webView!!.reload()
    }

    fun attach(context: Context, container: ViewGroup) {
        val web = ensure(context)
        (web.parent as? ViewGroup)?.let { if (it !== container) it.removeView(web) }
        if (web.parent == null) container.addView(web, ViewGroup.LayoutParams(-1, -1))
        if (web is SessionWebView) {
            if (foreground) web.resumeForForeground() else web.resumeIfPaused()
        } else web.onResume()
        if (!loadRequested && !rendererGone && prefs.getBoolean("configured", false)) {
            loadRequested = true
            web.loadUrl(target)
        }
        restoreKeepAlive()
    }

    fun detach(context: Context) {
        if (wrappedContext?.baseContext === context) {
            (webView?.parent as? ViewGroup)?.removeView(webView)
            wrappedContext?.baseContext = app
        }
    }

    fun submitHttpAuth(id: Long, username: String, password: String, remember: Boolean): Boolean {
        val challenge = httpAuth.pending?.takeIf { it.id == id } ?: return false
        val scope = AuthScope(UrlRules.origin(target) ?: return false, challenge.realm)
        rememberedAuth.manual(scope, LoginCredentials(username, password), remember)
        mainPageFailed = false
        status = "서버 로그인 확인 중…"
        val submitted = httpAuth.submit(id, username, password)
        changed()
        return submitted
    }

    fun cancelHttpAuth(id: Long) {
        if (!httpAuth.cancel(id)) return
        rememberedAuth.cancel()
        mainPageFailed = true
        status = "서버 로그인을 취소했습니다. 메뉴의 새로고침으로 다시 로그인할 수 있습니다."
        log("서버 인증 취소")
        changed()
    }

    fun forgetSavedLogin() {
        rememberedAuth.forgetAll()
        // Do not reload or interrupt a running chat; the active WebView may retain its session.
    }

    // Read on user request only. No periodic native evaluation
    // in the background: diagnostics must not disguise a stalled JS event loop.
    fun sample(done: () -> Unit = {}) {
        val web = webView
        if (web == null || !UrlRules.sameOrigin(web.url, target)) { done(); return }
        val load = pageLoads
        lastProbe = null
        var delivered = false
        fun finish() { if (!delivered) { delivered = true; done() } }
        val timeout = Runnable { finish() }
        handler.postDelayed(timeout, 2000)
        web.evaluateJavascript("(() => { const p=window.__sillyFlightProbeV1; return p ? {...p, now:Date.now(), visibility:document.visibilityState, alerts:window.__sillyFlightAlertsV1?.diagnostics || null, uiPerf:window.__sillyFlightUiPerfV1?.snapshot?.() || null} : null; })()") { value ->
            if (!delivered) {
                try { if (web === webView && load == pageLoads && value != null && value != "null") lastProbe = JSONObject(value) } catch (_: Exception) { }
                handler.removeCallbacks(timeout)
                finish()
            }
        }
    }

    fun measureUi() {
        val web = webView ?: return
        if (!foreground || !UrlRules.sameOrigin(web.url, target)) return
        val script = app.assets.open("ui-performance.js").bufferedReader().use { it.readText() }
        web.evaluateJavascript(script + "\nwindow.__sillyFlightUiPerfV1.start()", null)
    }

    fun startProbeWindow() {
        lastProbe = null
        if (!UrlRules.sameOrigin(webView?.url, target)) return
        webView?.evaluateJavascript("""
            (() => { const p=window.__sillyFlightProbeV1; if (!p) return;
                p.startedAt=Date.now(); p.lastTick=Date.now(); p.maxGapMs=0;
                p.ticks=0; p.received=0; p.rendered=0; p.events=[];
            })()
        """.trimIndent(), null)
    }

    fun report(): String = buildString {
        appendLine("SillyTavern ${app.updater.currentVersion} · 백그라운드 진단")
        appendLine("Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
        appendLine("기기 ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("WebView ${WebView.getCurrentWebViewPackage()?.versionName ?: "알 수 없음"}")
        recordMemory(force = true)
        appendLine("앱 힙 추이(경과 초, Java/네이티브 MiB · 별도 웹 렌더러 제외): ${memoryHistory.joinToString(", ")}")
        val power = app.getSystemService(PowerManager::class.java)
        appendLine("배터리 최적화 예외: ${power.isIgnoringBatteryOptimizations(app.packageName)} / 절전: ${power.isPowerSaveMode} / 기기 유휴: ${power.isDeviceIdleMode}")
        appendLine("유지 설정: ${keepAliveChoice.enabled} / 시작 대기: ${keepAliveChoice.starting}")
        appendLine("유지 모드: $active / 앱 표시: $foreground / 페이지 로드: $pageLoads")
        (webView as? SessionWebView)?.let {
            appendLine("하드웨어 가속: ${it.isHardwareAccelerated} / 화면 주사율: ${it.display?.refreshRate ?: 0f} Hz")
            appendLine("전면 그리기 요청: ${it.foregroundDrawRequests} / 렌더 준비 콜백: ${it.visualReadyCallbacks}")
            appendLine("웹뷰 창 실제: ${it.actualWindowVisibility} / 엔진 전달: ${it.reportedWindowVisibility} / 활성 처리: ${it.keepRunning}")
        }
        appendLine("유지 모드에서는 페이지 표시 상태가 visible이어도 실제 앱은 뒤에 있을 수 있습니다.")
        appendLine("자동 알림 연결: $alertBridgeReady / 알림 권한: ${replyNotifications.permissionGranted()}")
        appendLine("자동 알림 감지: 답장=$receivedAlertEvents / 베르바·긴르바 번역=$translationAlertEvents / 스와이프=$swipeAlertEvents / 시뮬레이션=$simulationAlertEvents / 게시=$postedAlerts")
        appendLine("이 앱은 서버 플러그인을 설치하거나 API 요청을 재전송하지 않습니다.")
        appendLine("타이머 기록은 번역 성공 또는 저장 완료의 증거가 아닙니다.")
        val p = lastProbe
        if (p != null) {
            p.optJSONObject("uiPerf")?.let { perf ->
                appendLine("화면 성능 측정: ${if (perf.optBoolean("running")) "측정 중" else "완료"} / ${perf.optDouble("elapsedMs")} ms")
                appendLine("프레임 간격 p95: ${perf.opt("frameGapP95Ms")} ms / 최대: ${perf.opt("maxFrameGapMs")} ms")
                appendLine("긴 작업: ${perf.optInt("longTasks")}회 / ${perf.optDouble("longTaskMs")} ms")
                appendLine("긴 프레임: ${perf.optInt("longFrames")}회 / 차단 ${perf.optDouble("blockingMs")} ms")
                appendLine("지원 측정: ${perf.optJSONArray("supported")}")
                appendLine("느린 프레임에 기록된 코드: ${perf.optJSONArray("sources")}")
                appendLine("이 수치는 전체 CPU/GPU 시간이나 특정 코드가 유일한 원인이라는 뜻은 아닙니다.")
            }
            appendLine("페이지 ID: ${p.optString("pageId")}")
            appendLine("페이지 알림 관찰: ${p.optJSONObject("alerts") ?: "연결 전"}")
            appendLine("타이머 횟수: ${p.optLong("ticks")}")
            appendLine("최대 타이머 간격: ${p.optLong("maxGapMs")} ms")
            appendLine("마지막 타이머 이후: ${p.optLong("now") - p.optLong("lastTick")} ms")
            appendLine("페이지 표시 상태: ${p.optString("visibility")}")
            appendLine("실리 이벤트 연결: ${p.optBoolean("hookReady")}")
            appendLine("생성 상태: ${p.optString("generation")}")
            appendLine("답변 수신 이벤트: ${p.optInt("received")} / 표시 이벤트: ${p.optInt("rendered")}")
            appendLine("페이지 이벤트(내용 없음): ${p.optJSONArray("events")}")
        } else appendLine("페이지 진단을 아직 받지 못했습니다.")
        appendLine("앱 기록:")
        records.forEach { appendLine(it) }
    }
}

