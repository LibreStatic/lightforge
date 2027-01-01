package com.librestatic.lightforge.feature.collections

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.shape.CircleShape
import com.librestatic.lightforge.core.designsystem.BrokenMediaIcon
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryInlineEmpty
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryLoadErrorState
import com.librestatic.lightforge.core.designsystem.GalleryIconUser
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import com.librestatic.lightforge.core.designsystem.GalleryIndeterminateProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryProgressSlot

enum class MomentParticipantsMode { Automatic, Manual }

/** IDs and names come from current visible local identities, never from this editor. */
data class MomentParticipantsSnapshot(
    val momentId: String,
    val revision: Long,
    val mode: MomentParticipantsMode,
    val selectedIds: Set<String>,
    val people: List<PersonCardUi>,
    val automaticIds: Set<String>,
    val coverGenerations: Map<String, Long> = emptyMap(),
)

data class MomentParticipantsApplyRequest(
    val momentId: String,
    val expectedRevision: Long,
    val mode: MomentParticipantsMode,
    val selectedIds: Set<String>,
)

/** Root must CAS revision and revalidate every ID in the same transaction as the write. */
enum class MomentParticipantsApplyResult { Saved, Conflict, Unavailable, Failed }

internal data class MomentParticipantsDraft(
    val momentId: String,
    val revision: Long,
    val mode: MomentParticipantsMode,
    val selectedIds: Set<String>,
    val reviewRequired: Boolean = false,
) {
    fun reconcile(snapshot: MomentParticipantsSnapshot): MomentParticipantsDraft {
        if (momentId != snapshot.momentId) return from(snapshot)
        val available = snapshot.people.map { it.clusterId }.toSet()
        val changed = revision != snapshot.revision || !available.containsAll(selectedIds) ||
            (mode == MomentParticipantsMode.Automatic && selectedIds != snapshot.automaticIds)
        return if (changed && !reviewRequired) copy(reviewRequired = true) else this
    }

    fun toggle(id: String, snapshot: MomentParticipantsSnapshot): MomentParticipantsDraft {
        if (mode != MomentParticipantsMode.Manual || snapshot.people.none { it.clusterId == id }) return this
        return copy(selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id)
    }

    fun chooseMode(next: MomentParticipantsMode, snapshot: MomentParticipantsSnapshot) = copy(
        mode = next,
        selectedIds = if (next == MomentParticipantsMode.Automatic) snapshot.automaticIds.toSet() else selectedIds,
    )

    fun request(snapshot: MomentParticipantsSnapshot): MomentParticipantsApplyRequest? {
        val current = reconcile(snapshot)
        if (current.reviewRequired || momentId != snapshot.momentId) return null
        return MomentParticipantsApplyRequest(momentId, revision, mode,
            if (mode == MomentParticipantsMode.Manual) selectedIds.toSet() else emptySet())
    }

    companion object {
        fun from(snapshot: MomentParticipantsSnapshot): MomentParticipantsDraft = MomentParticipantsDraft(
            snapshot.momentId, snapshot.revision, snapshot.mode,
            (if (snapshot.mode == MomentParticipantsMode.Manual) snapshot.selectedIds else snapshot.automaticIds).toSet(),
        ).reconcile(snapshot)

        /** Only an explicit Review action may discard unavailable IDs from this local draft. */
        fun reviewed(snapshot: MomentParticipantsSnapshot): MomentParticipantsDraft {
            val available = snapshot.people.map { it.clusterId }.toSet()
            return from(snapshot).copy(selectedIds =
                (if (snapshot.mode == MomentParticipantsMode.Manual) snapshot.selectedIds else snapshot.automaticIds).intersect(available),
                reviewRequired = false)
        }

        val Saver = listSaver<MomentParticipantsDraft, Any>(
            save = { listOf(it.momentId, it.revision, it.mode.name, it.reviewRequired) + it.selectedIds.sorted() },
            restore = { MomentParticipantsDraft(it[0] as String, it[1] as Long,
                MomentParticipantsMode.valueOf(it[2] as String), it.drop(4).map { value -> value as String }.toSet(), it[3] as Boolean) },
        )
    }
}

