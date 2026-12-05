package dev.silly.flight

/** Observe every event once, including those intentionally silent while foreground. */
class ReplyAlertGate {
    private val seen = linkedSetOf<String>()
    fun accept(token: String, kind: String, key: String, active: Boolean, foreground: Boolean): Boolean {
        if (kind !in setOf("reply", "translation", "swipe", "simulation") || !key.matches(Regex("[0-9]{1,12}"))) return false
        if (!seen.add("$token:$kind:$key")) return false
        while (seen.size > 512) seen.remove(seen.first())
        return active && !foreground
    }
}
