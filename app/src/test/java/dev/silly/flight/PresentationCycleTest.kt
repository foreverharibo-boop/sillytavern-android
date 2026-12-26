package dev.silly.flight

import org.junit.Assert.*
import org.junit.Test

class PresentationCycleTest {
    @Test fun warmReturnsDoNotResumeAnAlreadyRunningSession() {
        val cycle = PresentationCycle()
        repeat(250) {
            cycle.leave()
            cycle.window(false)
            cycle.window(true)
            assertFalse(cycle.takeResume())
            assertFalse(cycle.takeFrame(false))
            assertTrue(cycle.takeFrame(true))
            repeat(50) {
                cycle.window(true)
                assertFalse(cycle.takeFrame(true))
            }
        }
    }
    @Test fun pausedSessionOnlyResumesOnceAndWindowLossRearmsDrawing() {
        val cycle = PresentationCycle()
        cycle.window(true)
        assertTrue(cycle.takeFrame(true))
        cycle.pause()
        assertTrue(cycle.takeResume())
        assertFalse(cycle.takeResume())
        cycle.window(false)
        assertFalse(cycle.takeFrame(false))
        cycle.window(true)
        assertTrue(cycle.takeFrame(true))
        assertFalse(cycle.takeFrame(true))
    }
}
