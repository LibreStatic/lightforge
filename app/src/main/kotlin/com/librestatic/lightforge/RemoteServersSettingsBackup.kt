package com.librestatic.lightforge

import android.app.Application
import android.content.Context
import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.librestatic.lightforge.core.preferences.GalleryBackupCodec
import com.librestatic.lightforge.core.remotestorage.RemoteAuthKind
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsEngine
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsHost
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsStore
import com.librestatic.lightforge.feature.remotealbums.RemoteRestoreChoices
import com.librestatic.lightforge.feature.remotealbums.RemoteRestorePlan
import com.librestatic.lightforge.feature.remotealbums.RemoteRestorePreview
import com.librestatic.lightforge.feature.remotealbums.RemoteRestorePreviewDialog
import com.librestatic.lightforge.feature.remotealbums.RemoteRestoreSummary
import com.librestatic.lightforge.feature.remotealbums.RemoteRestoreSummaryDialog
import com.librestatic.lightforge.feature.remotealbums.RemoteSecretDialog
import com.librestatic.lightforge.feature.remotealbums.RemoteServersBackup
import com.librestatic.lightforge.feature.remotealbums.R as RemoteR
import com.librestatic.lightforge.feature.remotebackup.RemoteBackupProfiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * The servers and albums as every backup of the settings holds them: the settings export, the complete backup on
 * the phone and the backup to a server. It reads what is saved and never the passwords or keys. Blocking.
 */
internal fun remoteServersSection(context: Context, maxBytes: Int = Int.MAX_VALUE): JSONObject? =
    try {
        val data = RemoteAlbumsStore(RemoteAlbumsEngine.albumsFile(context)).data.value
        RemoteServersBackup.export(data, (RemoteBackupProfiles.read(context) + data.ownConnections).distinctBy { it.id }, maxBytes)
    } catch (error: Exception) {
        // The rest of the backup is still worth making.
        Log.w("RemoteRestore", "The servers were left out of a backup: ${error.javaClass.simpleName}")
        null
    }

/** One restore of servers and albums at a time: what the file holds, and afterwards what was done. */
internal class RemoteRestoreViewModel(application: Application) : AndroidViewModel(application) {
    private val engine = (application as RemoteAlbumsHost).remoteAlbums
    private var plan: RemoteRestorePlan? = null
    private val mutablePreview = MutableStateFlow<RemoteRestorePreview?>(null)
    val preview = mutablePreview.asStateFlow()
    private val mutableSummary = MutableStateFlow<RemoteRestoreSummary?>(null)
    val summary = mutableSummary.asStateFlow()

    fun prepare(section: JSONObject) {
        viewModelScope.launch(Dispatchers.IO) {
            val read = RemoteServersBackup.read(section)
            plan = read
            mutablePreview.value = engine.restorePreview(read)
        }
    }

    fun cancel() {
        plan = null
        mutablePreview.value = null
    }

    /** [before] restores what goes with it; the servers follow only when it worked. */
    fun restore(choices: RemoteRestoreChoices, before: suspend () -> Boolean = { true }) {
        val chosen = plan ?: return
        cancel()
        viewModelScope.launch {
            try {
                if (before()) mutableSummary.value = engine.restore(chosen, choices)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("RemoteRestore", "The servers could not be restored: ${error.javaClass.simpleName}")
                mutableSummary.value = RemoteRestoreSummary(0, 0, chosen.notes)
            }
        }
    }

    fun close() {
        mutableSummary.value = null
    }
}

@Composable
private fun RemoteRestoreDialogs(model: RemoteRestoreViewModel, onCancel: () -> Unit, onRestore: (RemoteRestoreChoices) -> Unit) {
    val preview by model.preview.collectAsState()
    val summary by model.summary.collectAsState()
    preview?.let { RemoteRestorePreviewDialog(it, onRestore, onCancel) }
    summary?.let { RemoteRestoreSummaryDialog(it, model::close) }
}

