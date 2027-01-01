package com.librestatic.lightforge.feature.remotealbums

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * "Confirm it's you" before something of a server is deleted or moved. [locked] is the setting of the app. Whoever
 * shows the screens answers [request] with the same question as for the photos of the device.
 */
class RemoteDestructiveLock(private val locked: suspend () -> Boolean) {
    /** Nothing is deleted or moved without one, and they only come from here. */
    class Pass internal constructor()

    class Request internal constructor() {
        internal val answer = CompletableDeferred<Boolean>()

        fun passed() {
            answer.complete(true)
        }

        fun refused() {
            answer.complete(false)
        }
    }

    private val one = Mutex()
    private val mutableRequest = MutableStateFlow<Request?>(null)

    /** Not null while the person has to confirm. */
    val request: StateFlow<Request?> = mutableRequest.asStateFlow()

    /** Null when the person did not confirm. */
    suspend fun pass(): Pass? =
        one.withLock {
            if (!locked()) return Pass()
            val asked = Request()
            mutableRequest.value = asked
            try {
                if (asked.answer.await()) Pass() else null
            } finally {
                mutableRequest.value = null
            }
        }
}
