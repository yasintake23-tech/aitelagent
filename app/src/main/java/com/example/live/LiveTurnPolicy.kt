package com.example.live

import java.util.Locale

internal object LiveTurnPolicy {
    enum class Next { CONTINUE, COMPLETE, WAIT_FOR_USER }
    fun requiresIntervention(output: String): Boolean {
        val text = output.lowercase(Locale("tr", "TR"))
        return listOf("şifre", "parola", "kilitli", "ödeme", "satın alma", "onay", "izin", "hassas", "elle", "manuel", "sen bas", "kendin bas", "sizin basmanız", "kullanıcı müdahalesi", "yardımına ihtiyacım").any { text.contains(it) }
    }
    fun afterTurn(completed: Int, total: Int, observed: Boolean, timed: Boolean, output: String): Next {
        val text = output.lowercase(Locale("tr", "TR")).replace(Regex("\\s+"), " ").trim()
        val asksNext = listOf("başka bir şey", "başka ne", "başka iste", "ne yapayım", "napayım", "ne yapmamı", "şimdi ne yap", "sonraki talimat", "yeni komut", "nasıl devam edeyim", "talimatını bekliyorum", "komutunu bekliyorum", "komut bekliyorum", "sen bas", "sizin basmanız", "kendin bas", "elle yap", "manuel olarak bas", "manuel olarak yap", "yardımına ihtiyacım", "devam etmemi ister", "ne yapmamı istersin", "sana bırakıyorum", "onayını bekliyorum").any { text.contains(it) }
        val moreWork = listOf("şimdi devam edeceğim", "bir sonraki adım", "henüz bitmedi", "kalan adım", "devam ediyorum", "şimdi sırada").any { text.contains(it) }
        if (!timed && observed && total > 0 && completed >= total && !moreWork) return Next.COMPLETE
        if (asksNext && !moreWork && (!timed || requiresIntervention(text))) return Next.WAIT_FOR_USER
        if (!moreWork && (!timed || requiresIntervention(text)) && listOf("başaramadım", "başarısız oldu", "yapamadım", "tamamlayamadım", "işlemi gerçekleştiremedim", "ilerleyemiyorum", "devam edemiyorum").any { text.contains(it) })
            return Next.WAIT_FOR_USER
        return Next.CONTINUE
    }
}
