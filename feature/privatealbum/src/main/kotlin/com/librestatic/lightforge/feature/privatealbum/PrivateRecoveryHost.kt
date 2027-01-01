package com.librestatic.lightforge.feature.privatealbum

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.PersistableBundle
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.librestatic.lightforge.core.security.PrivateAlbumCrypto
import com.librestatic.lightforge.core.security.PrivateRecoveryCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A code together with the name of the album it opens; never one without the other. */
internal data class PrivatePreparedCode(val code: PrivateRecoveryCode, val recoveryId: String)

/** What the recovery dialogs show. It is only in memory, and outlives the screen but not the repository. */
@Stable
internal class PrivateRecoveryState {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var saving by mutableStateOf(false)
    var opening by mutableStateOf(false)
    var saved by mutableStateOf(false)
    /** The places that have the code. Can be empty while [saved] is true, when an older version saved it. */
    var places by mutableStateOf(emptySet<PrivateRecoveryPlace>())
    /** The place the code is on its way to. */
    var savingTo by mutableStateOf<PrivateRecoveryPlace?>(null)
    var searching by mutableStateOf(false)
    /** The password manager never says how long it takes, so closing the dialog stops waiting for it. */
    var waiting: kotlinx.coroutines.Job? = null
    /** False until the stored answer is known, so the reminder never flashes. */
    var remind by mutableStateOf(false)
    var prepared by mutableStateOf<PrivatePreparedCode?>(null)
    var failed by mutableStateOf(false)
    var message by mutableStateOf<Int?>(null)
    var typing by mutableStateOf(false)
    var text by mutableStateOf("")
    /** A code was read and the screen should ask for the screen lock as soon as it can. */
    var unlockRequested by mutableStateOf(false)

    fun close() {
        saving = false; opening = false; prepared = null; message = null; failed = false; typing = false; text = ""
    }

    fun stopWaiting() { waiting?.cancel(); waiting = null }

    /** Nothing of a deleted album may be offered for the next one. */
    fun reset() { stopWaiting(); close(); saved = false; places = emptySet(); remind = false; unlockRequested = false }
}

private const val MaxNoteBytes = 64 * 1024

/**
 * Keep it composed while the album is on screen: the system file and password screens can lock the
 * album, and their answers must still arrive.
 */
