package com.example.live

internal object IdleWakePolicy {
    const val IDLE_MS=90000L
    fun shouldSleep(enabled:Boolean, listenerReady:Boolean, busy:Boolean, muted:Boolean, idleMs:Long):Boolean =
        enabled && listenerReady && !busy && !muted && idleMs>=IDLE_MS
}
