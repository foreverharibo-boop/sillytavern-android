package dev.silly.flight

import org.junit.Assert.*
import org.junit.Test

class WebDialogFlowTest {
    @Test fun confirmationWaitsAndRepliesOnlyOnce() {
        val flow = WebDialogFlow()
        val replies = mutableListOf<Boolean>()
        flow.request(WebDialogFlow.Kind.CONFIRM, "http://127.0.0.1:8001/chat", "삭제할까요?") { ok, _ -> replies.add(ok) }
        assertTrue(replies.isEmpty())
        val id = flow.pending!!.id
        assertEquals("http://127.0.0.1:8001", flow.pending!!.origin)
        assertTrue(flow.finish(id, true))
        assertFalse(flow.finish(id, false))
        assertEquals(listOf(true), replies)
        assertNull(flow.pending)
    }

    @Test fun dismissAndLifecycleResetNeverApprove() {
        for (kind in WebDialogFlow.Kind.entries) {
            val flow = WebDialogFlow()
            val replies = mutableListOf<Boolean>()
            flow.request(kind, "https://example.com", "message") { ok, _ -> replies.add(ok) }
            flow.reset(); flow.reset()
            assertEquals(listOf(false), replies)
            assertNull(flow.pending)
        }
    }

    @Test fun promptRetainsDefaultAndReturnsExactTextIncludingEmpty() {
        for (value in listOf("", "  한글 🪐 입력  ")) {
            val flow = WebDialogFlow()
            var reply: Pair<Boolean, String>? = null
            flow.request(WebDialogFlow.Kind.PROMPT, "https://example.com", "이름", "원래 값") { ok, text -> reply = ok to text }
            assertEquals("원래 값", flow.pending!!.defaultValue)
            assertNull(reply)
            flow.finish(flow.pending!!.id, true, value)
            assertEquals(true to value, reply)
        }
    }

    @Test fun concurrentRequestCannotReplaceVisibleQuestion() {
        val flow = WebDialogFlow()
        val replies = mutableListOf<String>()
        flow.request(WebDialogFlow.Kind.CONFIRM, "https://first.example", "first") { ok, _ -> replies.add("first:$ok") }
        val original = flow.pending
        flow.request(WebDialogFlow.Kind.PROMPT, "https://second.example", "second") { ok, _ -> replies.add("second:$ok") }
        assertSame(original, flow.pending)
        assertEquals(listOf("second:false"), replies)
        flow.finish(original!!.id, true)
        assertEquals(listOf("second:false", "first:true"), replies)
    }

    @Test fun nextDialogCanBeRequestedFromReplyAndOldDismissCannotCancelIt() {
        val flow = WebDialogFlow()
        val replies = mutableListOf<Boolean>()
        flow.request(WebDialogFlow.Kind.ALERT, "https://example.com", "first") { _, _ ->
            flow.request(WebDialogFlow.Kind.CONFIRM, "https://example.com", "second") { ok, _ -> replies.add(ok) }
        }
        val old = flow.pending!!.id
        flow.finish(old, true)
        assertEquals("second", flow.pending!!.message)
        assertFalse(flow.finish(old, false))
        assertTrue(replies.isEmpty())
        flow.finish(flow.pending!!.id, false)
        assertEquals(listOf(false), replies)
    }

    @Test fun originExcludesPagePathsQueriesAndCredentials() {
        val flow = WebDialogFlow()
        flow.request(WebDialogFlow.Kind.ALERT, "https://example.com/private?token=secret", "text") { _, _ -> }
        assertEquals("https://example.com:443", flow.pending!!.origin)
        flow.reset()
        flow.request(WebDialogFlow.Kind.ALERT, "https://user:secret@example.com", "text") { _, _ -> }
        assertNull(flow.pending!!.origin)
    }
}
