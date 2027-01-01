package com.librestatic.lightforge.feature.viewer

import android.net.Uri
import java.io.IOException
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable
internal fun RepairPrompt(failed: Boolean, retry: (() -> Unit)? = null, choose: () -> Unit) {
    Surface(
        Modifier.padding(24.dp).widthIn(max = 400.dp),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(R.string.repair_title), Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
            )
            Text(stringResource(when {
                retry != null -> R.string.repair_connection
                failed -> R.string.repair_failed
                else -> R.string.repair_hint
            }), textAlign = TextAlign.Center)
            if (retry != null) Button(retry) { Text(stringResource(R.string.repair_retry)) }
            Button(onClick = choose) { Text(stringResource(R.string.repair_choose)) }
        }
    }
}

typealias RepairPicker = @Composable (Uri, (Uri) -> Unit, () -> Unit) -> Unit

/** Remembers that a read from the server failed, so that playback does not blame the other recording for it. */
private class WatchedRepair(private val source: Mp4Repair.Source) : Mp4Repair.Source {
    @Volatile var connectionLost = false
        private set

    override fun size() = source.size()
    override fun videoOnly() = source.videoOnly()
    override fun read(position: Long, dest: ByteArray, offset: Int, length: Int) {
        try {
            source.read(position, dest, offset, length)
        } catch (e: RepairConnectionError) {
            connectionLost = true
            throw e
        }
    }
}

internal class RepairActions(
    val failure: (@Composable () -> Unit)?,
    val active: Boolean,
    val status: (@Composable () -> Unit)?,
)

internal val LocalRepairActions = staticCompositionLocalOf<RepairActions?> { null }

/** Keep the inputs alive across player rebuilds and while the viewer controls are hidden. */
@Composable
fun RepairVideoHost(
    controller: VideoViewerController?,
    picker: RepairPicker,
    content: @Composable () -> Unit,
) {
    val actions = if (controller == null) null else key(controller) {
        rememberRepairActions(controller, picker)
    }
    CompositionLocalProvider(LocalRepairActions provides actions, content = content)
}

