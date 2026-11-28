package dev.silly.flight

import org.junit.Assert.*
import org.junit.Test

class HttpAuthFlowTest {
    @Test fun waitsForExplicitSubmitAndDoesNotRetainCredentials() {
        val flow = HttpAuthFlow()
        var submitted: Pair<String, String>? = null
        val request = flow.request("localhost", "SillyTavern", { u, p -> submitted = u to p }, {})
        assertNull(submitted)
        assertTrue(flow.blocksPageSuccess)
        assertTrue(flow.submit(request.id, "test-user", "test-password"))
        assertEquals("test-user" to "test-password", submitted)
        assertNull(flow.pending)
        assertEquals(HttpAuthFlow.Phase.SUBMITTED, flow.phase)
        assertFalse(flow.submit(request.id, "other", "other"))
    }
    @Test fun cancelledLoginCannotBecomeConnectedOnLatePageFinish() {
        val flow = HttpAuthFlow(); var cancelled = 0; var sent = 0
        val request = flow.request("localhost", "realm", { _, _ -> sent++ }, { cancelled++ })
        assertTrue(flow.cancel(request.id)); assertFalse(flow.cancel(request.id))
        assertEquals(1, cancelled)
        assertFalse(flow.completePage())
        assertFalse(flow.submit(request.id, "u", "p"))
        assertEquals(0, sent)
        assertTrue(flow.blocksPageSuccess)
    }
    @Test fun staleDialogCannotSubmitOrCancelNewChallenge() {
        val flow = HttpAuthFlow(); var cancelledOld = 0; var sentNew = 0
        val first = flow.request("localhost", "realm", { _, _ -> fail("stale request submitted") }, { cancelledOld++ })
        val second = flow.request("localhost", "realm", { _, _ -> sentNew++ }, {})
        assertEquals(1, cancelledOld)
        assertFalse(flow.submit(first.id, "u", "p"))
        assertFalse(flow.cancel(first.id))
        assertTrue(flow.submit(second.id, "u", "p"))
        assertEquals(1, sentNew)
    }
    @Test fun pageFinishDoesNotDismissAnUnansweredLogin() {
        val flow = HttpAuthFlow()
        val request = flow.request("localhost", "realm", { _, _ -> }, {})
        assertFalse(flow.completePage())
        assertEquals(request, flow.pending)
    }
    @Test fun explicitNavigationResetsAndCancelsPendingRequest() {
        val flow = HttpAuthFlow(); var cancelled = 0
        val request = flow.request("localhost", "realm", { _, _ -> fail("stale request submitted") }, { cancelled++ })
        flow.reset()
        assertEquals(1, cancelled)
        assertNull(flow.pending)
        assertFalse(flow.blocksPageSuccess)
        assertFalse(flow.submit(request.id, "u", "p"))
    }
    @Test fun rejectedCredentialsRequireAnotherExplicitSubmission() {
        val flow = HttpAuthFlow(); var sends = 0
        val first = flow.request("localhost", "realm", { _, _ -> sends++ }, {})
        flow.submit(first.id, "u", "bad")
        val next = flow.request("localhost", "realm", { _, _ -> sends++ }, {})
        assertEquals(1, sends)
        assertTrue(flow.blocksPageSuccess)
        assertTrue(flow.submit(next.id, "u", "correct"))
        assertEquals(2, sends)
        assertTrue(flow.completePage())
    }
}
