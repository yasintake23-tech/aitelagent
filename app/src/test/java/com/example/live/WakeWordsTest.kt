package com.example.live

import org.junit.Assert.*
import org.junit.Test

class WakeWordsTest {
    @Test fun recognizesNamesAndTurkishAliases() {
        assertTrue(WakeWords.matches("Jarvis","Jarvis"))
        assertTrue(WakeWords.matches("Hey Jarvis","Jarvis"))
        assertTrue(WakeWords.matches("Hey, buraya bak!","Jarvis"))
        assertTrue(WakeWords.matches("Hey beni dinle","Erneys"))
        assertEquals("YouTube'u aç",LivePreferences.addressedCommand("Hey buraya bak, YouTube'u aç","Erneys"))
        assertFalse(WakeWords.matches("Bugün Jarvis hakkında konuştuk","Jarvis"))
        assertFalse(WakeWords.matches("Buraya bak","Jarvis"))
        assertFalse(WakeWords.matches("Hey","Jarvis"))
    }
    @Test fun idleTransitionPreservesActiveTasks() {
        assertFalse(IdleWakePolicy.shouldSleep(true,true,false,false,89999))
        assertTrue(IdleWakePolicy.shouldSleep(true,true,false,false,90000))
        assertFalse(IdleWakePolicy.shouldSleep(true,true,true,false,600000))
        assertFalse(IdleWakePolicy.shouldSleep(true,false,false,false,600000))
        assertFalse(IdleWakePolicy.shouldSleep(false,true,false,false,600000))
        assertFalse(IdleWakePolicy.shouldSleep(true,true,false,true,600000))
    }
}
