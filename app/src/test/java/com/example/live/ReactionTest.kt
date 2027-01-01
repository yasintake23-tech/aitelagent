package com.example.live

import org.junit.Assert.assertEquals
import org.junit.Test

class ReactionTest {
    private val base = LiveUiState(active=true, connected=true, mic=true, phase="Dinliyor")

    @Test fun failuresEscalateAndRecover() {
        val work = base.copy(phase="Uyguluyor")
        assertEquals(Reaction.WORK, reaction(work))
        assertEquals(Reaction.STRAIN, reaction(work.copy(failedAttempts=1)))
        assertEquals(Reaction.CONFUSED, reaction(work.copy(failedAttempts=2)))
        assertEquals(Reaction.ANGRY, reaction(work.copy(failedAttempts=3)))
        assertEquals(Reaction.WIN, reaction(base.copy(status="Görev tamamlandı", failedAttempts=3)))
    }

    @Test fun userAndConnectionTakePriority() {
        val focused = base.copy(userFocus=true, failedAttempts=3)
        assertEquals(Reaction.LISTEN, reaction(focused))
        assertEquals(Reaction.WAIT, reaction(focused.copy(approval="Onay")))
        assertEquals(Reaction.OFFLINE, reaction(focused.copy(connected=false)))
    }

    @Test fun phasesRespectMicrophoneAndSpeech() {
        assertEquals(Reaction.QUIET, reaction(base.copy(mic=false)))
        assertEquals(Reaction.THINK, reaction(base.copy(phase="Düşünüyor")))
        assertEquals(Reaction.TALK, reaction(base.copy(phase="Konuşuyor",mic=false)))
    }

    @Test fun silentAndPushToTalkBehaveAsExpected() {
        val silent = base.copy(silentMode=true, mic=false, speaker=false, phase="Sessiz")
        assertEquals(Reaction.QUIET, reaction(silent))
        assertEquals(Reaction.LISTEN, reaction(silent.copy(pushToTalk=true, mic=true, failedAttempts=2)))
        assertEquals(Reaction.OFFLINE, reaction(silent.copy(connected=false, pushToTalk=true)))
    }
}
