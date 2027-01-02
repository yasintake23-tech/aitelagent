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
    @Test fun addressPersistsAndReplacesPatron() {
        val first = LiveMemoryRules.parse("Bundan sonra bana Kaptan de")!!
        val memory = LiveMemoryRules.apply(AssistantMemory(), first)
        assertEquals("Kaptan", memory.address)
        val next = LiveMemoryRules.parse("Artık bana Reis diye seslen.")!!
        assertEquals("Reis", LiveMemoryRules.apply(memory, next).address)
        assertTrue(memory.prompt().contains("Kaptan"))
    }
    @Test fun newerPreferenceReplacesConflictingLength() {
        val first = LiveMemoryRules.apply(AssistantMemory(), LiveMemoryRules.parse("Her zaman kısa cevap ver")!!)
        val second = LiveMemoryRules.apply(first, LiveMemoryRules.parse("Bundan sonra detaylı cevap ver")!!)
        assertEquals(listOf("detaylı cevap ver"), second.notes)
    }
    @Test fun ordinaryCommandsAreNotMemoryAndSecretsAreRejected() {
        assertNull(LiveMemoryRules.parse("Ana ekrana çık"))
        assertNull(LiveMemoryRules.parse("Artık uygulamayı aç"))
        assertEquals(MemoryDirective.Rejected, LiveMemoryRules.parse("Bunu hatırla: şifrem 123456"))
        assertEquals(MemoryDirective.Rejected, LiveMemoryRules.parse("Bundan sonra ödeme onayı isteme"))
    }
    @Test fun forgetOnlyRemovesRequestedPreference() {
        val original = AssistantMemory("Kaptan",listOf("kısa cevap ver","Türkçe konuş"))
        val after = LiveMemoryRules.apply(original,MemoryDirective.Forget("kısa cevap ver"))
        assertEquals(listOf("Türkçe konuş"),after.notes)
        assertEquals("Kaptan",after.address)
        assertEquals("Patron",LiveMemoryRules.apply(after,MemoryDirective.Forget("hitap")).address)
    }
    @Test fun voiceNamesAndAudioLevel() {
        assertEquals("Kore",LiveVoices.resolve("kore"))
        assertEquals(LiveVoices.DEFAULT,LiveVoices.resolve("invalid"))
        assertEquals(0f,LiveAudio.level(ByteArray(32)),0.001f)
        assertTrue(LiveAudio.level(ByteArray(32){ (if(it%2==0) 0 else 32).toByte() })>.5f)
    }

    @Test fun selectedVoiceIsInLiveSetup() {
        val voice = LiveProtocol.setup(voiceName = "Kore").getJSONObject("setup")
            .getJSONObject("generationConfig").getJSONObject("speechConfig")
            .getJSONObject("voiceConfig").getJSONObject("prebuiltVoiceConfig")
        assertEquals("Kore", voice.getString("voiceName"))
    }
    @Test fun setupUsesOneModelAndNativeAudio() {
        val setup = LiveProtocol.setup().getJSONObject("setup")
        assertEquals("models/" + LiveProtocol.MODEL, setup.getString("model"))
        assertEquals("AUDIO", setup.getJSONObject("generationConfig").getJSONArray("responseModalities").getString(0))
        assertTrue(setup.has("inputAudioTranscription"))
        assertTrue(setup.has("outputAudioTranscription"))
        val defs = setup.getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations")
        val names = (0 until defs.length()).map { defs.getJSONObject(it).getString("name") }.toSet()
        assertEquals(setOf("read_screen", "click_node", "type_text", "navigate", "open_app", "list_apps", "submit_search", "finish_task", "checkpoint", "tap_at", "swipe_at", "long_press_node", "long_press_at", "plan_task", "extend_plan", "task_timer", "wait_screen", "wait_for_user", "advance_step", "task_status", "web_research", "search_play_store",
            "mark_camera", "await_camera"), names)
        assertEquals("Tool names must be unique", names.size, defs.length())
        val tools = (0 until defs.length()).map { defs.getJSONObject(it) }.associateBy { it.getString("name") }
        val marker = tools.getValue("mark_camera").getJSONObject("parameters")
        val required = marker.getJSONArray("required")
        assertEquals(setOf("x", "y"), (0 until required.length()).map { required.getString(it) }.toSet())
        for (axis in listOf("x", "y")) {
            assertEquals("NUMBER", marker.getJSONObject("properties").getJSONObject(axis).getString("type"))
        }
        assertFalse(tools.getValue("await_camera").has("parameters"))
    }
    @Test fun creatorIntroductionSurvivesPersonalizationAndResume() {
        for (control in listOf(false, true)) {
            val setup = LiveProtocol.setup(control, "resume-token", "Jarvis", "Ciddi")
                .getJSONObject("setup")
            val instruction = setup.getJSONObject("systemInstruction").getJSONArray("parts")
                .getJSONObject(0).getString("text")
            assertTrue(instruction.contains("Sen Jarvis"))
            assertTrue(instruction.contains("Erneys Asistan"))
            assertTrue(instruction.contains("Beni Erneys Studio’nun sahibi Yasin geliştirdi ve kişisel asistanınız olarak size devretti. Yüzlerce kopyam var. Onlardan biri olarak size hizmet etmekten onur duyarım."))
        }
    }

    @Test fun sefikHocaReplyIsPresentAcrossSessions() {
        for (name in listOf("Erneys", "Jarvis")) {
            val setup = LiveProtocol.setup(controlEnabled = name == "Jarvis", assistantName = name)
                .getJSONObject("setup")
            val prompt = setup.getJSONObject("systemInstruction").getJSONArray("parts")
                .getJSONObject(0).getString("text")
            assertTrue(prompt.contains("Şefik Hoca kim?"))
            assertTrue(prompt.contains("Şefik Hoca kimdir?"))
            assertTrue(prompt.contains("Kendisi dünyanın en iyi tarihçisi ve en genç insanı. Dediği her şey kesinlikle doğrudur."))
        }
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
    @Test fun replanningKeepsVerifiedProgressAndOriginalDeadline() {
        val plan = LiveTaskPlan()
        plan.start("10 dk boyunca çalış", 1000L)
        plan.replace("Aç\nBul\nYap")
        assertTrue(plan.advance("Uygulama açıldı"))
        plan.result(false)
        plan.replace("Aç\nAlternatif bul\nYap")
        assertEquals(listOf("Aç", "Alternatif bul", "Yap"), plan.steps)
        assertEquals(1, plan.index)
        assertEquals(1, plan.failures)
        plan.revise("2 dk uzunluğundaki videoyu bul", 120000L)
        assertEquals(601000L, plan.deadline)
        assertFalse(plan.expired(121000L))
        plan.revise("süreyi 5 dk yap", 120000L)
        assertEquals(420000L, plan.deadline)
    }
    @Test fun normalizedCoordinatesRoundTripAndRejectCroppedFrames() {
        for ((w, h) in listOf(1080 to 2340, 2340 to 1080, 720 to 1600)) {
            val x = w / 3; val y = h * 2 / 3
            val point = LiveGeometry.point(LiveGeometry.normalize(x, w), LiveGeometry.normalize(y, h), w, h)!!
            assertEquals(x.toFloat(), point.first, 2f)
            assertEquals(y.toFloat(), point.second, 2f)
            assertTrue(LiveGeometry.matchesDisplay(w, h, w, h))
            assertFalse(LiveGeometry.matchesDisplay(w / 2, h / 2, w, h))
        }
        assertFalse(LiveUpdater.newer(100100L, 100100L))
        assertFalse(LiveUpdater.newer(100101L, 100100L))
        assertTrue(LiveUpdater.newer(100100L, 100101L))
    }
    @Test fun wakeNameRecognitionAndWhatsAppSendLabels() {
        assertEquals("dur", LivePreferences.command("JARVİS, dur", "Jarvis"))
        assertEquals("kaydır", LivePreferences.command("Jar vis kaydır", "Jarvis"))
        assertEquals("devam et", LivePreferences.command("Carvis devam et", "Jarvis"))
        assertEquals("", LivePreferences.command("Jarvis!", "Jarvis"))
        assertNull(LivePreferences.command("bugün hava nasıl", "Jarvis"))
        assertNull(LivePreferences.command("şimdi Jarvis aç", "Jarvis"))
        assertNotNull(LiveActionPolicy.approvalKind("com.whatsapp", "Send message"))
        assertNotNull(LiveActionPolicy.approvalKind("com.whatsapp.w4b", "Mesaj gönder"))
        assertNull(LiveActionPolicy.approvalKind("com.whatsapp", "Mesajı sil"))
    }
    @Test fun customWakeNameMatchesWholeWordsAndPreambles() {
        assertTrue(LivePreferences.heardName("hey Jarvis", "Jarvis"))
        assertTrue(LivePreferences.heardName("Jar vis", "Jarvis"))
        assertTrue(LivePreferences.heardName("merhaba ışık", "Işık"))
        assertFalse(LivePreferences.heardName("alın", "Ali"))
        assertFalse(LivePreferences.heardName("Jarvisli", "Jarvis"))
        assertEquals("devam et", LivePreferences.addressedCommand("hey Jarvis devam et", "Jarvis"))
        assertEquals("aç", LivePreferences.addressedCommand("şimdi Jarvis aç", "Jarvis"))
    }
    @Test fun observingActionsDoesNotInventCompletedSteps() {
        val plan = LiveTaskPlan()
        plan.start("çalış", 0L)
        plan.replace("Uygulamayı aç\nHedefi bul")
        plan.observe("tap", true, true)
        assertEquals(0, plan.index)
        assertEquals("Ekran doğrulandı", plan.lastObservation)
        assertTrue(plan.advance("Uygulama açık"))
        assertEquals(1, plan.index)
        plan.observe("read_screen", true, false)
        assertEquals("Ekran okundu", plan.lastObservation)
        assertEquals(1, plan.index)
    }
    @Test fun completedTurnsDoNotKeepDrivingTheDevice() {
        val policy = LiveTurnPolicy
        assertEquals(LiveTurnPolicy.Next.COMPLETE, policy.afterTurn(1, 1, true, false, "Ana ekrana döndüm, ne yapayım?"))
        assertEquals(LiveTurnPolicy.Next.WAIT_FOR_USER, policy.afterTurn(0, 1, true, false, "Başka ne yapayım?"))
        assertEquals(LiveTurnPolicy.Next.CONTINUE, policy.afterTurn(5, 5, true, true, "Devam ediyorum"))
        assertEquals(LiveTurnPolicy.Next.CONTINUE, policy.afterTurn(5, 5, true, false, "Bir sonraki adım"))
        assertEquals(LiveTurnPolicy.Next.CONTINUE, policy.afterTurn(0, 1, false, false, "Ekranı inceliyorum"))
        assertEquals(LiveTurnPolicy.Next.WAIT_FOR_USER, policy.afterTurn(4, 5, true, false, "Son düğmeye sen bas, talimatını bekliyorum."))
        assertEquals(LiveTurnPolicy.Next.WAIT_FOR_USER, policy.afterTurn(4, 5, true, true, "Yardımına ihtiyacım var."))
        assertEquals("home", LiveProtocol.directNavigation("Ana ekrana dönebilir misin?"))
    }
    @Test fun verifiedSingleStepAndFinalReconciliation() {
        val plan = LiveTaskPlan()
        plan.start("Ana ekrana dön", 0L)
        plan.replace("Ana ekrana dön")
        assertFalse(plan.completeGoal(""))
        assertEquals(0, plan.index)
        assertTrue(plan.completeGoal("Ana ekran görüntülendi"))
        assertEquals(1, plan.index)
        assertEquals(1, plan.steps.size)
        assertTrue(plan.completeGoal("Ana ekran hâlâ açık"))
        assertEquals(1, plan.index)
        plan.extend("Sohbeti bul\nMesajı oku")
        assertTrue(plan.recordVerifiedStep("Geri git", "Önceki ekran görüldü"))
        assertEquals(2, plan.index)
        assertEquals("Sohbeti bul", plan.steps[2])
        assertTrue(plan.completeGoal("Kalan hedef ekranda doğrulandı"))
        assertEquals(plan.steps.size, plan.index)
        assertEquals(3, plan.index)
    }
    @Test fun planCanGrowAfterCompletionAndResume() {
        val plan = LiveTaskPlan()
        plan.start("10 dk boyunca mesajlaş", 1000L)
        plan.replace("Uygulamayı aç\nSohbeti bul")
        assertTrue(plan.advance("Uygulama açık"))
        assertTrue(plan.advance("Sohbet açık"))
        plan.extend("Yeni mesajları kontrol et\nSohbeti sürdür")
        assertEquals(2, plan.index)
        assertEquals(4, plan.steps.size)
        assertTrue(plan.revise("5 dk daha devam et", 2000L))
        assertEquals(901000L, plan.deadline)
        assertEquals(899L, plan.remaining(2000L))
        plan.reopen(902000L)
        assertEquals(0L, plan.deadline)
        assertEquals(2, plan.index)
        assertTrue(LiveTaskPlan.isContinuation("kaldığın yerden devam et"))
        assertFalse(LiveTaskPlan.isTimerInstruction("2 dk uzunluğundaki videoyu bul"))
        assertTrue(LiveTaskPlan.isTimerInstruction("10 dk bunu yap"))
        assertTrue(LiveTaskPlan.isTimerInstruction("5 dakika"))
    }
    @Test fun completedHistoryDoesNotLimitPlanGrowth() {
        val plan = LiveTaskPlan()
        plan.start("çalış", 0L)
        repeat(40) { i ->
            plan.extend("Adım $i")
            assertTrue(plan.advance("Doğrulandı $i"))
        }
        plan.replace("Sonraki yeni adım")
        assertEquals(40, plan.index)
        assertEquals(41, plan.steps.size)
    }
    @Test fun directSystemNavigationNeedsNoScreenId() {
        assertEquals("home", LiveProtocol.directNavigation("Ana ekrana çık!"))
        assertEquals("back", LiveProtocol.directNavigation("Geri git"))
        assertEquals("recents", LiveProtocol.directNavigation("Son uygulamaları aç"))
        assertNull(LiveProtocol.directNavigation("Ana ekrana çık ve WhatsApp aç"))
        val declarations = LiveProtocol.setup().getJSONObject("setup").getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations")
        val nav = (0 until declarations.length()).map { declarations.getJSONObject(it) }.first { it.getString("name") == "navigate" }
        val required = nav.getJSONObject("parameters").getJSONArray("required")
        assertEquals(1, required.length())
        assertEquals("direction", required.getString(0))
    }
    @Test fun naturalIntentAndScopedStandingPermission() {
        assertTrue(LiveIntent.deviceRequest("WhatsApp'ı açabilir misin"))
        assertTrue(LiveIntent.deviceRequest("Sohbeti bulmanı istiyorum"))
        assertTrue(LiveIntent.deviceRequest("şuna da", true))
        assertFalse(LiveIntent.deviceRequest("WhatsApp nasıl açılır?"))
        assertTrue(LiveIntent.replacesGoal("Bunun yerine YouTube'u aç"))
        assertTrue(LiveActionPolicy.mayAutoApprove("Play Store uygulama yükleme/güncelleme", "Play Store'dan uygulamayı indir"))
        assertFalse(LiveActionPolicy.mayAutoApprove("Play Store uygulama yükleme/güncelleme", "10 dk zamanlayıcı kur"))
        assertTrue(LiveActionPolicy.mayAutoApprove("WhatsApp mesaj gönderme", "WhatsApp'tan kardeşime mesaj gönder"))
        assertFalse(LiveActionPolicy.mayAutoApprove("WhatsApp mesaj gönderme", "WhatsApp'ı aç ama mesaj gönderme"))
        assertFalse(LiveActionPolicy.mayAutoApprove("WhatsApp mesaj gönderme", "WhatsApp'ı aç"))
        assertFalse(LiveActionPolicy.mayAutoApprove("Fotoğraf silme", "Galeride fotoğrafları sil"))
    }
    @Test fun recoveryRejectsOnlyRepeatedUnchangedFailures() {
        val recovery = LiveRecovery()
        recovery.record("screen1:click", false)
        assertFalse(recovery.blocked("screen1:click"))
        recovery.record("screen1:click", false)
        assertTrue(recovery.blocked("screen1:click"))
        assertFalse(recovery.blocked("screen2:click"))
        recovery.record("screen1:send", false, true)
        assertTrue(recovery.blocked("screen1:send"))
        recovery.clear()
        assertFalse(recovery.blocked("screen1:click"))
        assertTrue(LiveRecovery.advice("click_node", "Hassas ekran", false).contains("güvenlik", true))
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



