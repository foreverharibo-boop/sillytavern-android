package dev.silly.flight

import android.content.Context
import android.view.View
import android.webkit.WebView

/** Preserve one existing page. No reloads, API retries, hidden windows, or JS polling. */
class SessionWebView(context: Context) : WebView(context) {
    var windowStateChanged: ((Int, Int) -> Unit)? = null
    var keepRunning = false
        private set
    var actualWindowVisibility = View.VISIBLE
        private set
    var reportedWindowVisibility = View.VISIBLE
        private set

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
        if (canPresent() && width > 0 && height > 0) {
            foregroundDrawRequests++
            requestLayout()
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

    fun resumeForForeground() {
        if (disposed) return
        foreground = true
        onResume()
        requestForegroundFrame()
    }
    fun leaveForeground() {
        foreground = false
        cancelForegroundFrame()
    }
    private fun canPresent() = !disposed && foreground && isAttachedToWindow &&
        actualWindowVisibility == View.VISIBLE && isShown
    private fun requestForegroundFrame() {
        if (!canPresent()) return
        // Rebuild the view display list immediately, then synchronize one compositor frame.
        postInvalidateOnAnimation()
        if (!frameQueued) { frameQueued = true; postOnAnimation(foregroundFrame) }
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
        foreground = false
        cancelForegroundFrame()
        super.destroy()
    }

    fun keepSessionRunning(enabled: Boolean) {
        keepRunning = enabled
        applyWindowVisibility()
        if (enabled) onResume()
    }
    override fun onWindowVisibilityChanged(visibility: Int) {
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
