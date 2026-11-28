package dev.silly.flight

/** One user-mediated HTTP authentication challenge; never stores credentials. */
class HttpAuthFlow {
    enum class Phase { IDLE, WAITING, SUBMITTED, CANCELLED }
    class Challenge internal constructor(
        val id: Long, val host: String, val realm: String,
        internal val proceed: (String, String) -> Unit,
        internal val cancelRequest: () -> Unit,
    )
    var phase = Phase.IDLE
        private set
    var pending: Challenge? = null
        private set
    private var nextId = 0L
    val blocksPageSuccess: Boolean get() = phase == Phase.WAITING || phase == Phase.CANCELLED

    fun request(host: String, realm: String, proceed: (String, String) -> Unit, cancel: () -> Unit): Challenge {
        val previous = pending
        val challenge = Challenge(++nextId, host, realm, proceed, cancel)
        pending = challenge
        phase = Phase.WAITING
        previous?.cancelRequest?.invoke()
        return challenge
    }
    fun submit(id: Long, username: String, password: String): Boolean {
        val request = pending?.takeIf { it.id == id } ?: return false
        pending = null
        phase = Phase.SUBMITTED
        request.proceed(username, password)
        return true
    }
    fun cancel(id: Long): Boolean {
        val request = pending?.takeIf { it.id == id } ?: return false
        pending = null
        phase = Phase.CANCELLED
        request.cancelRequest()
        return true
    }
    fun completePage(): Boolean {
        if (blocksPageSuccess) return false
        phase = Phase.IDLE
        return true
    }
    fun reset() {
        val previous = pending
        pending = null
        phase = Phase.IDLE
        previous?.cancelRequest?.invoke()
    }
}