/** A settings file with servers is shown before anything of it is applied. */
@Composable
internal fun SettingsImportServers(viewModel: GalleryViewModel) {
    // Its own, so that the dialogs of the other restore never show a second time over these.
    val model: RemoteRestoreViewModel = viewModel(key = "settings-import")
    val pending by viewModel.pendingSettingsImport.collectAsState()
    LaunchedEffect(pending) { pending?.remoteServers?.let(model::prepare) }
    RemoteRestoreDialogs(
        model,
        onCancel = {
            model.cancel()
            viewModel.finishSettingsImport()
        },
        onRestore = { choices ->
            val payload = pending
            viewModel.finishSettingsImport()
            model.restore(choices) { payload == null || viewModel.applySettingsImport(payload) }
        },
    )
}

/** Beside the settings of a complete backup, when it holds servers. */
@Composable
internal fun RemoteServersRestoreCard(preferences: ByteArray) {
    val model: RemoteRestoreViewModel = viewModel(key = "backup-restore")
    val section = remember(preferences) {
        runCatching { GalleryBackupCodec.parse(String(preferences, Charsets.UTF_8)).optJSONObject(GalleryBackupCodec.RemoteServersKey) }
            .getOrNull()
    } ?: return
    OutlinedCard {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(RemoteR.string.remote_restore_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(RemoteR.string.remote_restore_no_secrets), Modifier.padding(vertical = 8.dp))
            OutlinedButton(onClick = { model.prepare(section) }, modifier = Modifier.testTag("remote-restore-open")) {
                Text(stringResource(RemoteR.string.remote_restore_confirm))
            }
        }
    }
    RemoteRestoreDialogs(model, onCancel = model::cancel, onRestore = { model.restore(it) })
}

/** Asks for the password or key of [server] when none is on the device, as after a restore. */
@Composable
internal fun RemotePasswordPrompt(model: RemoteAlbumsViewModel, connections: List<RemoteProfile>, onScreen: String?) {
    var dismissed by rememberSaveable(stateSaver = listSaver({ it.toList() }, { it.toSet() })) { mutableStateOf(emptySet<String>()) }
    // Where the screen is of several servers, the one that was asked for.
    var wanted by rememberSaveable { mutableStateOf<String?>(null) }
    val requested by model.engine.secretRequested.collectAsState()
    LaunchedEffect(requested) {
        requested?.let {
            dismissed = dismissed - it
            wanted = it
            model.engine.secretRequested.value = null
        }
    }
    val server = connections.firstOrNull { it.id == (onScreen ?: wanted) } ?: return
    var missing by remember(server.id) { mutableStateOf(false) }
    LaunchedEffect(server.id) { missing = withContext(Dispatchers.IO) { model.engine.needsSecret(server.id) } }
    if (!missing || server.id in dismissed) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var key by remember(server.id) { mutableStateOf<Pair<String, ByteArray>?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            key = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = context.contentResolver
                    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null }
                    val bytes = resolver.openInputStream(uri)!!.use { input ->
                        val buffer = ByteArray(MaxKeyFileBytes + 1)
                        var length = 0
                        while (length < buffer.size) {
                            val read = input.read(buffer, length, buffer.size - length)
                            if (read < 0) break
                            length += read
                        }
                        require(length in 1..MaxKeyFileBytes)
                        buffer.copyOf(length).also { buffer.fill(0) }
                    }
                    name.orEmpty() to bytes
                }.getOrNull()
            }
        }
    }
    val needsKey = server.authKind == RemoteAuthKind.PRIVATE_KEY
    RemoteSecretDialog(
        server = server.name,
        username = server.username,
        needsKey = needsKey,
        keyName = key?.first,
        onPickKey = { pick.launch(arrayOf("*/*")) },
        onSave = { text ->
            val bytes = key?.second
            val credentials =
                if (needsKey && bytes != null) RemoteCredentials.PrivateKey(bytes, text) else RemoteCredentials.Password(text)
            missing = false
            key = null
            model.controller.saveSecret(server.id, credentials)
        },
        onDismiss = { dismissed = dismissed + server.id },
    )
}

private const val MaxKeyFileBytes = 1024 * 1024
