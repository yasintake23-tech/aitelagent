package com.example.live

/** Bounded history; repeated failed actions on an unchanged observed screen need a different route. */
internal class LiveRecovery {
    private data class Attempt(val count: Int, val uncertain: Boolean)
    private val attempts = LinkedHashMap<String, Attempt>()
    fun clear() = attempts.clear()
    fun blocked(key: String): Boolean = attempts[key]?.let { it.uncertain || it.count >= 2 } == true
    fun record(key: String, success: Boolean, uncertain: Boolean = false) {
        if (success && !uncertain) attempts.remove(key)
        else attempts[key] = Attempt((attempts[key]?.count ?: 0) + 1, uncertain || attempts[key]?.uncertain == true)
        while (attempts.size > 64) attempts.remove(attempts.keys.first())
    }
    companion object {
        fun advice(name: String, error: String, dispatched: Boolean): String {
            if (error.contains("hassas", true) || error.contains("güvenli değil", true) || error.contains("kullanıcı yapmalı", true))
                return "Gerçek güvenlik engeli: başka koordinat veya araçla aşma. Kullanıcıya yalnızca bu somut engeli bildir."
            if (dispatched) return "Eylem Android'e gönderildi. Önce güncel sonucu gözle; yeniden gönderme, silme veya yükleme yapma. Hedef gerçekleşmediyse kanıtla ve alternatif yol seç."
            if (error.contains("ekran", true) || error.contains("kimlik", true) || error.contains("hedef değişti", true))
                return "read_screen ile taze gözlem al. Yeni screen_id ve doğru düğme kimliğini kullan; eski koordinatı veya kimliği tekrar kullanma."
            return when (name) {
                "open_app" -> "list_apps ile gerçek uygulama adını/paketini bul; doğru tek eşleşmeyi seç. Uygulama açıksa mevcut ekrandan ilerle."
                "click_node", "tap_at", "long_press_node", "long_press_at" -> "Önce ekranı yeniden oku. Görünen doğru etiketli düğmeyi veya güvenli güncel koordinatı dene; hedef yoksa arama/menü/geri yolu değerlendir."
                "type_text", "submit_search" -> "Güncel düzenlenebilir alanı bul; alan odaklanmıyorsa görünür arama düğmesine tıkla ve yeniden oku. Eski field_id kullanma."
                else -> "Son ekranı incele; kalan hedef için plan_task ile farklı bir yol oluştur. Aynı başarısız çağrıyı kopyalama."
            }
        }
    }
}
