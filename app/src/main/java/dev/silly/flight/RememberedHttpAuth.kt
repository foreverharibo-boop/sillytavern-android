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

/** Reuse credentials for fresh resource challenges, but never retry a rejected login. */
class RememberedHttpAuth(private val vault: LoginVault) {
    private class Submission(val scope: AuthScope, val credentials: LoginCredentials, val remember: Boolean)
    private var submission: Submission? = null
    private val rejected = mutableSetOf<AuthScope>()
    private val authenticated = mutableMapOf<AuthScope, LoginCredentials>()

    fun challenge(scope: AuthScope, allowSaved: Boolean): LoginCredentials? {
        // WebView explicitly marks a retry after server rejection as unsuitable.
        // Another fresh challenge (e.g. a parallel resource) is not a rejection.
        if (!allowSaved) {
            if (submission?.scope == scope) reject()
            else if (authenticated.remove(scope) != null) vault.remove(scope)
            rejected.add(scope)
            return null
        }
        if (scope in rejected) return null
        submission?.takeIf { it.scope == scope }?.let { return it.credentials }
        authenticated[scope]?.let { submission = Submission(scope, it, false); return it }
        val credentials = vault.read(scope) ?: return null
        submission = Submission(scope, credentials, false) // already persisted
        return credentials
    }
    fun manual(scope: AuthScope, credentials: LoginCredentials, remember: Boolean) {
        rejected.remove(scope)
        authenticated.remove(scope)
        // Discard an old password immediately; save its replacement only after success.
        vault.remove(scope)
        submission = Submission(scope, credentials, remember)
    }
    fun accepted(): Boolean {
        val sent = submission ?: return true
        submission = null
        authenticated[sent.scope] = sent.credentials
        return !sent.remember || vault.write(sent.scope, sent.credentials)
    }
    fun reject() {
        submission?.let { rejected.add(it.scope); authenticated.remove(it.scope); vault.remove(it.scope) }
        submission = null
    }
    fun cancel() { submission = null }
    fun reset() { cancel(); rejected.clear(); authenticated.clear() }
    fun forgetAll() { reset(); vault.clear() }
}
