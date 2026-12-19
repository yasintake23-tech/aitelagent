package com.example.live

import java.util.Locale

internal class LiveTaskPlan {
    var steps: List<String> = emptyList(); private set
    var index = 0; private set
    var evidence = ""; private set
    var failures = 0; private set
    var deadline = 0L; private set
    fun start(command: String, now: Long) {
        steps = emptyList(); index = 0; evidence = ""; failures = 0
        deadline = durationSeconds(command)?.let { now + it * 1000L } ?: 0L
    }
    fun revise(command: String, now: Long) {
        val text = command.lowercase(Locale("tr", "TR"))
        if (listOf("süreyi", "süresini", "zamanlayıcı", "kalan süre", "dakika daha", "dk daha").any { text.contains(it) })
            durationSeconds(command)?.let { deadline = now + it * 1000L }
    }
    fun replace(lines: String) {
        val completed = steps.take(index)
        val remaining = lines.lines().map { it.trim().take(160) }
            .filter { it.isNotBlank() && it !in completed }.distinct()
        steps = completed + remaining.take(24 - completed.size)
    }
    fun advance(proof: String): Boolean {
        if (proof.isBlank() || index >= steps.size) return false
        evidence = proof.take(1000); index++; failures = 0
        return true
    }
    fun result(ok: Boolean) { failures = if (ok) 0 else failures + 1 }
    fun remaining(now: Long): Long = if (deadline == 0L) 0 else ((deadline - now + 999) / 1000).coerceAtLeast(0)
    fun expired(now: Long) = deadline > 0 && now >= deadline
    fun description() = "Plan: " + steps.mapIndexed { i, step -> "${if (i < index) "[tamam]" else "[bekliyor]"} $step" }.joinToString("; ") + "; Kanıt: $evidence; Hata: $failures"
    companion object {
        fun durationSeconds(command: String): Long? {
            val text = command.lowercase(Locale("tr", "TR"))
            val m = Regex("""\b(\d{1,3}|bir|iki|üç|dört|beş|altı|yedi|sekiz|dokuz|on|yirmi|otuz)\s*(dakika|dk|saniye|sn|saat)\b""").find(text) ?: return null
            val n = m.groupValues[1].toLongOrNull() ?: mapOf("bir" to 1L,"iki" to 2L,"üç" to 3L,"dört" to 4L,"beş" to 5L,"altı" to 6L,"yedi" to 7L,"sekiz" to 8L,"dokuz" to 9L,"on" to 10L,"yirmi" to 20L,"otuz" to 30L)[m.groupValues[1]] ?: return null
            val unit = when(m.groupValues[2]) { "saat" -> 3600; "dakika", "dk" -> 60; else -> 1 }
            return (n * unit).takeIf { it > 0 }?.coerceAtMost(8 * 3600L)
        }
    }
}

