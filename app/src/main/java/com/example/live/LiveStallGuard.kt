package com.example.live

/** Count retries across turns and reconnects. Reading or rewriting a plan is not progress. */
internal class LiveStallGuard {
    private var errors=0
    private var calls=0
    private var timeouts=0
    private var lastAction=""
    private var repeats=0

    fun reset() {
        errors=0; calls=0; timeouts=0; lastAction=""; repeats=0
    }

    fun timeout():Boolean = ++timeouts >= 2

    fun record(action:String, ok:Boolean, advanced:Boolean, changed:Boolean):Boolean {
        if(advanced) { reset(); return false }
        calls++
        if(!ok) errors++
        if(action==lastAction) repeats++ else { lastAction=action; repeats=1 }
        if(ok && changed) { errors=0; timeouts=0 }
        return errors>=4 || calls>=24 || (!changed && repeats>=6)
    }
}
