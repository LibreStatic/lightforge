package com.librestatic.lightforge

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Serialize choice writes with validation and staging. The saved cursor owns later batches. */
internal class CleanupActionGate(private val hasPendingRequest: () -> Boolean) {
    private val mutex = Mutex()

    suspend fun runIfIdle(action: suspend () -> Boolean): Result<Boolean> = mutex.withLock {
        try {
            Result.success(!hasPendingRequest() && action())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }
}