@Composable
private fun rememberRepairActions(controller: VideoViewerController, picker: RepairPicker): RepairActions {
    val context = LocalContext.current.applicationContext
    val state by controller.state.collectAsState()
    val failure = state as? VideoViewerState.Failure
    var candidate by remember { mutableStateOf<Uri?>(null) }
    var picking by remember { mutableStateOf(false) }
    var reference by remember { mutableStateOf<Uri?>(null) }
    var failed by remember { mutableStateOf(false) }
    var repaired by remember { mutableStateOf<WatchedRepair?>(null) }
    var resumeAt by remember { mutableStateOf(0L) }
    var saving by remember { mutableStateOf(false) }
    var saveJob by remember { mutableStateOf<Job?>(null) }
    var saved by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<Int?>(null) }
    var retryUri by remember { mutableStateOf<Uri?>(null) }
    var reviewing by remember(repaired) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(failure, repaired) {
        val uri = failure?.uri ?: return@LaunchedEffect
        repaired?.let { playing ->
            // Media3 numbers 3000 to 4999 are format and decoding errors: only those can mean a wrong recording.
            if (playing.connectionLost && failure.errorCode !in 3000..4999) {
                resumeAt = controller.currentPositionMillis()
                retryUri = reference
            } else failed = true
            reference = null
            repaired = null
        }
        if (uri != candidate) {
            candidate = withContext(Dispatchers.IO) {
                try {
                    RepairInput(context, uri) { ensureActive() }.use { if (AssistedMp4.candidate(it)) uri else null }
                } catch (e: Exception) {
                    ensureActive()
                    android.util.Log.w("VideoRepair", "Cannot inspect video", e)
                    null
                }
            }
        }
    }
    val original = candidate
    val other = reference
    if (original != null && picking) picker(original, {
        picking = false
        retryUri = null
        failed = it == original
        resumeAt = 0
        if (!failed) reference = it
    }, { picking = false })
    if (original != null && other != null) LaunchedEffect(original, other) {
        try {
            withContext(Dispatchers.IO) {
                RepairInput(context, original) { ensureActive() }.use { damaged ->
                    RepairInput(context, other) { ensureActive() }.use { good ->
                        val result = WatchedRepair(AssistedMp4.repair(damaged, good))
                        withContext(Dispatchers.Main) {
                            if (!controller.playRepair(original, RepairPlayback(result, damaged.serverReads))) throw IOException()
                            if (resumeAt > 0) controller.seekTo(resumeAt)
                            resumeAt = 0
                            repaired = result
                            saved = false
                            saveError = null
                        }
                        awaitCancellation()
                    }
                }
            }
        } catch (e: Exception) {
            ensureActive()
            android.util.Log.w("VideoRepair", "Cannot rebuild video", e)
            if (e is RepairConnectionError) retryUri = other else failed = true
            reference = null
        }
    }
    val source = repaired
    val showPrompt = failure != null && failure.uri == original
    val prompt: @Composable () -> Unit = {
        if (reference == null) RepairPrompt(failed, retryUri?.let { uri ->
            { retryUri = null; reference = uri }
        }) { picking = true }
        else Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Text(stringResource(R.string.repair_working), Modifier.padding(16.dp))
                TextButton({ reference = null }) { Text(stringResource(android.R.string.cancel)) }
            }
        }
    }
    val change: () -> Unit = {
        controller.leaveRepair()
        failed = false
        resumeAt = 0
        reference = null
        repaired = null
        picking = true
    }
    val save: () -> Unit = {
        reviewing = false
        if (source != null && !saving && !saved) {
            saving = true
            saveError = null
            controller.pause()
            saveJob = scope.launch {
                try {
                    saveRepair(context, source)
                    saved = true
                } catch (e: Exception) {
                    ensureActive()
                    android.util.Log.w("VideoRepair", "Cannot save copy", e)
                    saveError = when (e) {
                        is RepairSpaceError -> R.string.repair_space
                        is RepairConnectionError -> R.string.repair_connection
                        else -> R.string.repair_save_failed
                    }
                } finally {
                    saving = false
                }
            }
        }
    }
    if (source != null && reviewing) RepairReview(source, { reviewing = false }, change, save)
    if (saving) AlertDialog(
        onDismissRequest = {},
        text = { Text(stringResource(R.string.repair_saving)) },
        confirmButton = {
            TextButton({ saveJob?.cancel() }) { Text(stringResource(android.R.string.cancel)) }
        },
        icon = { CircularProgressIndicator() },
    )
    val status: @Composable () -> Unit = {
        RepairStatus(saving, saved, saveError, source?.videoOnly() == true, change) {
            controller.pause()
            reviewing = true
        }
    }
    return RepairActions(
        failure = if (showPrompt) prompt else null,
        active = source != null,
        status = if (source != null && (state as? VideoViewerState.Ready)?.firstFrameRendered == true) status else null,
    )
}

@Composable
internal fun RepairStatus(
    saving: Boolean,
    saved: Boolean,
    error: Int?,
    silent: Boolean = false,
    change: () -> Unit = {},
    save: () -> Unit,
) {
    Surface(
        Modifier.padding(horizontal = 16.dp).widthIn(max = 480.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        FlowRow(
            Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringResource(when {
                        saved -> R.string.repair_saved
                        error != null -> error
                        silent -> R.string.repair_silent
                        else -> R.string.repair_temporary
                    }),
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center,
                )
                if (!saving && !saved && silent) {
                    TextButton(change, colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current)) {
                        Text(stringResource(R.string.repair_change))
                    }
                }
            }
            if (saving) CircularProgressIndicator(Modifier.size(24.dp), color = LocalContentColor.current)
            else if (!saved) Button(save) { Text(stringResource(if (silent) R.string.repair_review else R.string.repair_save)) }
        }
    }
}
