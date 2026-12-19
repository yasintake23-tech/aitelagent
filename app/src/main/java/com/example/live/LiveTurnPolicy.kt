package com.example.live

import java.util.Locale

internal object LiveTurnPolicy {
    enum class Next { CONTINUE, COMPLETE, WAIT_FOR_USER }
    fun afterTurn(completed: Int, total: Int, observed: Boolean, timed: Boolean, output: String): Next {
        if (timed) return Next.CONTINUE
        val text = output.lowercase(Locale("tr", "TR")).replace(Regex("\\s+"), " ").trim()
        val asksNext = listOf("başka bir şey", "başka ne", "başka iste", "ne yapayım", "napayım", "ne yapmamı", "şimdi ne yap", "sonraki talimat", "yeni komut", "nasıl devam edeyim").any { text.contains(it) }
        val moreWork = listOf("şimdi devam edeceğim", "bir sonraki adım", "henüz bitmedi", "kalan adım", "devam ediyorum", "şimdi sırada").any { text.contains(it) }
        if (observed && total > 0 && completed >= total && !moreWork) return Next.COMPLETE
        if (asksNext) return Next.WAIT_FOR_USER
        return Next.CONTINUE
    }
}