@Composable
internal fun PrivateRecoveryHost(
    state: PrivateRecoveryState,
    repository: PrivateAlbumRepository,
    ready: Boolean,
    lost: Boolean,
    onUnlock: (onSuccess: () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val unlock by rememberUpdatedState(onUnlock)
    val note = stringResource(R.string.private_recovery_note)
    val fileName = stringResource(R.string.private_recovery_file_name)

    LaunchedEffect(repository, ready) {
        if (!ready) return@LaunchedEffect
        val places = attempt { repository.recoveryPlaces() }
        state.saved = places != null
        state.places = places.orEmpty()
        state.remind = attempt { repository.needsRecoveryReminder() } ?: false
    }
    LaunchedEffect(state.unlockRequested) {
        if (state.unlockRequested) { state.unlockRequested = false; unlock {} }
    }

    // The code only leaves memory when the dialog closes, because the file is written after it hides.
    LaunchedEffect(repository, state.saving, ready, state.failed) {
        if (!state.saving || !ready || state.failed || state.prepared != null) return@LaunchedEffect
        try {
            val code = repository.recoveryCode()
            state.prepared = PrivatePreparedCode(code, repository.recoveryId())
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            android.util.Log.w("PrivateAlbum", "The recovery code was not prepared: ${failure.javaClass.simpleName}")
            state.message = if (PrivateAlbumCrypto.requiresAuthentication(failure)) R.string.private_recovery_confirm_again
                else R.string.private_recovery_prepare_failed
            state.failed = true
        }
    }

    suspend fun markSaved(kept: PrivatePreparedCode, place: PrivateRecoveryPlace): Boolean {
        val current = attempt { repository.markRecoverySaved(kept.recoveryId, place) } ?: false
        if (current) { state.saved = true; state.places += place; state.remind = false; state.message = null }
        return current
    }

    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val current = state.prepared
        if (uri != null) state.scope.launch {
            state.savingTo = PrivateRecoveryPlace.File
            val written = withContext(Dispatchers.IO) {
                val complete = current != null && runCatching { writeNote(context, uri, note.format(current.code.text), current.code) }.getOrDefault(false)
                // Never leave half a file that looks like a kept code.
                if (!complete) runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                complete
            }
            val kept = written && current != null && markSaved(current, PrivateRecoveryPlace.File)
            state.savingTo = null
            if (!kept) state.message = R.string.private_recovery_file_failed
            Toast.makeText(context, if (kept) R.string.private_recovery_saved else R.string.private_recovery_file_failed, Toast.LENGTH_LONG).show()
        }
    }

    fun open(found: PrivateRecoveryCode?) {
        if (found == null) { state.message = R.string.private_recovery_unreadable; return }
        repository.requestRecovery(found)
        state.close()
        state.unlockRequested = true
    }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) state.scope.launch {
            open(withContext(Dispatchers.IO) { runCatching { readNote(context, uri) }.getOrNull() }?.let(PrivateRecoveryCode::find))
        }
    }
    fun withManager(working: (Boolean) -> Unit, block: suspend (Activity) -> Unit) {
        if (state.waiting?.isActive == true || state.savingTo != null) return
        working(true)
        state.message = null
        // Not started until it is stored: an answer that arrives at once must find itself there.
        val job = state.scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try { block(requireNotNull(activity)) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                android.util.Log.w("PrivateAlbum", "The password manager did not answer: ${failure.javaClass.simpleName}")
                state.message = R.string.private_recovery_manager_failed
            } finally { working(false) }
        }
        state.waiting = job
        job.start()
    }
    fun close() { state.stopWaiting(); state.close() }

    if (state.saving && ready) PrivateRecoverySaveDialog(
        code = state.prepared?.code?.text,
        saved = state.saved,
        places = state.places,
        savingTo = state.savingTo,
        message = state.message?.let { stringResource(it) },
        onSaveToManager = {
            state.prepared?.let { current ->
                withManager({ state.savingTo = if (it) PrivateRecoveryPlace.Manager else null }) {
                    // A manager that already has this code answers without showing anything.
                    if (PrivateRecoveryManager.save(it, current.code, current.recoveryId) == PrivateRecoveryManager.Saved.Done &&
                        !markSaved(current, PrivateRecoveryPlace.Manager)
                    ) state.message = R.string.private_recovery_manager_failed
                }
            }
        },
        onSaveToFile = {
            state.message = null
            runCatching { create.launch(fileName) }.onFailure { state.message = R.string.private_recovery_file_failed }
        },
        onCopy = { state.prepared?.let { copy(context, it.code.text) } },
        onRetry = if (state.failed) ({
            val retry = { state.message = null; state.failed = false }
            // Trying before the person confirms would only fail again.
            if (state.message == R.string.private_recovery_confirm_again) unlock(retry) else retry()
        }) else null,
        onClose = ::close,
    )
    if (state.opening && lost) PrivateRecoveryOpenDialog(
        message = state.message?.let { stringResource(it) },
        typing = state.typing,
        text = state.text,
        onTyping = { state.typing = it; state.text = ""; state.message = null },
        onText = { state.text = it },
        onFindInManager = {
            withManager({ state.searching = it }) {
                when (val found = PrivateRecoveryManager.find(it, repository.recoveryId())) {
                    is PrivateRecoveryManager.Found.Code -> open(found.code)
                    PrivateRecoveryManager.Found.Unreadable -> open(null)
                    PrivateRecoveryManager.Found.Nothing -> state.message = R.string.private_recovery_not_found
                    PrivateRecoveryManager.Found.Cancelled -> Unit
                }
            }
        },
        onChooseFile = {
            state.message = null
            runCatching { choose.launch(arrayOf("text/plain", "*/*")) }.onFailure { state.message = R.string.private_recovery_file_failed }
        },
        onCode = { open(PrivateRecoveryCode.find(it)) },
        searching = state.searching,
        onClose = ::close,
    )
}

private suspend fun <T> attempt(block: suspend () -> T): T? = try { block() }
catch (cancelled: CancellationException) { throw cancelled }
catch (failure: Exception) {
    android.util.Log.w("PrivateAlbum", "The recovery status is unavailable: ${failure.javaClass.simpleName}")
    null
}

private fun writeNote(context: Context, uri: Uri, text: String, code: PrivateRecoveryCode): Boolean {
    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(text.toByteArray(Charsets.UTF_8)) }
    return PrivateRecoveryCode.find(readNote(context, uri))?.text == code.text
}

private fun readNote(context: Context, uri: Uri): String =
    requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
        val bytes = ByteArray(MaxNoteBytes)
        var size = 0
        while (size < bytes.size) {
            val count = input.read(bytes, size, bytes.size - size)
            if (count < 0) break
            size += count
        }
        String(bytes, 0, size, Charsets.UTF_8)
    }

private fun copy(context: Context, text: String) {
    val clip = ClipData.newPlainText("", text)
    // Keeps the code out of the clipboard preview on Android 13 and later.
    clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}
