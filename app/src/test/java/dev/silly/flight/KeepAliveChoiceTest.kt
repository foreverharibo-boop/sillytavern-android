package dev.silly.flight

import org.junit.Assert.*
import org.junit.Test

class KeepAliveChoiceTest {
    @Test fun choiceSurvivesSessionRecreationAndExplicitOffPersists() {
        var saved = false
        val first = KeepAliveChoice(saved) { saved = it }
        first.choose(true)
        val next = KeepAliveChoice(saved) { saved = it }
        assertTrue(next.enabled)
        next.choose(false)
        assertFalse(KeepAliveChoice(saved) { saved = it }.enabled)
    }
    @Test fun reloadAndResumeDoNotRestartAnActiveService() {
        val choice = KeepAliveChoice(true) { fail("runtime must not rewrite preference") }
        assertFalse(choice.beginStart(true,true,true))
        assertTrue(choice.enabled)
    }
    @Test fun resumeAndAttachCoalescePendingStart() {
        val choice = KeepAliveChoice(true) { }
        assertTrue(choice.beginStart(true,true,false))
        assertFalse(choice.beginStart(true,true,false))
        choice.startFinished()
        assertFalse(choice.beginStart(true,true,true))
    }
    @Test fun stoppedOrFailedServiceRetainsChoiceForNextForegroundRetry() {
        val choice = KeepAliveChoice(true) { fail("runtime must not clear preference") }
        assertTrue(choice.beginStart(true,true,false));choice.startFinished()
        assertTrue(choice.enabled)
        assertTrue(choice.beginStart(true,true,false))
    }
    @Test fun neverStartsWithoutChoiceVisibleActivityAndUsableSession() {
        val choice = KeepAliveChoice(false) { }
        assertFalse(choice.beginStart(true,true,false));choice.choose(true)
        assertFalse(choice.beginStart(false,true,false))
        assertFalse(choice.beginStart(true,false,false));assertFalse(choice.starting)
    }
    @Test fun explicitOffCancelsPendingChoiceAndPreventsLaterRestore() {
        var saved=true
        val choice=KeepAliveChoice(true) { saved=it }
        assertTrue(choice.beginStart(true,true,false));choice.choose(false);choice.startFinished()
        assertFalse(choice.starting);assertFalse(saved)
        assertFalse(choice.beginStart(true,true,false))
    }
}
