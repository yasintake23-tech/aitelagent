package com.example.live

internal object LiveAudio {
    /** Normalized RMS of PCM16 little-endian, sampled to keep visualization cheap. */
    fun level(pcm: ByteArray, start: Int = 0, count: Int = pcm.size): Float {
        var i = start.coerceAtLeast(0)
        val end = (start + count).coerceAtMost(pcm.size)
        var sum = 0.0
        var n = 0
        while (i + 1 < end) {
            val sample = ((pcm[i].toInt() and 255) or (pcm[i + 1].toInt() shl 8)).toShort().toDouble() / 32768.0
            sum += sample * sample; n++; i += 8
        }
        return if (n == 0) 0f else (kotlin.math.sqrt(sum/n)*3.0).toFloat().coerceIn(0f,1f)
    }
    /** Modest software gain with saturation; never changes the system volume. */
    fun boost(pcm: ByteArray): ByteArray {
        val out = pcm.copyOf()
        var i = 0
        while (i + 1 < out.size) {
            val sample = ((pcm[i].toInt() and 255) or (pcm[i + 1].toInt() shl 8)).toShort().toInt()
            val boosted = (sample * 1.35f).toInt().coerceIn(-32768, 32767)
            out[i] = boosted.toByte()
            out[i + 1] = (boosted shr 8).toByte()
            i += 2
        }
        return out
    }
}
