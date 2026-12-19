package com.example.live

import android.content.Context

internal class LivePreferences(context: Context) {
    private val prefs = context.getSharedPreferences("live_settings", Context.MODE_PRIVATE)
    var name: String
        get() = prefs.getString("name", "Lumina") ?: "Lumina"
        set(value) { prefs.edit().putString("name", value.trim().take(32).ifBlank { "Lumina" }).apply() }
    var wake: Boolean
        get() = prefs.getBoolean("wake", false)
        set(value) { prefs.edit().putBoolean("wake", value).apply() }
    companion object {
        fun command(text: String, name: String): String? {
            val prefix = Regex("^\\s*" + Regex.escape(name) + "(?=\\s|[,.:!?]|$)[\\s,.:!?]*", RegexOption.IGNORE_CASE)
            val match = prefix.find(text) ?: return null
            return text.substring(match.range.last + 1).trim()
        }
    }
}
