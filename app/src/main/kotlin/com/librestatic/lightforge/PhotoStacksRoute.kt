package com.librestatic.lightforge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.paging.compose.collectAsLazyPagingItems
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.MediaTileDetailsOverflow
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.holding
import com.librestatic.lightforge.core.selection.SelectionReducer
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.feature.photos.AdaptivePagedPhotosTimeline
import com.librestatic.lightforge.feature.viewer.ViewerStackUi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import com.librestatic.lightforge.feature.viewer.R as ViewerR

/**
 * What the Stacks surface shows and where Back leads: the list of stacks, on its own or over the viewer, or
 * the photos of one stack to choose from, always over the viewer.
 */
internal class StacksNavigation(private val entry: MutableState<String>) {
    val overViewer: Boolean get() = entry.value != Home
    val selectingIn: String? get() = entry.value.takeIf { it.startsWith(Select) }?.removePrefix(Select)

    fun openList() { entry.value = Home }

    /** From the viewer: the photos of [stackId], or the list of stacks when null. */
    fun openFromViewer(stackId: String?) { entry.value = if (stackId == null) HomeOverViewer else Select + stackId }

    private companion object {
        const val Home = "list"
        const val HomeOverViewer = "viewer"
        const val Select = "select:"
    }
}

@Composable
internal fun rememberStacksNavigation(): StacksNavigation {
    val entry = rememberSaveable { mutableStateOf("list") }
    return remember(entry) { StacksNavigation(entry) }
}

/** The Stacks surface: the list of saved and suggested stacks, or the grid to pick photos of one stack. */
@Composable
internal fun StacksRoute(
    navigation: StacksNavigation,
    viewModel: GalleryViewModel,
    thumbnailLoader: ThumbnailLoader?,
    onLeave: () -> Unit,
    /** Back to the viewer this was opened from. */
    onReturnToViewer: () -> Unit,
    /** The photo the viewer showed is gone: back to where the viewer was opened. */
    onViewerGone: () -> Unit,
    /** The viewer already holds a stack chosen in the list. */
    onStackOpened: () -> Unit,
    onAnalysis: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val selecting = navigation.selectingIn
    val back: () -> Unit = {
        if (!navigation.overViewer) onLeave()
        else {
            viewModel.clearSelection()
            scope.launch { if (viewModel.reopenViewerAfterStacks(selecting)) onReturnToViewer() else onViewerGone() }
        }
    }
    if (selecting != null) {
        StackPhotosGrid(selecting, viewModel, thumbnailLoader, back)
        return
    }
    val repository by viewModel.photoStackRepository.collectAsState()
    repository?.let { active ->
        BurstAwarePhotoStacks(
            viewModel, active, thumbnailLoader,
            onBack = back,
            onAnalysis = onAnalysis,
            onOpenStack = { id ->
                scope.launch {
                    if (viewModel.openPhotoStack(id)) onStackOpened()
                    else viewModel.viewerStacks.notify(PhotoStackNotice.Unavailable)
                }
            },
        )
    }
}

