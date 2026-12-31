package com.example.live

internal object LiveListeningPolicy {
    const val FOLLOW_UP_MS = 90000L
    fun acceptBare(focused: Boolean, paused: Boolean, active: Boolean, until: Long, now: Long): Boolean =
        focused || paused || (!active && until > now)
    fun frameInterval(active: Boolean): Long = if (active) 1000L else 3000L
}

/** One bounded replay of a conversation request that has not yielded any response or tool call. */
internal class LiveResponseWatch {
    private var prompt: String? = null
    private var since = 0L
    private var retried = false
    val waiting: Boolean get() = prompt != null
    fun begin(value: String, now: Long) { prompt = value; since = now; retried = false }
    fun clear() { prompt = null; since = 0L; retried = false }
    fun reconnected(now: Long) { if (waiting) since = now }
    fun timedOut(now: Long): Boolean = waiting && now - since >= 12000L
    fun retry(now: Long): String? {
        val value = prompt ?: return null
        if (retried) return null
        retried = true; since = now
        return value
    }
}
