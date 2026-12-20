package com.example.live

import org.junit.Assert.*
import org.junit.Test

class LiveStallGuardTest {
    @Test fun readsCannotHideFailedActions() {
        val guard = LiveStallGuard()
        repeat(3) {
            assertFalse(guard.record("tap_at",false,false,false))
            assertFalse(guard.record("read_screen",true,false,false))
        }
        assertTrue(guard.record("swipe_at",false,false,false))
    }

    @Test fun boundedEvenWithRepeatedReplansAndReconnects() {
        val guard = LiveStallGuard()
        repeat(23) {
            assertFalse(guard.record(if(it%2==0) "plan_task" else "read_screen",true,false,false))
        }
        assertTrue(guard.record("read_screen",true,false,false))
        guard.reset()
        assertFalse(guard.timeout())
        assertTrue(guard.timeout())
    }

    @Test fun verifiedProgressAllowsLongTasks() {
        val guard = LiveStallGuard()
        repeat(100) {
            assertFalse(guard.record("open_app",true,false,true))
            assertFalse(guard.record("advance_step",true,true,false))
        }
    }

    @Test fun completedCountIsFirstAndFailureDoesNotAdvanceIt() {
        val plan=LiveTaskPlan()
        plan.start("Ana ekrana dön",0L)
        assertEquals("",plan.progressLabel())
        plan.replace("Ana ekrana dön")
        plan.result(false)
        assertEquals("0 / 1 tamamlandı",plan.progressLabel())
        assertTrue(plan.completeGoal("Ana ekran görüldü"))
        assertEquals("1 / 1 tamamlandı",plan.progressLabel())
        plan.extend("Ayarları aç")
        assertEquals("1 / 2 tamamlandı",plan.progressLabel())
    }

    @Test fun unsuccessfulTurnYieldsControl() {
        assertEquals(LiveTurnPolicy.Next.WAIT_FOR_USER,
            LiveTurnPolicy.afterTurn(0,1,false,false,"İşlemi tamamlayamadım."))
        assertEquals(LiveTurnPolicy.Next.CONTINUE,
            LiveTurnPolicy.afterTurn(0,1,false,false,"Yapamadım ama şimdi devam edeceğim."))
    }
}
