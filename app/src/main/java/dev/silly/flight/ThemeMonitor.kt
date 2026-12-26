package dev.silly.flight

import android.os.Handler
import android.os.Looper

/** One outstanding read at most, only while the Activity is resumed. No page observers or DOM writes. */
class ThemeMonitor(
    private val read: ((DialogPalette?) -> Unit) -> Unit,
    private val apply: (DialogPalette) -> Unit,
    private val handler: Handler = Handler(Looper.getMainLooper()),
) {
    private var stable = false
    private var running = false
    private var generation = 0
    private var inFlight = false
    private val tick = Runnable { refresh() }
    fun start() { if (!running) { running = true; generation++; refresh() } }
    fun stop() { running = false; stable = false; generation++; inFlight = false; handler.removeCallbacks(tick) }
    fun refresh() {
        if (!running || inFlight) return
        handler.removeCallbacks(tick)
        val token = generation
        inFlight = true
        var completed = false
        val done: (DialogPalette?) -> Unit = { palette ->
            if (!completed && running && token == generation) {
                completed = true; inFlight = false
                palette?.let(apply)
                // Slow down after the initial page/theme warm-up, including
                // pages without theme variables. Explicit refresh remains immediate.
                handler.postDelayed(tick, if (stable) 5000L else 1000L)
                stable = true
            }
        }
        try { read(done) } catch (_: RuntimeException) { done(null) }
    }
}
