package com.example.live

import org.junit.Assert.*
import org.junit.Test

class BirdSignalTest {
    @Test fun waitsForInitialSightingAndIgnoresGlitches() {
        val sensor=BirdSignal()
        repeat(8) { assertNull(sensor.update(0f)) }
        repeat(2) { assertNull(sensor.update(.92f)) }
        assertEquals(true,sensor.visible())
        repeat(3) { assertNull(sensor.update(0f)) }
        assertNull(sensor.update(.4f))
        repeat(3) { assertNull(sensor.update(.04f)) }
        assertEquals(false,sensor.update(.01f))
        repeat(8) { assertNull(sensor.update(0f)) }
        assertNull(sensor.update(.9f))
        assertEquals(true,sensor.update(.9f))
        repeat(8) { assertNull(sensor.update(.87f)) }
    }

    @Test fun expiresAtThirtyMinutes() {
        val plan=LiveTaskPlan()
        plan.start("Kuşumu 30 dk izle, kadrajdan çıkınca kuş sesi aç",500L)
        assertEquals(1800L,plan.remaining(500L))
        assertFalse(plan.expired(1800499L))
        assertTrue(plan.expired(1800500L))
    }
}
