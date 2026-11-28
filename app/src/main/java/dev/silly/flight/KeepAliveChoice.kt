package dev.silly.flight

/** The user's durable choice is independent of whether Android is currently running the service. */
class KeepAliveChoice(initial: Boolean, private val save: (Boolean) -> Unit) {
    var enabled = initial
        private set
    var starting = false
        private set
    fun choose(value: Boolean) {
        save(value)
        enabled = value
        if (!value) starting = false
    }
    fun beginStart(foreground: Boolean, hasSession: Boolean, active: Boolean): Boolean {
        if (!enabled || starting || active || !foreground || !hasSession) return false
        starting = true
        return true
    }
    fun startFinished() { starting = false }
}
