package com.example.live

import org.junit.Assert.*
import org.junit.Test

class PlayStoreSearchPolicyTest {
    @Test fun exactSearchLabelsAreAllowedOnlyOnTheOfficialStore() {
        val pkg = LiveActionPolicy.PLAY_STORE
        for (label in listOf("Ara", "Arama", "Search", "Ara sekmesi", "Search tab", "Ara, seçili", "Search, tab 3 of 5")) {
            assertTrue(label, LiveActionPolicy.isPlayStoreSearchControl(pkg, label))
        }
        for (label in listOf("Satın al", "Ödemeyi onayla", "Ara ve satın al", "Yükle", "Search and pay", "İzin ver", "Sil")) {
            assertFalse(label, LiveActionPolicy.isPlayStoreSearchControl(pkg, label))
        }
        assertFalse(LiveActionPolicy.isPlayStoreSearchControl("com.android.settings", "Ara"))
        assertTrue(LiveActionPolicy.paymentScreen(listOf("Ödemeyi onayla")))
    }
    @Test fun storeQueryIsLimitedToPlainSearchText() {
        assertTrue(LiveActionPolicy.validStoreQuery("Minecraft"))
        assertTrue(LiveActionPolicy.validStoreQuery("Google Gemini"))
        assertFalse(LiveActionPolicy.validStoreQuery(""))
        assertFalse(LiveActionPolicy.validStoreQuery("test@example.com"))
        assertFalse(LiveActionPolicy.validStoreQuery("şifre"))
        assertFalse(LiveActionPolicy.validStoreQuery("1234567890"))
    }
}
