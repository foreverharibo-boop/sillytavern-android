package dev.silly.flight

/** Keeps the WebView reply pending until the user decides; never persists page text. */
class WebDialogFlow {
    enum class Kind { ALERT, CONFIRM, PROMPT, BEFORE_UNLOAD }
    class Request internal constructor(
        val id: Long, val kind: Kind, val origin: String?, val message: String,
        val defaultValue: String, internal val reply: (Boolean, String) -> Unit,
    )
    var pending: Request? = null
        private set
    private var nextId = 0L

    fun request(kind: Kind, url: String?, message: String, defaultValue: String = "",
                reply: (Boolean, String) -> Unit) {
        // A second frame must not replace a confirmation the user is already reading.
        if (pending != null) { reply(false, ""); return }
        pending = Request(++nextId, kind, UrlRules.origin(url), message, defaultValue, reply)
    }

    fun finish(id: Long, accepted: Boolean, value: String = ""): Boolean {
        val request = pending?.takeIf { it.id == id } ?: return false
        pending = null // Clear before replying: JavaScript can immediately request another dialog.
        request.reply(accepted, value)
        return true
    }

    fun reset() { pending?.let { finish(it.id, false) } }
}
