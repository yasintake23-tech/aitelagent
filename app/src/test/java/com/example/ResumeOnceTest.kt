package com.example

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ResumeOnceTest {
    private class Host : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }

    private val host = Host()

    @Test fun grantBeforeResumeStartsOnlyOnce() {
        val life = host.lifecycle
        life.currentState = Lifecycle.State.STARTED
        var calls = 0
        life.runOnceOnResume { calls++ }
        assertEquals(0, calls)
        life.currentState = Lifecycle.State.RESUMED
        assertEquals(1, calls)
        life.currentState = Lifecycle.State.STARTED
        life.currentState = Lifecycle.State.RESUMED
        assertEquals(1, calls)
    }

    @Test fun grantAfterResumeStartsImmediately() {
        val life = host.lifecycle
        life.currentState = Lifecycle.State.RESUMED
        var calls = 0
        life.runOnceOnResume { calls++ }
        assertEquals(1, calls)
    }

    @Test fun destroyedHostDropsGrant() {
        val life = host.lifecycle
        life.currentState = Lifecycle.State.STARTED
        var calls = 0
        life.runOnceOnResume { calls++ }
        life.currentState = Lifecycle.State.DESTROYED
        assertEquals(0, calls)
    }
}
