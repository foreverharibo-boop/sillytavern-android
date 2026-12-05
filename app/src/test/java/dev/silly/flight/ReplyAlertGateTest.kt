package dev.silly.flight

import org.junit.Assert.*
import org.junit.Test

class ReplyAlertGateTest {
    @Test fun backgroundReplyAndTranslationAreSeparateOnceOnlyEvents() {
        val gate = ReplyAlertGate()
        assertTrue(gate.accept("page", "reply", "1", true, false))
        assertTrue(gate.accept("page", "translation", "1", true, false))
        assertFalse(gate.accept("page", "reply", "1", true, false))
        assertFalse(gate.accept("page", "translation", "1", true, false))
    }
    @Test fun foregroundEventsAreNotReplayedAfterLeaving() {
        val gate = ReplyAlertGate()
        assertFalse(gate.accept("page", "reply", "1", true, true))
        assertFalse(gate.accept("page", "reply", "1", true, false))
        assertTrue(gate.accept("page", "translation", "1", true, false))
    }
    @Test fun stoppedServiceEventsAreNotReplayedOnRestart() {
        val gate = ReplyAlertGate()
        assertFalse(gate.accept("page", "reply", "1", false, false))
        assertFalse(gate.accept("page", "reply", "1", true, false))
    }
    @Test fun newDocumentMayUseSameSequenceWithoutColliding() {
        val gate = ReplyAlertGate()
        assertTrue(gate.accept("old", "reply", "1", true, false))
        assertTrue(gate.accept("new", "reply", "1", true, false))
    }
    @Test fun unknownKindsAndMalformedKeysCannotNotify() {
        val gate = ReplyAlertGate()
        assertFalse(gate.accept("page", "anything", "1", true, false))
        for (key in listOf("", "body text", "-1", "1.0", "1234567890123"))
            assertFalse(gate.accept("page", "reply", key, true, false))
    }
    @Test fun simulationAndSwipeAreIndependentBackgroundOnlyOnceOnlyNotifications() {
        val gate = ReplyAlertGate()
        for (kind in listOf("reply", "translation", "swipe", "simulation")) {
            assertTrue(gate.accept("page", kind, "1", true, false))
            assertFalse(gate.accept("page", kind, "1", true, false))
            assertFalse(gate.accept("page", kind, "2", true, true))
            assertFalse(gate.accept("page", kind, "2", true, false))
        }
    }
}
