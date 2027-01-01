package com.librestatic.lightforge

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Serialize choice writes with validation and staging. The saved cursor owns later batches. */
internal class CleanupActionGate(private val hasPendingRequest: () -> Boolean) {
    private val mutex = Mutex()

    suspend fun runIfIdle(action: suspend () -> Boolean): Boolean = mutex.withLock {
        !hasPendingRequest() && action()
    }
}
