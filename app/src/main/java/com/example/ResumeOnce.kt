package com.example

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/** A projection grant is single-use. Remove the observer before dispatching it. */
internal fun Lifecycle.runOnceOnResume(action: () -> Unit) {
    if (currentState == Lifecycle.State.DESTROYED) return
    if (currentState.isAtLeast(Lifecycle.State.RESUMED)) {
        action()
        return
    }
    lateinit var observer: LifecycleEventObserver
    observer = LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_RESUME || event == Lifecycle.Event.ON_DESTROY) {
            removeObserver(observer)
            if (event == Lifecycle.Event.ON_RESUME) action()
        }
    }
    addObserver(observer)
}
