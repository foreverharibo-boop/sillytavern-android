package dev.silly.flight
import org.junit.Assert.*
import org.junit.Test

class UrlRulesTest {
    @Test fun authPromptsAreRestrictedToConfiguredHost() {
        assertTrue(UrlRules.isExpectedAuthHost("http://localhost:8000/", "LOCALHOST"))
        assertTrue(UrlRules.isExpectedAuthHost("http://[::1]:8000/", "::1"))
        assertFalse(UrlRules.isExpectedAuthHost("http://localhost:8000/", "localhost.evil.test"))
        assertFalse(UrlRules.isExpectedAuthHost("http://127.0.0.1:8000/", "example.org"))
        assertFalse(UrlRules.isExpectedAuthHost("invalid", "example.org"))
    }
    @Test fun localAddresses() {
        assertEquals("http://127.0.0.1:8000/", UrlRules.normalize(" 127.0.0.1:8000 "))
        assertEquals("https://example.org/st/", UrlRules.normalize("https://EXAMPLE.org/st/"))
        assertEquals("http://[::1]:8000/", UrlRules.normalize("http://[::1]:8000"))
    }
    @Test fun rejectsCredentialsAndExecutableSchemes() {
        listOf("javascript:alert(1)", "file:///etc/passwd", "https://user:secret@example.org", "http://x:0", "http://x:70000", "http://", "http://x/?key=secret", "http://x/#fragment", "").forEach {
            try { UrlRules.normalize(it); fail("accepted unsafe/invalid address") } catch (_: IllegalArgumentException) { }
        }
    }
    @Test fun originsRespectSchemeAndPort() {
        assertTrue(UrlRules.sameOrigin("http://localhost:8000/chat", "http://LOCALHOST:8000/"))
        assertTrue(UrlRules.sameOrigin("https://example.org/", "https://example.org:443/a"))
        assertFalse(UrlRules.sameOrigin("http://localhost:8000", "http://localhost:8001"))
        assertFalse(UrlRules.sameOrigin("http://example.org", "https://example.org"))
        assertFalse(UrlRules.sameOrigin("http://localhost.evil.test", "http://localhost"))
        assertFalse(UrlRules.sameOrigin(null, null))
        assertFalse(UrlRules.sameOrigin("https://user@example.org", "https://example.org"))
    }
}
