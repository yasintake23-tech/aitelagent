package com.example.live

import org.junit.Assert.*
import org.junit.Test

class LiveTimedAutonomyTest {
    @Test fun timerParsesLongTurkishCommands() {
        assertEquals(1800L, LiveTaskPlan.durationSeconds("30 dk boyunca Reels kaydır"))
        assertEquals(2700L, LiveTaskPlan.durationSeconds("kırk beş dakika boyunca mesajlaş"))
        assertEquals(5400L, LiveTaskPlan.durationSeconds("bir saat otuz dakika çalış"))
        assertEquals(1800L, LiveTaskPlan.durationSeconds("yarım saat izle"))
        assertTrue(LiveTaskPlan.isTimerInstruction("30 dk Instagram'da kaydır"))
        assertFalse(LiveTaskPlan.isTimerInstruction("30 dakikalık video bul"))
        assertFalse(LiveTaskPlan.isTimerInstruction("30 dakika sonra aç"))
        assertTrue(LiveTaskPlan.timerOnly("5 dakika daha"))
        assertFalse(LiveTaskPlan.timerOnly("30 dakika YouTube'da video izle"))
    }
    @Test fun deadlineSurvivesReplanAndCanOnlyBeExtendedByUser() {
        val p = LiveTaskPlan()
        p.start("30 dk boyunca izle", 1000L)
        p.replace("İzle")
        assertTrue(p.advance("Görüntü açık"))
        p.extend("Sonraki görüntüyü izle")
        assertEquals(1800L, p.remaining(1000L))
        assertFalse(p.revise("bir sonraki videoya geç", 10000L))
        assertEquals(1791L, p.remaining(10000L))
        assertTrue(p.revise("5 dakika daha", 10000L))
        assertEquals(2101000L, p.deadline)
        assertFalse(p.expired(2100999L))
        assertTrue(p.expired(2101000L))
    }
    @Test fun timedTurnsDoNotStopAfterGenericCompletionButActualInterventionDoes() {
        assertEquals(LiveTurnPolicy.Next.CONTINUE, LiveTurnPolicy.afterTurn(5,5,true,true,"Bitti, başka ne yapayım?"))
        assertEquals(LiveTurnPolicy.Next.WAIT_FOR_USER, LiveTurnPolicy.afterTurn(4,5,true,true,"Ödeme onayı gerekiyor, sen bas."))
        val g = LiveStallGuard()
        repeat(100) { assertFalse(g.record("swipe_at", true, false, true)) }
        repeat(3) { assertFalse(g.record("click_node", false, false, false)) }
        assertTrue(g.record("click_node", false, false, false))
    }
    @Test fun experimentalDownloadIsExplicitAndNeverPaymentOrDeletion() {
        val kind = LiveActionPolicy.approvalKind("com.android.chrome", "İndir")!!
        assertTrue(LiveActionPolicy.mayExperimentalAutoApprove(kind, "Tarayıcıdan dosyayı indir"))
        assertFalse(LiveActionPolicy.mayExperimentalAutoApprove(kind, "Siteyi aç"))
        assertFalse(LiveActionPolicy.mayExperimentalAutoApprove(kind, "Dosyayı indirme"))
        assertFalse(LiveActionPolicy.mayExperimentalAutoApprove("Fotoğraf silme", "Fotoğrafları sil"))
        assertNull(LiveActionPolicy.approvalKind("com.android.vending", "Satın al"))
        assertNull(LiveActionPolicy.approvalKind("com.android.chrome", "Yine de indir"))
        assertTrue(LiveActionPolicy.paymentScreen(listOf("Ödemeyi onayla")))
    }
}
