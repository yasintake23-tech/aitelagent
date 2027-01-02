package com.example.live

import android.content.Context

internal class LivePreferences(context: Context) {
    private val prefs = context.getSharedPreferences("live_settings", Context.MODE_PRIVATE)
    var name: String
        get() = prefs.getString("name", "Erneys") ?: "Erneys"
        set(value) { prefs.edit().putString("name", value.trim().take(32).ifBlank { "Erneys" }).apply() }
    var voice: String
        get() = LiveVoices.resolve(prefs.getString("voice", LiveVoices.DEFAULT).orEmpty())
        set(value) { prefs.edit().putString("voice", LiveVoices.resolve(value)).apply() }
    var wake: Boolean
        get() = prefs.getBoolean("wake", false)
        set(value) { prefs.edit().putBoolean("wake", value).apply() }
    var standby: Boolean
        get() = prefs.getBoolean("standby_wake", false)
        set(value) { prefs.edit().putBoolean("standby_wake", value).apply() }
    var routineAutoApproval: Boolean
        get() = prefs.getBoolean("routine_auto_approval", false)
        set(value) { prefs.edit().putBoolean("routine_auto_approval", value).apply() }
    var experimentalAutonomy: Boolean
        get() = prefs.getBoolean("experimental_autonomy", false)
        set(value) { prefs.edit().putBoolean("experimental_autonomy", value).apply() }
    companion object {
        private fun normalized(value: String): String =
            java.text.Normalizer.normalize(value.lowercase(java.util.Locale.ROOT), java.text.Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "").replace('ı', 'i')
        /** Exact standalone name anywhere, including multi-word or split recognition. */
        fun heardName(text: String, name: String): Boolean {
            val token = Regex("[\\p{L}\\p{N}]+")
            val expected = normalized(token.findAll(name).joinToString("") { it.value })
            if (expected.isBlank()) return false
            val words = token.findAll(text).map { normalized(it.value) }.toList()
            val maxWords = token.findAll(name).count() + 1
            return words.indices.any { start ->
                (1..minOf(maxWords, words.size - start)).any { count ->
                    words.subList(start, start + count).joinToString("") == expected
                }
            }
        }
        fun addressedCommand(text: String, name: String): String? =
            WakeWords.aliasCommand(text) ?:
            command(text, name) ?: command(text.replaceFirst(Regex("(?i)^\\s*(hey|alo|ey|şimdi|lütfen)[\\s,]+"), ""), name)
        fun command(text: String, name: String): String? {
            val words = Regex("[\\p{L}\\p{N}]+").findAll(text).toList()
            val expected = normalized(name).replace(Regex("[^\\p{L}\\p{N}]"), "")
            if (expected.isBlank()) return null
            val count = Regex("[\\p{L}\\p{N}]+").findAll(name).count()
            for (n in 1..minOf(words.size, count + 1)) {
                val candidate = normalized(words.take(n).joinToString("") { it.value })
                val exact = candidate == expected
                val close = expected.length >= 5 && candidate.length == expected.length &&
                    candidate.zip(expected).count { (a, b) -> a != b } == 1
                if (exact || close) return text.substring(words[n - 1].range.last + 1)
                    .trimStart { it.isWhitespace() || it in ",.:!?-" }.trim()
            }
            return null
        }
    }
}
