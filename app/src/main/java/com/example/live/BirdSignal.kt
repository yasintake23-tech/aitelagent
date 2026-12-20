package com.example.live

/** Ignore uncertain samples. Require an initial sighting before acting on absence. */
internal class BirdSignal {
    private var present:Boolean?=null
    private var streak=0
    fun update(confidence:Float):Boolean? {
        val seen=when {
            confidence>=.55f -> true
            confidence<.2f -> false
            else -> { streak=0; return null }
        }
        if(seen==present || (!seen && present==null)) { streak=0; return null }
        if(++streak < (if(seen) 2 else 4)) return null
        streak=0
        val first=present==null
        present=seen
        return if(first) null else seen
    }
    fun visible()=present
}
