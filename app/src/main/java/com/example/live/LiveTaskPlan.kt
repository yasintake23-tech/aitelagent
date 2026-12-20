package com.example.live

import java.util.Locale

internal class LiveTaskPlan {
    var steps: List<String> = emptyList(); private set
    var index = 0; private set
    var evidence = ""; private set
    var failures = 0; private set
    var lastObservation = ""; private set
    var deadline = 0L; private set
    fun start(command: String, now: Long) {
        steps = emptyList(); index = 0; evidence = ""; failures = 0; lastObservation = ""
        deadline = if (isTimerInstruction(command)) durationSeconds(command)?.let { now + it * 1000L } ?: 0L else 0L
    }
    fun revise(command: String, now: Long): Boolean {
        val text = command.lowercase(Locale("tr", "TR"))
        if (!isTimerInstruction(text)) return false
        val seconds = durationSeconds(text) ?: return false
        val extend = Regex("""(?:daha|uzat|ekle|artır|arttir)""").containsMatchIn(text)
        deadline = (if (extend) maxOf(deadline, now) else now) + seconds * 1000L
        deadline = deadline.coerceAtMost(now + 8 * 3600_000L)
        return true
    }
    fun reopen(now: Long) {
        failures = 0
        if (expired(now)) deadline = 0L
    }
    fun replace(lines: String) {
        val completed = steps.take(index)
        val remaining = lines.lines().map { it.trim().take(160) }
            .filter { it.isNotBlank() && it !in completed }.distinct()
        steps = completed + remaining.take(32)
    }
    fun extend(lines: String) {
        val pending = steps.drop(index)
        val added = lines.lines().map { it.trim().take(160) }.filter { it.isNotBlank() && it !in pending }.distinct()
        steps = steps + added.take((64 - pending.size).coerceAtLeast(0))
    }
    fun advance(proof: String): Boolean {
        if (proof.isBlank() || index >= steps.size) return false
        evidence = proof.take(1000); index++; failures = 0; lastObservation = "Adım doğrulandı"
        return true
    }
    /** A locally verified interrupt is a new completed step, not completion of an unrelated pending item. */
    fun recordVerifiedStep(step: String, proof: String): Boolean {
        if (step.isBlank() || proof.isBlank()) return false
        steps = steps.take(index) + step.take(160) + steps.drop(index)
        return advance(proof)
    }
    /** Final goal evidence reconciles the remaining plan without claiming every obsolete substep occurred. */
    fun completeGoal(proof: String): Boolean {
        if (proof.isBlank()) return false
        if (steps.isEmpty()) steps = listOf("Kullanıcı hedefini uygula ve doğrula")
        if (index == steps.size) {
            evidence = proof.take(1000); lastObservation = "Görev doğrulandı"; failures = 0
            return true
        }
        if (steps.size - index > 1) steps = steps.take(index) + "Kalan hedefin doğrulanan sonucu"
        return advance(proof)
    }
    fun observe(action: String, ok: Boolean, verified: Boolean, pending: Boolean = false) {
        lastObservation = when {
            pending -> "Onay bekleniyor"
            !ok -> "Eylem yeniden inceleniyor"
            verified -> "Ekran doğrulandı"
            else -> "Sonuç kontrol ediliyor"
        }
        if (action == "read_screen" && ok) lastObservation = "Ekran okundu"
    }
    fun progressLabel(): String {
        if (steps.isEmpty()) return ""
        val done=index.coerceIn(0,steps.size)
        return "$done / ${steps.size} tamamlandı"
    }
    fun result(ok: Boolean) { failures = if (ok) 0 else failures + 1 }
    fun remaining(now: Long): Long = if (deadline == 0L) 0 else ((deadline - now + 999) / 1000).coerceAtLeast(0)
    fun expired(now: Long) = deadline > 0 && now >= deadline
    fun description() = "Plan: " + steps.withIndex().drop((index - 12).coerceAtLeast(0)).take(48).joinToString("; ") { (i, step) -> "${if (i < index) "[tamam]" else "[bekliyor]"} $step" } + "; Kanıt: $evidence; Son gözlem: $lastObservation; Hata: $failures"
    companion object {
        fun isContinuation(command: String): Boolean {
            val t = command.lowercase(Locale("tr", "TR")).trim()
            return listOf("devam et", "devam edin", "sürdür", "kaldığın yerden", "kaldığın yerden devam", "biraz daha", "tekrar dene", "görevi uzat", "süreyi uzat").any { t.contains(it) }
        }
        fun isTimerInstruction(command: String): Boolean {
            val text = command.lowercase(Locale("tr", "TR"))
            if (Regex("""(?:dakika|dk|saniye|sn|saat)\s*(?:uzunluğundaki|uzunluğunda|lık video|lik video)""").containsMatchIn(text)) return false
            return durationSeconds(text) != null && (isContinuation(text) ||
                listOf("süre", "zamanlayıcı", "geri say", "boyunca", "daha", "bekle", "kur", "uzat", "ayarla", "dakikalığına", "saniyeliğine", "mesajlaş", "konuş", "çalış", "takip et", "izle", "kadraj", "gözle", "yap").any { text.contains(it) } ||
                Regex("""^\s*(?:\d+|bir|iki|üç|dört|beş|altı|yedi|sekiz|dokuz|on|yirmi|otuz)\s*(?:dk|dakika|sn|saniye|saat)\s*[.!?]?\s*$""").matches(text))
        }
        fun durationSeconds(command: String): Long? {
            val text = command.lowercase(Locale("tr", "TR"))
            val m = Regex("""\b(\d{1,3}|bir|iki|üç|dört|beş|altı|yedi|sekiz|dokuz|on|yirmi|otuz)\s*(dakika|dk|saniye|sn|saat)(?:lığında|lığına|liği|liğine|lık|lik|ya|ye)?\b""").find(text) ?: return null
            val n = m.groupValues[1].toLongOrNull() ?: mapOf("bir" to 1L,"iki" to 2L,"üç" to 3L,"dört" to 4L,"beş" to 5L,"altı" to 6L,"yedi" to 7L,"sekiz" to 8L,"dokuz" to 9L,"on" to 10L,"yirmi" to 20L,"otuz" to 30L)[m.groupValues[1]] ?: return null
            val unit = when(m.groupValues[2]) { "saat" -> 3600; "dakika", "dk" -> 60; else -> 1 }
            return (n * unit).takeIf { it > 0 }?.coerceAtMost(8 * 3600L)
        }
    }
}

