package com.librestatic.lightforge

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.librestatic.lightforge.core.data.MomentEditRequest
import com.librestatic.lightforge.core.data.MomentEditResult
import com.librestatic.lightforge.core.data.MomentEditSource
import com.librestatic.lightforge.core.database.MomentEntity
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.isOnDevice
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.feature.collections.ManualMomentContent
import com.librestatic.lightforge.feature.collections.ManualMomentEdits
import com.librestatic.lightforge.feature.collections.MaxMemoryPhotos
import com.librestatic.lightforge.feature.collections.MomentContent
import com.librestatic.lightforge.feature.collections.MomentEditContent
import com.librestatic.lightforge.feature.collections.MomentEditSession
import com.librestatic.lightforge.feature.collections.MomentParticipantsSheet
import com.librestatic.lightforge.feature.collections.MomentUnavailableContent
import com.librestatic.lightforge.feature.collections.formatMomentDateRange
import com.librestatic.lightforge.feature.collections.momentDisplayTitle
import com.librestatic.lightforge.feature.collections.momentEdits
import com.librestatic.lightforge.feature.photos.R as PhotosR
import com.librestatic.lightforge.feature.picker.PickerActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** What happened to the photos someone picked for a memory, when not all of them went in. */
internal enum class MemoryAddNotice { Limit, Unavailable }

