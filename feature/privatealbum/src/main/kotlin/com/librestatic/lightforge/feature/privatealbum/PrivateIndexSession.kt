package com.librestatic.lightforge.feature.privatealbum

import android.content.Context
import com.librestatic.lightforge.core.security.PrivateAlbumCrypto
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal interface PrivateDatabaseAccess {
    val epoch: Long
    suspend fun <T> withDatabase(expectedEpoch: Long? = null, write: Boolean = false, block: suspend (PrivateAlbumDatabase) -> T): T
    fun <T> observe(block: (PrivateAlbumDatabase) -> Flow<T>): Flow<T>
}

internal class PrivateIndexSession(private val context: Context, val databaseName: String = PrivateAlbumDatabase.DatabaseName) : PrivateDatabaseAccess {
    // Independent from composition scope: disposal still completes close and password zeroing.
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private class OpenIndex(val database: PrivateAlbumDatabase) : AutoCloseable { override fun close() = database.close() }
    private val lease = RevocablePrivateResource<OpenIndex>(cleanupScope, authenticationFailure = PrivateAlbumCrypto::requiresAuthentication)
    val state = lease.state
    override val epoch get() = lease.epoch
    private val mutableOpening = MutableStateFlow(false)
    /** True while [open] works, which can take a moment. */
    val opening: StateFlow<Boolean> = mutableOpening.asStateFlow()
    suspend fun open() {
        val expected = lease.epoch
        mutableOpening.value = true
        try { withContext(Dispatchers.IO) { lease.open(expected) {
            restoreIfRequested()
            val db = PrivateAlbumDatabase.open(context, databaseName)
            try {
                db.openHelper.writableDatabase
                PrivateMasterKeyProtection(context, db).restorePreviousKeyIfNewOneIsLost()
                val repository = PrivateAlbumRepository(context, db)
                // An index protected by the album key was just opened with it: that already proves the key works.
                if (repository.isSetup() && PrivateIndexKey(context, databaseName).authenticatedAlias() != db.metadataDao().get()?.keyAlias)
                    repository.requireMasterKey()
                OpenIndex(db)
            }
            catch (failure: Throwable) { db.close(); throw failure }
        } }
        } catch (failure: Throwable) {
            mutablePending.value = attempt.get() != null
            throw failure
        } finally { mutableOpening.value = false }
    }
    private val attempt = java.util.concurrent.atomic.AtomicReference<PrivateRecoveryAttempt?>()
    private val mutableRecovering = MutableStateFlow(false)
    /** True while the recovery code is opening the album, which takes a while when it is large. */
    val recovering: StateFlow<Boolean> = mutableRecovering.asStateFlow()
    private val mutablePending = MutableStateFlow(false)
    /** True from the moment a code is given, unless it turns out not to open the album. */
    val recoveryPending: StateFlow<Boolean> = mutablePending.asStateFlow()
    private val recoveryFailure = java.util.concurrent.atomic.AtomicReference<Exception?>()
    fun takeRecoveryFailure(): Exception? = recoveryFailure.getAndSet(null)

    /** The next [open] uses the code first, once the person has confirmed with the new screen lock. */
    fun requestRecovery(code: com.librestatic.lightforge.core.security.PrivateRecoveryCode) {
        recoveryFailure.set(null)
        attempt.getAndSet(PrivateRecoveryAttempt(code))?.let(::abandon)
        mutablePending.value = true
    }

    private fun dropAttempt() {
        attempt.getAndSet(null)?.let(::abandon)
        mutablePending.value = false
    }

    private suspend fun restoreIfRequested() {
        // Nobody may have been there to hear about an earlier failure.
        recoveryFailure.set(null)
        // After a success it stays set until the next opening, so the screen that asks for a code does not
        // return for a moment while the album loads.
        val current = attempt.get() ?: run { mutablePending.value = false; return }
        mutableRecovering.value = true
        try {
            // The code only replaces a key that is proven gone.
            check(PrivateAlbumStartOver(context, databaseName).assess() == PrivateAlbumLoss.Recoverable) { "The private album is not lost" }
            PrivateAlbumRecovery(context, databaseName).restore(current)
            attempt.compareAndSet(current, null)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            recoveryFailure.set(failure)
            // An expired confirmation keeps the progress; anything else starts from the beginning.
            if (!PrivateAlbumCrypto.requiresAuthentication(failure) && attempt.compareAndSet(current, null)) {
                abandon(current)
            }
            throw failure
        } finally { mutableRecovering.value = false }
    }

    private fun abandon(old: PrivateRecoveryAttempt) {
        old.targetAlias?.let { alias -> runCatching { PrivateAlbumCrypto.retireMasterKey(alias) } }
    }

    suspend fun assessLoss(): PrivateAlbumLoss = withContext(Dispatchers.IO) { PrivateAlbumStartOver(context, databaseName).assess() }
    suspend fun startOver(confirmed: Boolean) {
        lease.revoke()
        withContext(NonCancellable + Dispatchers.IO) {
            lease.whileClosed {
                PrivateAlbumStartOver(context, databaseName).run(confirmed)
                // A code given for the deleted album must not be tried on the new one.
                dropAttempt()
                recoveryFailure.set(null)
            }
        }
    }
    fun registerReader(expected: Long, invalidated: () -> Unit) = lease.registerReader(expected, invalidated)
    fun invalidateReaders() = lease.invalidateReaders()
    fun revoke() = lease.revoke()
    fun dispose() {
        lease.dispose()
        // A restore that is publishing its new key ends first; that key is then no longer the attempt's.
        cleanupScope.launch { lease.whileClosed { dropAttempt() } }
    }
    suspend fun closeRevoked() = lease.closeRevoked()
    override suspend fun <T> withDatabase(expectedEpoch: Long?, write: Boolean, block: suspend (PrivateAlbumDatabase) -> T): T {
        // Capture admission before dispatch: queued calls cannot adopt a later authentication.
        val expected = expectedEpoch ?: lease.epoch
        return withContext(Dispatchers.IO) { lease.use(expected, write) { block(it.database) } }
    }
    override fun <T> observe(block: (PrivateAlbumDatabase) -> Flow<T>): Flow<T> = lease.observe { block(it.database).first() }
}