/** Every photo of a stack, to choose several of them; the app's selection bar acts on the choice. */
@Composable
private fun StackPhotosGrid(
    stackId: String,
    viewModel: GalleryViewModel,
    thumbnailLoader: ThumbnailLoader?,
    onBack: () -> Unit,
) {
    val selection by viewModel.selection.collectAsState()
    val selectionCount by viewModel.selectionCount.collectAsState()
    val photos by produceState<List<TimelineMedia>?>(null, viewModel, stackId) {
        viewModel.stackPhotos(stackId).collect { value = it }
    }
    BackHandler { if (selectionCount > 0) viewModel.clearSelection() else onBack() }
    Column(Modifier.fillMaxSize().testTag("photo-stack-select-grid")) {
        GalleryTopAppBar(
            title = stringResource(ViewerR.string.photo_stack_select_title),
            onBack = onBack,
            navigationContentDescription = stringResource(ViewerR.string.viewer_back),
            actions = { if (!photos.isNullOrEmpty()) MediaTileDetailsOverflow() },
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        val shown = photos
        if (shown != null && shown.isEmpty()) {
            GalleryEmptyState(
                title = stringResource(ViewerR.string.photo_stack_select_title),
                body = stringResource(ViewerR.string.photo_stack_unavailable),
                icon = GalleryIcons.Layers,
                hero = true,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        } else if (shown != null && thumbnailLoader != null) {
            val pages = remember { MutableStateFlow(fixedPage<TimelineEntry>(shown.map { TimelineEntry.Media(it) })) }
            LaunchedEffect(shown) { pages.value = fixedPage<TimelineEntry>(shown.map { TimelineEntry.Media(it) }) }
            AdaptivePagedPhotosTimeline(
                entries = pages.collectAsLazyPagingItems(),
                thumbnailLoader = thumbnailLoader,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                onMediaClick = viewModel::toggleSelection,
                onMediaSelectionChange = viewModel::setMediaSelected,
                isMediaSelected = { SelectionReducer.isSelected(selection, it.key) },
                selectionMode = true,
                details = LocalThumbnailTileSettings.current.showDetails,
                onSelectAll = { viewModel.selectAllOfStack(stackId) },
                onClearSelection = viewModel::clearSelection,
            )
        }
    }
}

/** The strip and menu of the stack [media] belongs to; null when it is not in one or the viewer shows the trash. */
@Composable
internal fun rememberViewerStackUi(
    viewModel: GalleryViewModel,
    media: TimelineMedia,
    trashContext: Boolean,
    /** Asks for the screen lock first when the person turned that on. */
    runDestructive: (() -> Unit) -> Unit,
    onOpenStacks: (stackId: String?) -> Unit,
): ViewerStackUi? {
    val viewer by viewModel.viewerState.collectAsState()
    val busy by viewModel.viewerStacks.busy.collectAsState()
    val destructive by rememberUpdatedState(runDestructive)
    val openStacks by rememberUpdatedState(onOpenStacks)
    val stack = if (trashContext) null else viewer.stacks.holding(media.key)
    return remember(viewModel, stack, busy) {
        stack?.let {
            ViewerStackUi(
                stack = stack,
                busy = busy,
                onSetMain = { photo -> viewModel.viewerStacks.setMain(stack, photo.key) },
                onKeepOnly = { photo -> destructive { viewModel.trashStackExcept(stack, photo.key) } },
                onRemove = { photo -> viewModel.viewerStacks.remove(stack, photo.key) },
                onUngroup = { viewModel.viewerStacks.ungroup(stack) },
                onSelectSeveral = { openStacks(stack.id) },
                onManage = { openStacks(null) },
            )
        }
    }
}

/** Tells what happened to a stack, with Undo where there is something to undo. */
@Composable
internal fun PhotoStackNoticesHost(
    viewModel: GalleryViewModel,
    snackbarHostState: SnackbarHostState,
    /** False where opening the viewer would lose the current screen. */
    canView: Boolean,
    /** The viewer already holds the new stack. */
    onStackOpened: () -> Unit,
) {
    val resources by rememberUpdatedState(LocalResources.current)
    val viewAllowed by rememberUpdatedState(canView)
    val opened by rememberUpdatedState(onStackOpened)
    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.viewerStacks.notices.collectLatest { notice ->
            suspend fun show(message: String, action: Int? = null): Boolean =
                snackbarHostState.showSnackbar(
                    message = message,
                    actionLabel = action?.let { resources.getString(it) },
                    duration = if (action == null) SnackbarDuration.Short else SnackbarDuration.Long,
                ) == SnackbarResult.ActionPerformed
            when (notice) {
                is PhotoStackNotice.Changed -> {
                    val message = when (notice.change) {
                        PhotoStackChange.MainPhoto -> ViewerR.string.photo_stack_main_changed
                        PhotoStackChange.Removed -> ViewerR.string.photo_stack_removed
                        PhotoStackChange.Ungrouped -> ViewerR.string.photo_stack_ungrouped
                    }
                    if (show(resources.getString(message), ViewerR.string.photo_stack_undo)) {
                        viewModel.viewerStacks.undo(notice.undo)
                    }
                }
                is PhotoStackNotice.Created -> {
                    val message = resources.getQuantityString(ViewerR.plurals.photo_stack_created, notice.count, notice.count)
                    if (show(message, ViewerR.string.photo_stack_view.takeIf { viewAllowed }) && viewAllowed) {
                        if (viewModel.openPhotoStack(notice.stackId)) opened()
                        else show(resources.getString(ViewerR.string.photo_stack_unavailable))
                    }
                }
                PhotoStackNotice.CreateFailed ->
                    show(resources.getString(com.librestatic.lightforge.feature.collections.R.string.stacks_error))
                PhotoStackNotice.Failed -> show(resources.getString(ViewerR.string.photo_stack_failed))
                PhotoStackNotice.Unavailable -> show(resources.getString(ViewerR.string.photo_stack_unavailable))
            }
        }
    }
}
