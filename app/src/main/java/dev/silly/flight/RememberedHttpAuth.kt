package dev.silly.flight

/** No secret-bearing toString/data-class implementation. */
class LoginCredentials(val username: String, val password: String)
data class AuthScope(val origin: String, val realm: String) {
    val binding: String get() = "${origin.length}:$origin${realm.length}:$realm"
}
interface LoginVault {
    fun read(scope: AuthScope): LoginCredentials?
    fun write(scope: AuthScope, credentials: LoginCredentials): Boolean
    fun remove(scope: AuthScope)
    fun clear()
}

/** At most one automatic attempt per protection space per explicit navigation. */
class RememberedHttpAuth(private val vault: LoginVault) {
    private class Submission(val scope: AuthScope, val credentials: LoginCredentials, val remember: Boolean)
    private var submission: Submission? = null
    private val attempted = mutableSetOf<AuthScope>()

    fun challenge(scope: AuthScope, allowSaved: Boolean): LoginCredentials? {
        if (submission?.scope == scope) {
            reject()
            return null
        }
        if (!allowSaved || !attempted.add(scope)) return null
        val credentials = vault.read(scope) ?: return null
        submission = Submission(scope, credentials, false) // already persisted
        return credentials
    }
    fun manual(scope: AuthScope, credentials: LoginCredentials, remember: Boolean) {
        attempted.add(scope)
        // Discard an old password immediately; save its replacement only after success.
        vault.remove(scope)
        submission = Submission(scope, credentials, remember)
    }
    fun accepted(): Boolean {
        val sent = submission ?: return true
        submission = null
        return !sent.remember || vault.write(sent.scope, sent.credentials)
    }
    fun reject() {
        submission?.let { vault.remove(it.scope) }
        submission = null
    }
    fun cancel() { submission = null }
    fun reset() { cancel(); attempted.clear() }
    fun forgetAll() { reset(); vault.clear() }
}