/** Choosing the people of a memory over its editor. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun MomentParticipantsSheet(
    snapshot: MomentParticipantsSnapshot?,
    onClose: () -> Unit,
    onApply: suspend (MomentParticipantsApplyRequest) -> MomentParticipantsApplyResult,
    onReload: () -> Unit,
    loadFailed: Boolean = false,
    thumbnailLoader: ThumbnailLoader? = null,
) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.semantics { testTagsAsResourceId = true },
    ) {
        MomentParticipantsContent(snapshot, onBack = onClose, onApply = onApply, onApplied = onClose, onReload = onReload,
            loadFailed = loadFailed, thumbnailLoader = thumbnailLoader)
    }
}

/** Local draft only. Cancel performs no write; explicit empty Manual never means Automatic. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun MomentParticipantsContent(
    snapshot: MomentParticipantsSnapshot?,
    onBack: () -> Unit,
    onApply: suspend (MomentParticipantsApplyRequest) -> MomentParticipantsApplyResult,
    onApplied: () -> Unit,
    onReload: () -> Unit,
    loadFailed: Boolean = false,
    thumbnailLoader: ThumbnailLoader? = null,
    modifier: Modifier = Modifier,
) {
    if (snapshot == null) {
        Column(modifier.fillMaxSize()) {
            MemorySheetHeader(stringResource(R.string.moment_participants_title), stringResource(R.string.moment_participants_local_only),
                onBack, closeTag = "moment-participants-cancel")
            if (loadFailed) {
                GalleryLoadErrorState(onReload, Modifier.weight(1f).fillMaxWidth(),
                    body = stringResource(R.string.moment_participants_error))
            } else GalleryIndeterminateProgressIndicator(Modifier.padding(16.dp))
        }
        BackHandler(onBack = onBack)
        return
    }
    var draft by rememberSaveable(snapshot.momentId, stateSaver = MomentParticipantsDraft.Saver) { mutableStateOf(MomentParticipantsDraft.from(snapshot)) }
    var query by rememberSaveable(snapshot.momentId) { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<MomentParticipantsApplyResult?>(null) }
    val scope = rememberCoroutineScope()
    val current = draft.reconcile(snapshot)
    LaunchedEffect(snapshot) { draft = draft.reconcile(snapshot) }
    fun cancel() { if (!saving) onBack() }
    BackHandler { cancel() }
    val conflict = current.reviewRequired || result == MomentParticipantsApplyResult.Conflict || result == MomentParticipantsApplyResult.Unavailable
    val request = current.request(snapshot).takeUnless { conflict }
    Box(modifier.fillMaxSize().testTag("moment-participants-screen").semantics { testTagsAsResourceId = true }) {
        Column(Modifier.fillMaxSize()) {
            MemorySheetHeader(stringResource(R.string.moment_participants_title), stringResource(R.string.moment_participants_local_only),
                ::cancel, closeTag = "moment-participants-cancel", closeEnabled = !saving)
            LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("moment-participants-list"),
                contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    val modes = MomentParticipantsMode.entries
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        modes.forEachIndexed { index, mode ->
                            SegmentedButton(current.mode == mode, onClick = { draft = current.chooseMode(mode, snapshot) },
                                shape = SegmentedButtonDefaults.itemShape(index, modes.size), enabled = !saving, icon = {},
                                modifier = Modifier.testTag(if (mode == MomentParticipantsMode.Automatic) "moment-participants-auto" else "moment-participants-manual")) {
                                Text(stringResource(if (mode == MomentParticipantsMode.Automatic) R.string.moment_participants_automatic
                                    else R.string.moment_participants_manual), maxLines = 1)
                            }
                        }
                    }
                    Text(stringResource(if (current.mode == MomentParticipantsMode.Automatic) R.string.moment_participants_automatic_hint
                        else R.string.moment_participants_manual_hint), Modifier.padding(top = 12.dp),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (conflict) item {
                    Surface(color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
                        Column(Modifier.padding(12.dp)) {
                            Text(stringResource(if (result == MomentParticipantsApplyResult.Unavailable) R.string.moment_participants_unavailable else R.string.moment_participants_changed), Modifier.testTag("moment-participants-changed"))
                            TextButton(onClick = { draft = MomentParticipantsDraft.reviewed(snapshot); result = null; onReload() }, enabled = !saving,
                                colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current), modifier = Modifier.testTag("moment-participants-review")) {
                                Text(stringResource(R.string.moment_participants_review))
                            }
                        }
                    }
                }
                if (result == MomentParticipantsApplyResult.Failed || loadFailed) item {
                    Text(stringResource(R.string.moment_participants_error), Modifier.testTag("moment-participants-error"))
                    if (loadFailed) TextButton(onClick = onReload, enabled = !saving) { Text(stringResource(R.string.moment_participants_retry)) }
                }
                if (snapshot.people.isNotEmpty()) item {
                    OutlinedTextField(query, { query = it }, placeholder = { Text(stringResource(R.string.moment_participants_search)) },
                        leadingIcon = { Icon(GalleryIcons.Search, contentDescription = null) }, shape = CircleShape,
                        singleLine = true, modifier = Modifier.fillMaxWidth().testTag("moment-participants-search"))
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(pluralStringResource(R.plurals.moment_participants_count, current.selectedIds.size, current.selectedIds.size),
                            Modifier.weight(1f).testTag("moment-participants-count"), style = MaterialTheme.typography.titleSmall)
                        if (current.mode == MomentParticipantsMode.Manual && current.selectedIds.isNotEmpty())
                            TextButton(onClick = { draft = current.copy(selectedIds = emptySet()) }, enabled = !saving,
                                modifier = Modifier.testTag("moment-participants-clear")) { Text(stringResource(R.string.moment_participants_clear)) }
                    }
                }
                val rows = snapshot.people.withIndex().filter { (_, person) ->
                    (query.isBlank() || person.displayName.orEmpty().contains(query.trim(), ignoreCase = true)) &&
                        (current.mode == MomentParticipantsMode.Manual || person.clusterId in snapshot.automaticIds)
                }
                if (rows.isEmpty()) item {
                    if (query.isNotBlank()) GalleryInlineEmpty(
                        stringResource(R.string.moment_participants_no_matches),
                        modifier = Modifier.testTag("moment-participants-empty"),
                        icon = GalleryIcons.Search,
                    ) else Column(Modifier.fillMaxWidth().padding(vertical = 24.dp).testTag("moment-participants-empty"),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
                            Icon(GalleryIcons.User, contentDescription = null, Modifier.padding(16.dp))
                        }
                        Text(stringResource(R.string.memories_people_empty_title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                        Text(stringResource(R.string.memories_people_empty_body), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    }
                }
                itemsIndexed(rows, key = { _, person -> person.value.clusterId }) { _, indexed ->
                    val person = indexed.value
                    val name = person.displayName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.moment_participants_unnamed, indexed.index + 1)
                    Row(Modifier.fillMaxWidth().testTag("moment-participant-${person.clusterId}").toggleable(
                        value = person.clusterId in current.selectedIds, enabled = !saving && current.mode == MomentParticipantsMode.Manual,
                        role = Role.Checkbox, onValueChange = { draft = current.toggle(person.clusterId, snapshot) }).padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ParticipantThumbnail(person, snapshot.coverGenerations[person.clusterId], thumbnailLoader)
                        Column(Modifier.weight(1f)) { Text(name); Text(pluralStringResource(R.plurals.people_face_count, person.memberCount, person.memberCount)) }
                        Checkbox(person.clusterId in current.selectedIds, onCheckedChange = null, enabled = !saving && current.mode == MomentParticipantsMode.Manual)
                    }
                }
            }
            GalleryProgressSlot(saving) { GalleryIndeterminateProgressIndicator(Modifier.testTag("moment-participants-saving")) }
            Row(Modifier.fillMaxWidth().padding(16.dp)) {
                Button(onClick = {
                    val action = request ?: return@Button
                    saving = true; result = null
                    scope.launch {
                        try {
                            val outcome = try { onApply(action) } catch (cancelled: CancellationException) { throw cancelled }
                                catch (_: Exception) { MomentParticipantsApplyResult.Failed }
                            ensureActive()
                            result = outcome
                            if (outcome == MomentParticipantsApplyResult.Saved) onApplied()
                        } finally { saving = false }
                    }
                }, enabled = !saving && !loadFailed && request != null, modifier = Modifier.weight(1f).defaultMinSize(minHeight = 52.dp).testTag("moment-participants-apply")) {
                    Text(stringResource(if (result == MomentParticipantsApplyResult.Failed) R.string.moment_participants_retry else R.string.moment_participants_apply))
                }
            }
        }
    }
}

internal fun participantThumbnailRequest(person: PersonCardUi, generation: Long?): ThumbnailRequest? {
    val key = person.coverKey ?: return null
    val currentGeneration = generation?.takeIf { it >= 0 } ?: return null
    return ThumbnailRequest(key, currentGeneration, 128, 128)
}

@Composable
private fun ParticipantThumbnail(person: PersonCardUi, generation: Long?, loader: ThumbnailLoader?) {
    var bitmap by remember(person.clusterId, person.coverKey, generation, loader) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(person.clusterId, person.coverKey, generation, loader) { mutableStateOf(false) }
    LaunchedEffect(person.clusterId, person.coverKey, generation, loader) {
        val request = participantThumbnailRequest(person, generation) ?: return@LaunchedEffect
        if (loader != null) try { bitmap = loader.load(request) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true }
    }
    val image = bitmap
    if (image != null) Image(image.asImageBitmap(), null, Modifier.size(56.dp), contentScale = ContentScale.Crop)
    else Surface(Modifier.size(56.dp), color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface, shape = MaterialTheme.shapes.small) {
        Box(contentAlignment = Alignment.Center) {
            if (failed) BrokenMediaIcon(isVideo = false) else Icon(GalleryIconUser, contentDescription = null)
        }
    }
}
