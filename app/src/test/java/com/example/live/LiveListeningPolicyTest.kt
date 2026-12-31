package com.example.live

import org.junit.Assert.*
import org.junit.Test

class LiveListeningPolicyTest {
    @Test fun acceptsFollowupAfterCompletionButNotDuringTask() {
        assertTrue(LiveListeningPolicy.acceptBare(false, false, false, 90001, 15000))
        assertFalse(LiveListeningPolicy.acceptBare(false, false, false, 90001, 90001))
        assertFalse(LiveListeningPolicy.acceptBare(false, false, true, 90001, 15000))
        assertTrue(LiveListeningPolicy.acceptBare(true, false, true, 0, 15000))
        assertTrue(LiveListeningPolicy.acceptBare(false, true, true, 0, 15000))
    }
    @Test fun unansweredConversationRetriedOnlyOnce() {
        val w = LiveResponseWatch()
        w.begin("Nasılsın?", 1000)
        assertFalse(w.timedOut(12999))
        assertTrue(w.timedOut(13000))
        assertEquals("Nasılsın?", w.retry(13000))
        w.reconnected(20000)
        assertFalse(w.timedOut(31999))
        assertTrue(w.timedOut(32000))
        assertNull(w.retry(32000))
        w.clear()
        assertFalse(w.waiting)
    }
    @Test fun responsePreventsReplayAndIdleFramesAreThrottled() {
        val w = LiveResponseWatch()
        w.begin("Merhaba", 1)
        w.clear()
        assertNull(w.retry(20000))
        assertEquals(1000L, LiveListeningPolicy.frameInterval(true))
        assertEquals(3000L, LiveListeningPolicy.frameInterval(false))
    }
}