/** A saved memory. Its screens live here to keep ProductionGalleryApp under the JVM method-size limit. */
@Composable
internal fun MomentRoute(
    viewModel: GalleryViewModel,
    moment: MomentEntity,
    thumbnailLoader: ThumbnailLoader?,
    momentPlaceLabels: ((String) -> Flow<String?>)?,
    /** False once the person has moved on, so a late result does not pull them back. */
    isCurrent: () -> Boolean,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onMemoryControls: () -> Unit,
    onVideo: suspend (prepared: Boolean) -> Unit,
) {
    val members by viewModel.momentMembers.collectAsState()
    val cover by viewModel.selectedMomentCover.collectAsState()
    val pendingCreate by viewModel.manualMomentPendingCreate.collectAsState()
    val acknowledgement by viewModel.manualMomentAcknowledgementToken.collectAsState()
    LaunchedEffect(moment.momentId, pendingCreate?.token, acknowledgement) {
        if (pendingCreate?.draft?.id == moment.momentId && acknowledgement == pendingCreate?.token) {
            // A loaded result must have a display frame before removing durable recovery.
            withFrameNanos { }
            withFrameNanos { }
            if (isCurrent() && viewModel.selectedMoment.value?.momentId == moment.momentId) {
                viewModel.acknowledgeManualMomentCreate(moment.momentId)
            }
        }
    }
    val scope = rememberCoroutineScope()
    MomentContent(
        moment = moment,
        members = members,
        thumbnailLoader = thumbnailLoader,
        dateLabel = formatMomentDateRange(moment.startMillis, moment.endMillis),
        onBack = onBack,
        onEdit = onEdit,
        onSave = { scope.launch { viewModel.saveMoment() } },
        onDelete = { viewModel.deleteSelectedMoment(); onBack() },
        cover = cover,
        // The video takes the photos that are here, so a memory that is all on servers has none to offer.
        onMakeVideo = if (members.none { it.key.isOnDevice }) null else ({
            scope.launch {
                val prepared = try { viewModel.prepareSelectedMemoryVideo() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { false }
                if (isCurrent()) onVideo(prepared)
            }
        }),
        onMemoryControls = onMemoryControls,
        momentPlaceLabels = momentPlaceLabels,
    )
}

/** Reviewing a new memory before saving it. */
@Composable
internal fun ManualMomentRoute(
    viewModel: GalleryViewModel,
    session: GalleryViewModel.ManualMomentSession,
    onCreate: (title: String, orderedKeys: List<MediaKey>, includeSpecialMedia: Boolean, cover: MediaKey) -> Unit,
    onCancel: () -> Unit,
) {
    val busy by viewModel.manualMomentBusy.collectAsState()
    val error by viewModel.manualMomentError.collectAsState()
    var notice by remember(session.draft.id) { mutableStateOf<MemoryAddNotice?>(null) }
    val scope = rememberCoroutineScope()
    val pickPhotos = rememberMemoryPhotoPicker { keys -> scope.launch { notice = viewModel.addToManualMoment(keys) } }
    ManualMomentContent(
        draftId = session.draft.id, sources = session.sources, special = session.specialKeys, edits = session.edits,
        busy = busy, error = error, onCreate = onCreate, onCancel = onCancel,
        onAdd = { notice = null; pickPhotos() }, notice = memoryAddNoticeText(notice),
    )
}

/** Changing a saved memory: title, cover, photos, order and people. */
@Composable
internal fun MomentEditRoute(
    viewModel: GalleryViewModel,
    moment: MomentEntity,
    thumbnailLoader: ThumbnailLoader?,
    momentPlaceLabels: ((String) -> Flow<String?>)?,
    onClose: () -> Unit,
) {
    val id = moment.momentId
    val scope = rememberCoroutineScope()
    // A rebuilt screen loads its photos again; these say which ones it had. The edits save themselves.
    var opened by rememberSaveable(id, stateSaver = MemoryKeysSaver) { mutableStateOf(emptyList()) }
    var added by rememberSaveable(id, stateSaver = MemoryKeysSaver) { mutableStateOf(emptyList()) }
    var editor by remember(id) { mutableStateOf<Pair<MomentEditSession, ManualMomentEdits>?>(null) }
    var missing by remember(id) { mutableStateOf(false) }
    var saving by remember(id) { mutableStateOf(false) }
    var failed by remember(id) { mutableStateOf(false) }
    var notice by remember(id) { mutableStateOf<MemoryAddNotice?>(null) }
    var choosingPeople by rememberSaveable(id) { mutableStateOf(false) }
    LaunchedEffect(id) {
        val repository = viewModel.momentEditor()
        val draft = try { repository?.open(id) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
        if (repository == null || draft == null || draft.sources.isEmpty()) { missing = true; return@LaunchedEffect }
        if (opened.isEmpty()) opened = draft.sources.map { it.key }
        val known = opened.toSet()
        val listed = draft.sources.filter { it.key in known }
        val picked = try { repository.sources(added.filterNot { key -> listed.any { it.key == key } }) }
            catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { emptyList() }
        editor = momentEditSession(id, listed + picked, opened.size) to
            momentEdits(draft.moment.title, draft.moment.includeSpecialMedia, draft.cover)
    }
    // Kept until used: when the screen was rebuilt behind the picker, its photos are still loading.
    var picked by rememberSaveable(id, stateSaver = MemoryKeysSaver) { mutableStateOf(emptyList()) }
    val pickPhotos = rememberMemoryPhotoPicker { picked = it }
    LaunchedEffect(picked, editor != null) {
        val (session, edits) = editor ?: return@LaunchedEffect
        if (picked.isEmpty()) return@LaunchedEffect
        val current = edits.keys(session.sources.map { it.key })
        val fresh = picked.filterNot { it in current.toSet() }
        if (fresh.isNotEmpty()) {
            val usable = try { viewModel.momentEditor()?.sources(fresh).orEmpty() }
                catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { emptyList() }
            val accepted = usable.take((MaxMemoryPhotos - current.size).coerceAtLeast(0))
            notice = when {
                accepted.size < usable.size -> MemoryAddNotice.Limit
                usable.size < fresh.size -> MemoryAddNotice.Unavailable
                else -> null
            }
            if (accepted.isNotEmpty()) {
                val sources = session.sources.map { it.key }
                val chosen = accepted.map { it.key }
                // A photo taken out before and picked again is already among the sources.
                val extra = accepted.filterNot { it.key in sources.toSet() }
                edits.append(sources, chosen, special = accepted.any { it.special })
                added = (added + chosen).distinct()
                editor = MomentEditSession(id, session.sources + extra.map(::timelineMedia),
                    session.special + extra.filter { it.special }.map { it.key }, session.openedWith) to edits
            }
        }
        picked = emptyList()
    }
    val current = editor
    if (current == null) {
        if (missing) MomentUnavailableContent(onBack = onClose)
        else PublicMediaRecoveryContent(
            title = stringResource(PhotosR.string.library_loading_title), body = stringResource(PhotosR.string.library_loading_body),
            loading = true, onBack = onClose,
        )
        return
    }
    val (session, edits) = current
    val people by viewModel.momentParticipants.collectAsState()
    val peopleFailed by viewModel.participantsLoadFailed.collectAsState()
    val participants = people?.takeIf { it.momentId == id }
    MomentEditContent(
        session = session,
        edits = edits,
        titleHint = momentDisplayTitle(moment.copy(title = null), momentPlaceLabels),
        thumbnailLoader = thumbnailLoader,
        busy = saving,
        error = failed,
        notice = memoryAddNoticeText(notice),
        people = participants,
        onPeople = { choosingPeople = true },
        onAdd = { notice = null; pickPhotos() },
        onSave = { title, order, includeSpecial, cover ->
            if (!saving) {
                saving = true
                failed = false
                notice = null
                scope.launch {
                    val saved = try {
                        viewModel.momentEditor()?.save(MomentEditRequest(id, title, opened, order, cover, includeSpecial)) == MomentEditResult.Saved
                    } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { false }
                    saving = false
                    if (saved) onClose() else failed = true
                }
            }
        },
        onCancel = onClose,
    )
    if (choosingPeople) MomentParticipantsSheet(
        snapshot = participants,
        onClose = { choosingPeople = false },
        onApply = viewModel::applyMomentParticipants,
        onReload = viewModel::reloadMomentParticipants,
        loadFailed = peopleFailed,
        thumbnailLoader = thumbnailLoader,
    )
}

private fun momentEditSession(id: String, sources: List<MomentEditSource>, openedWith: Int) = MomentEditSession(
    id, sources.map(::timelineMedia), sources.filter { it.special }.mapTo(HashSet()) { it.key }, openedWith,
)

private fun timelineMedia(source: MomentEditSource): TimelineMedia = with(source.media) {
    TimelineMedia(source.key, MediaKind.Image, generationModified, timelineSortMillis, width, height, durationMillis,
        isFavorite = isFavorite, displayName = displayName, sizeBytes = sizeBytes)
}

@Composable
private fun memoryAddNoticeText(notice: MemoryAddNotice?): String? = when (notice) {
    MemoryAddNotice.Limit -> stringResource(com.librestatic.lightforge.feature.collections.R.string.memories_add_limit)
    MemoryAddNotice.Unavailable -> stringResource(com.librestatic.lightforge.feature.collections.R.string.memories_add_unavailable)
    null -> null
}

private val MemoryKeysSaver = listSaver<List<MediaKey>, String>(
    save = { keys -> keys.map { "${it.mediaStoreId}:${it.volumeName}" } },
    restore = { saved -> saved.map { MediaKey(it.substringAfter(':'), it.substringBefore(':').toLong()) } },
)

/** Opens the gallery's own picker for several photos. Returns the function that opens it. */
@Composable
internal fun rememberMemoryPhotoPicker(onPicked: (List<MediaKey>) -> Unit): () -> Unit {
    val context = LocalContext.current
    val currentPicked by rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val keys = result.data?.let(::pickedPhotoKeys).orEmpty()
        if (keys.isNotEmpty()) currentPicked(keys)
    }
    return remember(launcher, context) {
        {
            launcher.launch(
                Intent(context, PickerActivity::class.java).apply {
                    action = Intent.ACTION_GET_CONTENT
                    type = "image/*"
                    addCategory(Intent.CATEGORY_OPENABLE)
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                },
            )
        }
    }
}

private fun pickedPhotoKeys(data: Intent): List<MediaKey> {
    val clip = data.clipData
    val uris = if (clip != null) List(clip.itemCount) { clip.getItemAt(it).uri } else listOf(data.data)
    return uris.mapNotNull { it?.let(::photoKey) }.distinct()
}

/** The photo behind `content://media/<volume>/images/media/<id>`; null for anything else. */
internal fun photoKey(uri: Uri): MediaKey? {
    if (uri.scheme != "content" || uri.authority != "media") return null
    val path = uri.pathSegments
    if (path.size != 4 || path[1] != "images" || path[2] != "media") return null
    return path[3].toLongOrNull()?.takeIf { it >= 0 }?.let { MediaKey(path[0], it) }
}
