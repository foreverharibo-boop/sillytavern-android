package dev.silly.flight

import android.content.Context
import android.view.View
import android.webkit.WebView
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.KeyEvent
import android.os.SystemClock
import android.view.ViewConfiguration
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager

/** Preserve one existing page. No reloads, API retries, hidden windows, or JS polling. */
open class SessionWebView(context: Context) : WebView(context) {
    var keyboardGuardReady = false
    private var touchRevision = 0
    private val touchSlop by lazy { ViewConfiguration.get(context).scaledTouchSlop }
    private var downX = 0f
    private var downY = 0f
    private var dragged = false
    private var touching = false
    private var lastTouchAt = -1000L
    var imeVisible = true // Older Android versions retain the existing dismissal behavior.
    val deferThemeRead: Boolean get() = touching || SystemClock.uptimeMillis() - lastTouchAt < 300

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        lastTouchAt = SystemClock.uptimeMillis()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { touchRevision++; downX = event.x; downY = event.y; dragged = false; touching = true }
            MotionEvent.ACTION_POINTER_DOWN -> dragged = true
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                if (kotlin.math.abs(event.x - downX) > touchSlop || kotlin.math.abs(event.y - downY) > touchSlop) dragged = true
            }
            MotionEvent.ACTION_CANCEL -> { dragged = true; touchRevision++ }
        }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) touching = false
        val handled = super.dispatchTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP && keyboardGuardReady && imeVisible && !dragged &&
            event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()) {
            val revision = touchRevision
            // Let the page handle the tap first, including labels and popup controls.
            post {
                if (keyboardGuardReady && revision == touchRevision) {
                    evaluateJavascript("Boolean(window.__sillyFlightKeyboardV1?.shouldDismissKeyboard?.())") { result ->
                        if (result == "true" && keyboardGuardReady && revision == touchRevision && isAttachedToWindow) {
                            context.getSystemService(InputMethodManager::class.java)
                                .hideSoftInputFromWindow(windowToken, 0)
                        }
                    }
                }
            }
        }
        return handled
    }
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        if (!keyboardGuardReady) return null
        return super.onCreateInputConnection(outAttrs)
    }
    override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
            evaluateJavascript("window.__sillyFlightKeyboardV1?.reset()", null)
        }
        return super.onKeyPreIme(keyCode, event)
    }
    var windowStateChanged: ((Int, Int) -> Unit)? = null
    var keepRunning = false
        private set
    var actualWindowVisibility = View.VISIBLE
        private set
    var reportedWindowVisibility = View.VISIBLE
        private set

    private val cycle = PresentationCycle()
    private var foreground = false
    private var frameQueued = false
    private var visualPending = false
    private var disposed = false
    var foregroundDrawRequests = 0
        private set
    var visualReadyCallbacks = 0
        private set
    private val foregroundFrame = Runnable {
        frameQueued = false
        if (cycle.takeFrame(canPresent() && width > 0 && height > 0)) {
            foregroundDrawRequests++
            // A fresh frame needs invalidation, not another native measure/layout.
            // In particular, do not trigger an extra layout while the IME resizes us.
            postInvalidateOnAnimation()
            if (!visualPending) {
                visualPending = true
                try {
                    postVisualStateCallback(foregroundDrawRequests.toLong(), object : VisualStateCallback() {
                        override fun onComplete(requestId: Long) {
                            visualPending = false
                            if (disposed) return
                            visualReadyCallbacks++
                            // Drawing readiness is not a translation or page-load completion signal.
                            if (canPresent()) postInvalidateOnAnimation()
                        }
                    })
                } catch (_: RuntimeException) { visualPending = false }
            }
        }
    }

    fun pauseSession() {
        if (disposed || keepRunning) return
        cycle.pause()
        onPause()
    }
    fun resumeIfPaused() {
        if (!disposed && cycle.takeResume()) onResume()
    }
    fun resumeForForeground() {
        if (disposed) return
        foreground = true
        cycle.window(actualWindowVisibility == View.VISIBLE)
        resumeIfPaused()
        requestForegroundFrame()
    }
    fun leaveForeground() {
        touching = false
        touchRevision++
        cycle.leave()
        foreground = false
        cancelForegroundFrame()
    }
    private fun canPresent() = !disposed && foreground && isAttachedToWindow &&
        actualWindowVisibility == View.VISIBLE && isShown
    private fun requestForegroundFrame() {
        if (!canPresent() || frameQueued || !cycle.pending) return
        frameQueued = true
        postOnAnimation(foregroundFrame)
    }
    private fun cancelForegroundFrame() {
        // A WebView constructor can dispatch visibility callbacks before this field is initialized.
        foregroundFrame?.let { removeCallbacks(it) }
        frameQueued = false
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestForegroundFrame()
    }
    override fun onDetachedFromWindow() {
        cycle.leave()
        cancelForegroundFrame()
        super.onDetachedFromWindow()
    }
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) requestForegroundFrame()
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) requestForegroundFrame()
    }
    override fun destroy() {
        disposed = true
        keyboardGuardReady = false
        touchRevision++
        foreground = false
        cancelForegroundFrame()
        super.destroy()
    }

    fun keepSessionRunning(enabled: Boolean) {
        keepRunning = enabled
        applyWindowVisibility()
        if (enabled) resumeIfPaused()
    }
    override fun onWindowVisibilityChanged(visibility: Int) {
        if (foreground) cycle.window(visibility == View.VISIBLE)
        actualWindowVisibility = visibility
        applyWindowVisibility()
        if (visibility == View.VISIBLE) requestForegroundFrame()
        else cancelForegroundFrame()
    }
    private fun applyWindowVisibility() {
        // Best effort: the service keeps the CPU awake, this separately prevents
        // a hidden Activity window from marking this attached WebView invisible.
        // Process shutdown/detach/engine restrictions are still possible.
        reportedWindowVisibility = if (keepRunning) View.VISIBLE else actualWindowVisibility
        super.onWindowVisibilityChanged(reportedWindowVisibility)
        windowStateChanged?.invoke(actualWindowVisibility, reportedWindowVisibility)
    }
}
