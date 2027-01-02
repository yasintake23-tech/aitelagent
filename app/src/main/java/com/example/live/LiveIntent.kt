package com.example.live

import java.util.Locale

/** Local hints, not a replacement for Gemini's interpretation. */
internal object LiveIntent {
    private fun normal(text: String) = text.lowercase(Locale("tr", "TR")).trim()
    private val verbs = Regex("""(?:^|[\s,;])(?:aç|gir|git|bul|ara|arat|yaz|dokun|bas|kaydır|çevir|oku|göster|seç|başlat|kapat|sil|yükle|indir|kur|güncelle|izle|oynat|çalıştır|yap|gönder|at|incele|kontrol et|takip et|cevap ver|mesajlaş)(?:ar|er|ır|ir|ur|ür|abilir|ebilir|manı|meni|manıza|meni?z|manı istiyorum|meni istiyorum|ıp|ip|up|üp|arak|erek|alım|elim|sana|sene|acağın|eceğin|mayı|meyi|mak|mek|ın|in|un|ün)?(?:[\s,.!?;]|$)""")
    private val contextual = Regex("""(?:^|[\s,])(?:şuna|buna|oraya|buraya|sonrakine|öncekine|diğerine|aynısını|bir üstteki|bir alttaki|bir daha|daha aşağı|daha yukarı)(?:[\s,.!?]|$)""")
    private val explanation = Regex("""(?:nasıl (?:yapılır|açılır|kurulur|yüklenir|çalışır)|nedir|ne demek|mümkün mü|ne işe yarar|kaç (?:para|saat|dakika)|neden oluyor)""")
    fun deviceRequest(text: String, active: Boolean = false): Boolean {
        val t = normal(text)
        if (LiveProtocol.directNavigation(text) != null || LiveTaskPlan.isTimerInstruction(text) || LiveTaskPlan.isContinuation(text)) return true
        if (explanation.containsMatchIn(t) && !Regex("""(?:benim için|telefonda|telefonumda|şimdi aç|ara ve|bul ve)""").containsMatchIn(t)) return false
        return verbs.containsMatchIn(t) || (active && contextual.containsMatchIn(t)) ||
            listOf("sohbet et", "mesaj gönder", "mesaj at", "zamanlayıcı", "bekle", "ekranı", "uygulamaya", "sayfaya", "indirsene", "açsana", "girsene").any { t.contains(it) }
    }
    fun replacesGoal(text: String): Boolean = listOf("bunun yerine", "önceki görevi bırak", "yeni görev:", "o görevi bırak", "öncekini iptal et").any { normal(text).contains(it) }
    private val negative = Regex("""(?:gönderme|mesaj atma|mesajlaşma|yazma|yükleme|indirme|güncelleme|kurma)(?:[\s,.!?]|$)|istemiyorum|yapma|sakın|vazgeç""")
    fun explicitInstall(text: String): Boolean = Regex("""(?:^|[\s,])(?:yükle|indir|güncelle|kur)(?:[\s,.!?]|$|(?:meni|manı|abilir|ebilir|ar|er|ır|ir|ur|ür|meyi|mayı|sene|sana))""").containsMatchIn(normal(text)) && !explanation.containsMatchIn(normal(text)) && !negative.containsMatchIn(normal(text)) && (!normal(text).contains("kur") || normal(text).contains("uygulama") || normal(text).contains("play store"))
    fun explicitDownload(text: String): Boolean {
        val t = normal(text)
        return !explanation.containsMatchIn(t) && !negative.containsMatchIn(t) &&
            Regex("""(?:^|[\s,;])indir(?:[\s,.!?;]|$|meni|mek|meyi|sene|ebilir)""").containsMatchIn(t)
    }
    fun explicitMessage(text: String): Boolean {
        val t = normal(text)
        return !explanation.containsMatchIn(t) && !negative.containsMatchIn(t) && (listOf("mesaj gönder", "mesaj at", "mesajlaş", "cevap ver", "yanıt ver", "sohbet et").any { t.contains(it) } ||
            (t.contains("whatsapp") && Regex("""(?:yaz|gönder|mesaj at)(?:[\s,.!?]|$|manı|meni|abilir|ebilir)""").containsMatchIn(t)))
    }
}
