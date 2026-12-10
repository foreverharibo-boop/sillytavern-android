package dev.silly.flight

import org.junit.Assert.*
import org.junit.Test

class RememberedHttpAuthTest {
    private class MemoryVault : LoginVault {
        val values = mutableMapOf<AuthScope, LoginCredentials>()
        var writesFail = false
        override fun read(scope: AuthScope) = values[scope]
        override fun write(scope: AuthScope, credentials: LoginCredentials): Boolean {
            if (writesFail) return false
            values[scope] = credentials; return true
        }
        override fun remove(scope: AuthScope) { values.remove(scope) }
        override fun clear() { values.clear() }
    }
    private val scope = AuthScope(UrlRules.origin("http://localhost:8000/")!!, "SillyTavern")
    private fun credentials() = LoginCredentials("user", "password")
    @Test fun simultaneousFirstChallengesReuseSavedLoginWithoutDeletingIt() {
        val vault = MemoryVault(); vault.write(scope, credentials())
        val flow = RememberedHttpAuth(vault)
        val first = flow.challenge(scope, true)
        assertNotNull(first)
        assertSame(first, flow.challenge(scope, true))
        assertNotNull(vault.read(scope))
        flow.accepted()
        assertEquals("password", RememberedHttpAuth(vault).challenge(scope, true)?.password)
    }
    @Test fun simultaneousChallengesKeepManualRememberChoiceUntilSuccess() {
        val vault = MemoryVault(); val flow = RememberedHttpAuth(vault)
        flow.manual(scope, credentials(), true)
        assertNotNull(flow.challenge(scope, true))
        assertTrue(flow.accepted())
        assertEquals("password", RememberedHttpAuth(vault).challenge(scope, true)?.password)
    }
    @Test fun savesOnlyAfterSuccessAndRestoresInNewSession() {
        val vault = MemoryVault(); val first = RememberedHttpAuth(vault)
        first.manual(scope, credentials(), true)
        assertNull(vault.read(scope)); assertTrue(first.accepted())
        val restored = RememberedHttpAuth(vault).challenge(scope, true)
        assertEquals("user", restored?.username); assertEquals("password", restored?.password)
    }
    @Test fun rejectedSavedPasswordIsRemovedAndNeverLoops() {
        val vault = MemoryVault(); vault.write(scope, credentials())
        val flow = RememberedHttpAuth(vault)
        assertNotNull(flow.challenge(scope, true))
        assertNull(flow.challenge(scope, false)); assertNull(vault.read(scope))
        assertNull(flow.challenge(scope, true))
        flow.manual(scope, LoginCredentials("u", "new"), true); flow.accepted()
        assertEquals("new", RememberedHttpAuth(vault).challenge(scope, true)?.password)
    }
    @Test fun rejectedManualEntryIsNeverSaved() {
        val vault = MemoryVault(); val flow = RememberedHttpAuth(vault)
        flow.manual(scope, credentials(), true); flow.reject(); flow.accepted()
        assertTrue(vault.values.isEmpty())
    }
    @Test fun disablingRememberDeletesOldEntryAndDoesNotResave() {
        val vault = MemoryVault(); vault.write(scope, credentials())
        val flow = RememberedHttpAuth(vault)
        flow.manual(scope, credentials(), false); flow.accepted()
        assertNull(RememberedHttpAuth(vault).challenge(scope, true))
    }
    @Test fun hostSchemePortAndRealmAreIsolated() {
        val vault = MemoryVault(); vault.write(scope, credentials())
        for (other in listOf(
            AuthScope("http://localhost:8001", scope.realm),
            AuthScope("https://localhost:8000", scope.realm),
            AuthScope("http://other:8000", scope.realm),
            AuthScope(scope.origin, "other"))) {
            assertNull(RememberedHttpAuth(vault).challenge(other, true))
        }
        assertNotNull(RememberedHttpAuth(vault).challenge(scope, true))
    }
    @Test fun honoursHandlerRefusalToReuseCredentials() {
        val vault = MemoryVault(); vault.write(scope, credentials())
        assertNull(RememberedHttpAuth(vault).challenge(scope, false))
    }
    @Test fun cancelAndNavigationDropUnsavedCredentials() {
        val vault = MemoryVault(); val flow = RememberedHttpAuth(vault)
        flow.manual(scope, credentials(), true); flow.cancel(); flow.accepted()
        assertTrue(vault.values.isEmpty())
        flow.manual(scope, credentials(), true); flow.reset(); flow.accepted()
        assertTrue(vault.values.isEmpty())
    }
    @Test fun forgetClearsStoredAndPendingCredentials() {
        val vault = MemoryVault(); vault.write(scope, credentials())
        val flow = RememberedHttpAuth(vault)
        flow.manual(scope, credentials(), true); flow.forgetAll(); flow.accepted()
        assertTrue(vault.values.isEmpty()); assertNull(flow.challenge(scope, true))
    }
    @Test fun reportsSaveFailureWithoutRetryingLogin() {
        val vault = MemoryVault(); vault.writesFail = true
        val flow = RememberedHttpAuth(vault); flow.manual(scope, credentials(), true)
        assertFalse(flow.accepted()); assertTrue(flow.accepted())
        assertNotNull(flow.challenge(scope, true))
        assertNull(RememberedHttpAuth(vault).challenge(scope, true))
    }
    @Test fun successfulLoginWorksForLaterResourcesUntilServerRejectsIt() {
        val vault = MemoryVault(); vault.write(scope, credentials())
        val flow = RememberedHttpAuth(vault)
        assertNotNull(flow.challenge(scope, true)); flow.accepted()
        assertNotNull(flow.challenge(scope, true)); flow.reset()
        assertNotNull(flow.challenge(scope, true))
        flow.accepted()
        assertNull(flow.challenge(scope, false))
        assertNull(flow.challenge(scope, true))
        assertNull(vault.read(scope))
    }
}
