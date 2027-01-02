package com.example.live

import java.util.Locale

/** Only these exact, visible local actions are eligible for a single-use user approval. */
internal object LiveActionPolicy {
    const val PLAY_STORE = "com.android.vending"
    private val whatsApp = setOf("com.whatsapp", "com.whatsapp.w4b")
    fun isWhatsApp(pkg: String) = pkg in whatsApp
    private val galleries = setOf("com.sec.android.gallery3d", "com.google.android.apps.photos", "com.android.gallery3d", "com.miui.gallery")
    private fun norm(value: String) = value.trim().lowercase(Locale.ROOT).replace("\u0307", "").replace('ı', 'i')
    private val delete = setOf("sil", "delete", "çöp kutusuna taşı", "move to trash", "move to bin", "çöp kutusuna gönder", "kalıcı olarak sil", "delete permanently")
    private val install = setOf("yükle", "install", "güncelle", "update")
    private val browsers = setOf("com.android.chrome", "com.sec.android.app.sbrowser", "org.mozilla.firefox", "com.microsoft.emmx", "com.brave.browser", "com.opera.browser", "com.android.browser")
    private val download = setOf("indir", "download", "dosya indir", "download file")
    fun isGallery(pkg: String) = pkg in galleries
    fun approvalKind(pkg: String, label: String): String? = when {
        isGallery(pkg) && (delete.any { norm(it) == norm(label) } || Regex("""^(?:[0-9]+ (?:öğeyi|fotoğrafi|items?) sil|sil \([0-9]+\))$""").matches(norm(label))) -> "Fotoğraf silme"
        isWhatsApp(pkg) && norm(label) in setOf("gönder", "send", "mesaj gönder", "send message", "mesaji gönder", "send_message") -> "WhatsApp mesaj gönderme"
        pkg == PLAY_STORE && install.any { norm(it) == norm(label) } -> "Play Store uygulama yükleme/güncelleme"
        pkg in browsers && download.any { norm(it) == norm(label) } -> "Tarayıcı dosya indirme"
        else -> null
    }
    fun mayAutoApprove(kind: String, instruction: String): Boolean = when (kind) {
        "Play Store uygulama yükleme/güncelleme" -> LiveIntent.explicitInstall(instruction)
        "WhatsApp mesaj gönderme" -> LiveIntent.explicitMessage(instruction)
        else -> false
    }
    fun mayExperimentalAutoApprove(kind: String, instruction: String): Boolean =
        mayAutoApprove(kind, instruction) || (kind == "Tarayıcı dosya indirme" && LiveIntent.explicitDownload(instruction))
    /** Only exact search labels on the official store, never model-supplied labels. */
    fun isPlayStoreSearchControl(pkg: String, label: String): Boolean {
        if (pkg != PLAY_STORE) return false
        val text = norm(label).replace(Regex("""\s+"""), " ")
        return Regex("""^(?:ara|arama|search)(?:\s+(?:yap|button|tab|sekme|sekmesi))?(?:\s*[,·]\s*(?:selected|seçili|(?:tab|sekme)\s+\d+(?:\s*(?:/|of|\/)\s*\d+)?))?$""").matches(text)
    }
    fun validStoreQuery(query: String): Boolean {
        val q = query.trim()
        return q.isNotBlank() && q.length <= 120 && !q.contains('@') &&
            !Regex("""\d{5,}""").containsMatchIn(q) && !q.any { it.isISOControl() } &&
            listOf("parola", "şifre", "password", "api key", "kart numarası", "telefon numarası").none { q.contains(it, true) }
    }
    fun paymentScreen(texts: List<String>): Boolean = texts.any { t ->
        val value = norm(t)
        listOf("satın alma işlemini onayla", "ödemeyi onayla", "ödeme yöntemini seç", "ödeme yöntemi ekle",
            "confirm purchase", "complete purchase", "satın alma doğrulaması", "ödeme bilgileri", "payment details", "payment methods", "purchase authentication", "add payment method", "choose a payment method",
            "kart numarası", "card number", "enter password", "şifrenizi girin", "parolanızı girin").any { value.contains(norm(it)) }
    }
    fun decision(text: String): Boolean? = when (norm(text).trimEnd('.', '!', '?')) {
        "onayliyorum", "onayla", "onay veriyorum" -> true
        "onaylamiyorum", "reddediyorum", "reddet", "hayir", "iptal" -> false
        else -> null
    }
}

