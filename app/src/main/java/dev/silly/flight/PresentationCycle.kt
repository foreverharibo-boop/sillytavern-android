package dev.silly.flight

/** One extra compositor request per actual foreground or window return.
 * Android already redraws ordinary resizes, dialog focus and IME animations. */
internal class PresentationCycle {
    var pending = true
        private set
    private var paused = false
    private var visible = false
    fun leave() { pending = true }
    fun window(shown: Boolean) {
        if (visible && !shown) leave()
        visible = shown
    }
    fun takeFrame(ready: Boolean): Boolean {
        if (!ready || !pending) return false
        pending = false
        return true
    }
    fun pause() { paused = true }
    fun takeResume(): Boolean {
        if (!paused) return false
        paused = false
        return true
    }
}
