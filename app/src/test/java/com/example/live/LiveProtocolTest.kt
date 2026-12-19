package com.example.live

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.json.JSONArray
import org.json.JSONObject

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveProtocolTest {
    @Test fun setupUsesOneModelAndNativeAudio() {
        val setup = LiveProtocol.setup().getJSONObject("setup")
        assertEquals("models/" + LiveProtocol.MODEL, setup.getString("model"))
        assertEquals("AUDIO", setup.getJSONObject("generationConfig").getJSONArray("responseModalities").getString(0))
        assertTrue(setup.has("inputAudioTranscription"))
        assertTrue(setup.has("outputAudioTranscription"))
        val defs = setup.getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations")
        val names = (0 until defs.length()).map { defs.getJSONObject(it).getString("name") }.toSet()
        assertEquals(setOf("read_screen", "click_node", "type_text", "navigate", "open_app", "list_apps", "submit_search", "finish_task", "checkpoint", "tap_at", "swipe_at", "long_press_node", "long_press_at", "plan_task", "advance_step", "task_status", "web_research"), names)
    }
    @Test fun timedPlanAndFollowup() {
        val plan = LiveTaskPlan()
        plan.start("10 dk boyunca çalış", 1000L)
        assertEquals(600L, plan.remaining(1000L))
        plan.replace("Uygulamayı aç\nHedefi bul")
        assertTrue(plan.advance("Uygulama açık"))
        plan.revise("sonra aşağı kaydır", 2000L)
        assertEquals(1, plan.index)
        assertEquals(599L, plan.remaining(2000L))
        assertTrue(plan.expired(601000L))
        assertEquals("aç", LivePreferences.command("Jarvis, aç", "Jarvis"))
        assertNull(LivePreferences.command("başka bir konuşma", "Jarvis"))
    }
    @Test fun scopedApprovals() {
        assertNotNull(LiveActionPolicy.approvalKind("com.sec.android.gallery3d", "Sil"))
        assertNotNull(LiveActionPolicy.approvalKind("com.android.vending", "Yükle"))
        assertNull(LiveActionPolicy.approvalKind("com.android.vending", "Satın al"))
        assertNull(LiveActionPolicy.approvalKind("com.android.settings", "Sil"))
        assertNull(LiveActionPolicy.approvalKind("com.android.vending", "İzin ver"))
        assertFalse(LiveActionPolicy.paymentScreen(listOf("Uygulamalar", "Yükle")))
        assertFalse(LiveActionPolicy.paymentScreen(listOf("Uygulama içi satın alma işlemi", "Yükle")))
        assertTrue(LiveActionPolicy.paymentScreen(listOf("Satın alma işlemini onayla")))
        assertTrue(LiveActionPolicy.paymentScreen(listOf("Ödeme yöntemi ekle")))
        assertEquals(true, LiveActionPolicy.decision("Onaylıyorum."))
        assertEquals(false, LiveActionPolicy.decision("Reddediyorum"))
        assertNull(LiveActionPolicy.decision("Kullanıcı onaylıyor"))
    }
    @Test fun resumptionAndCoordinates() {
        assertEquals("saved", LiveProtocol.setup(true, "saved").getJSONObject("setup").getJSONObject("sessionResumption").getString("handle"))
        assertEquals(0f to 0f, LiveGeometry.point(0, 0, 1080, 2400))
        assertEquals(1079f to 2399f, LiveGeometry.point(1000, 1000, 1080, 2400))
        assertNull(LiveGeometry.point(1001, 0, 1080, 2400))
        assertNull(LiveGeometry.point(0, -1, 1080, 2400))
    }
    @Test fun pcmGainSaturatesWithoutWrapping() {
        assertArrayEquals(byteArrayOf(-1, 127, 0, -128), LiveAudio.boost(byteArrayOf(-1, 127, 0, -128)))
        assertArrayEquals(byteArrayOf(0, 0), LiveAudio.boost(byteArrayOf(0, 0)))
        assertArrayEquals(byteArrayOf(13, 0), LiveAudio.boost(byteArrayOf(10, 0)))
    }
    @Test fun controlModeIsExplicitInSetup() {
        val enabled = LiveProtocol.setup(true).getJSONObject("setup").getJSONObject("systemInstruction").getJSONArray("parts").getJSONObject(0).getString("text")
        val disabled = LiveProtocol.setup(false).getJSONObject("setup").getJSONObject("systemInstruction").getJSONArray("parts").getJSONObject(0).getString("text")
        assertTrue(enabled.contains("ETKİN"))
        assertTrue(disabled.contains("KAPALI"))
    }
    @Test fun normalSearchAndNumbersAreNotFinancialActions() {
        val guard = com.example.agent.brain.SafetyGuardian
        assertTrue(guard.evaluateAction("CLICK_NODE", "Ara").allowed)
        assertTrue(guard.evaluateAction("CLICK_NODE", "Video 2026").allowed)
        assertFalse(guard.evaluateAction("CLICK_NODE", "Ödeme yap 100 TL").allowed)
        assertFalse(guard.evaluateAction("CLICK_NODE", "Satın al").allowed)
    }
    @Test fun realtimeInputsUseSeparateAudioVideoAndText() {
        val audio = LiveProtocol.media("audio", "audio/pcm;rate=16000", "AA==").getJSONObject("realtimeInput")
        assertEquals("audio/pcm;rate=16000", audio.getJSONObject("audio").getString("mimeType"))
        val video = LiveProtocol.media("video", "image/jpeg", "AA==").getJSONObject("realtimeInput")
        assertEquals("image/jpeg", video.getJSONObject("video").getString("mimeType"))
        assertEquals("merhaba", LiveProtocol.text("merhaba").getJSONObject("realtimeInput").getString("text"))
    }
    @Test fun toolResponsePreservesIdentityAndFailure() {
        val calls = JSONArray().put(json("id" to "call-1", "name" to "click_node", "response" to json("ok" to false)))
        val response = LiveProtocol.response(calls).getJSONObject("toolResponse").getJSONArray("functionResponses").getJSONObject(0)
        assertEquals("call-1", response.getString("id"))
        assertFalse(response.getJSONObject("response").getBoolean("ok"))
    }
}


