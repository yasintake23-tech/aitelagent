package com.example.live

internal object LiveAudio {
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
