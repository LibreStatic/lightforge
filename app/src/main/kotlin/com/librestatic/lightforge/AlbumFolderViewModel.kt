package com.librestatic.lightforge

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.filter
import com.librestatic.lightforge.core.data.AlbumFolderRepository
import com.librestatic.lightforge.core.data.AlbumFolderRules
import com.librestatic.lightforge.core.data.GalleryAlbumRepository
import com.librestatic.lightforge.core.data.withoutHidden
import com.librestatic.lightforge.core.model.AlbumFolder
import com.librestatic.lightforge.core.model.AlbumFolderRef
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.feature.collections.AlbumFolderError
import com.librestatic.lightforge.feature.collections.AlbumFolderSelection
import com.librestatic.lightforge.feature.collections.albumFolderError
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What a move acts on: albums and folders picked on Collections or a folder page. */
internal data class AlbumFolderMoveRequest(val albums: Set<AlbumKey>, val folders: Set<Long>)

/** The open folder with its path (root first, ending with the folder), subfolders and direct albums. */
internal data class AlbumFolderPageState(
    val path: List<AlbumFolderRef>,
    val folders: List<AlbumFolder>,
    val albums: List<AlbumSummary>,
)

/** The one dialog that can be open over Collections or a folder page. */
internal sealed interface AlbumFolderDialog {
    val working: Boolean

    data class Move(val request: AlbumFolderMoveRequest, val error: AlbumFolderError? = null, override val working: Boolean = false) : AlbumFolderDialog

    /** [thenMove] moves into the new folder right after creating it (the picker's "New folder…"). */
    data class NewFolder(
        val parentId: Long?,
        val parentName: String?,
        val thenMove: AlbumFolderMoveRequest? = null,
        val error: AlbumFolderError? = null,
        override val working: Boolean = false,
    ) : AlbumFolderDialog

    data class Rename(val folderId: Long, val name: String, val error: AlbumFolderError? = null, override val working: Boolean = false) : AlbumFolderDialog

    /** [parentId] is where the open page goes when this folder is the one shown. */
    data class Delete(val folderId: Long, val name: String, val parentId: Long?, override val working: Boolean = false) : AlbumFolderDialog
}

/**
 * State and actions of album folders, kept out of GalleryViewModel: which folder is open, the album and folder
 * selection, the open dialog, and the repository calls. Shared by every surface that shows folders because it is
 * owned by the activity, so Collections, All albums and the wide list pane always agree.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class AlbumFolderViewModel(
    repository: Flow<AlbumFolderRepository?>,
    virtualAlbums: Flow<PagingData<AlbumSummary>>,
    physicalAlbums: Flow<PagingData<AlbumSummary>>,
    /** Items the grids already hide and the index still counts, per album. */
    hiddenItems: Flow<Map<AlbumKey, Long>> = flowOf(emptyMap()),
) : ViewModel() {
    private val repo: Flow<AlbumFolderRepository> = repository.filterNotNull()

    private val mutableOpenFolderId = MutableStateFlow<Long?>(null)
    val openFolderId: StateFlow<Long?> = mutableOpenFolderId.asStateFlow()
    private val mutableSelection = MutableStateFlow(AlbumFolderSelection.None)
    val selection: StateFlow<AlbumFolderSelection> = mutableSelection.asStateFlow()
    private val mutableDialog = MutableStateFlow<AlbumFolderDialog?>(null)
    val dialog: StateFlow<AlbumFolderDialog?> = mutableDialog.asStateFlow()

    /** Albums that sit in a folder; null until the first read so lists never flash grouped albums. */
    val grouped: StateFlow<Set<AlbumKey>?> = repo.flatMapLatest { it.observeGroupedAlbumKeys() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Null until the first read. */
    val loadedTopFolders: StateFlow<List<AlbumFolder>?> = repo.flatMapLatest { it.observe(null) }.map { it.folders }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** False until Collections has everything it shows after a launch; see [CollectionsWarmUp]. */
    val homeSettled = MutableStateFlow(false)
    val createdAtMillis = android.os.SystemClock.elapsedRealtime()

    /** The album lists without the albums that sit in a folder. */
    val topVirtualAlbums: Flow<PagingData<AlbumSummary>> = virtualAlbums.ungrouped()
    val topPhysicalAlbums: Flow<PagingData<AlbumSummary>> = physicalAlbums.ungrouped()

    /** The grouped keys arrive before any list, so grouped albums never show up and vanish. */
    private fun Flow<PagingData<AlbumSummary>>.ungrouped(): Flow<PagingData<AlbumSummary>> =
        combine(this, grouped.filterNotNull()) { data, keys -> data.filter { it.key !in keys } }
            .cachedIn(viewModelScope)

    val folderNodes: StateFlow<List<AlbumFolderRules.Node>> = repo.flatMapLatest { it.observeFolderNodes() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Null while nothing is open or the first read is pending. */
    val page: StateFlow<AlbumFolderPageState?> = mutableOpenFolderId.flatMapLatest { id ->
        if (id == null) flowOf(null) else repo.flatMapLatest { repository ->
            combine(repository.observePath(id), repository.observe(id), repository.observeAlbums(id), hiddenItems) { path, listing, albums, hidden ->
                AlbumFolderPageState(path, listing.folders, albums.map { it.withoutHidden(hidden) })
            }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun openFolder(id: Long?) {
        mutableSelection.value = AlbumFolderSelection.None
        mutableOpenFolderId.value = id
    }

    /** Back: to the parent folder, then to Collections. */
    fun up() {
        val path = page.value?.path
        openFolder(path?.dropLast(1)?.lastOrNull()?.id)
    }

    fun toggleAlbum(key: AlbumKey) { mutableSelection.value = mutableSelection.value.toggleAlbum(key) }
    fun toggleFolder(id: Long) { mutableSelection.value = mutableSelection.value.toggleFolder(id) }
    fun clearSelection() { mutableSelection.value = AlbumFolderSelection.None }

    fun beginMoveSelection() {
        val selection = mutableSelection.value
        if (selection.active) mutableDialog.value = AlbumFolderDialog.Move(AlbumFolderMoveRequest(selection.albums, selection.folders))
    }

    fun beginMoveFolder(id: Long) {
        mutableDialog.value = AlbumFolderDialog.Move(AlbumFolderMoveRequest(emptySet(), setOf(id)))
    }

    fun beginNewFolder(parentId: Long?) {
        mutableDialog.value = AlbumFolderDialog.NewFolder(parentId, parentName(parentId))
    }

    /** The picker's "New folder…": under the open folder (or its parent when that folder is the one being moved). */
    fun beginNewFolderForMove() {
        val move = (mutableDialog.value as? AlbumFolderDialog.Move)?.request ?: return
        val path = page.value?.path.orEmpty()
        val open = mutableOpenFolderId.value
        val parent = if (open != null && open in move.folders) path.dropLast(1).lastOrNull()?.id else open
        mutableDialog.value = AlbumFolderDialog.NewFolder(parent, parentName(parent), thenMove = move)
    }

    fun beginRename(id: Long, name: String) { mutableDialog.value = AlbumFolderDialog.Rename(id, name) }

    fun beginDelete(id: Long, name: String, parentId: Long?) { mutableDialog.value = AlbumFolderDialog.Delete(id, name, parentId) }

    fun dismissDialog() {
        val current = mutableDialog.value ?: return
        if (current.working) return
        // Leaving "New folder…" opened from the picker returns to the picker.
        mutableDialog.value = (current as? AlbumFolderDialog.NewFolder)?.thenMove?.let { AlbumFolderDialog.Move(it) }
    }

    fun pickTarget(targetFolderId: Long?) {
        val current = mutableDialog.value as? AlbumFolderDialog.Move ?: return
        if (current.working) return
        mutableDialog.value = current.copy(error = null, working = true)
        launchAction(onError = { mutableDialog.value = current.copy(error = it) }) {
            move(current.request, targetFolderId)
            mutableDialog.value = null
            mutableSelection.value = AlbumFolderSelection.None
        }
    }

    fun confirmNewFolder(name: String) {
        val current = mutableDialog.value as? AlbumFolderDialog.NewFolder ?: return
        if (current.working) return
        mutableDialog.value = current.copy(error = null, working = true)
        launchAction(onError = { mutableDialog.value = current.copy(error = it) }) {
            val id = repo.first().createFolder(name, current.parentId)
            current.thenMove?.let { move(it, id) }
            mutableDialog.value = null
            if (current.thenMove != null) mutableSelection.value = AlbumFolderSelection.None
        }
    }

    fun confirmRename(name: String) {
        val current = mutableDialog.value as? AlbumFolderDialog.Rename ?: return
        if (current.working) return
        mutableDialog.value = current.copy(error = null, working = true)
        launchAction(onError = { mutableDialog.value = current.copy(error = it) }) {
            repo.first().renameFolder(current.folderId, name)
            mutableDialog.value = null
        }
    }

    fun confirmDelete() {
        val current = mutableDialog.value as? AlbumFolderDialog.Delete ?: return
        if (current.working) return
        mutableDialog.value = current.copy(working = true)
        launchAction(onError = { mutableDialog.value = current.copy(working = false) }) {
            repo.first().deleteFolder(current.folderId)
            if (mutableOpenFolderId.value == current.folderId) mutableOpenFolderId.value = current.parentId
            mutableSelection.value = mutableSelection.value.copy(folders = mutableSelection.value.folders - current.folderId)
            mutableDialog.value = null
        }
    }

    private suspend fun move(request: AlbumFolderMoveRequest, target: Long?) {
        val repository = repo.first()
        request.albums.toList().chunked(GalleryAlbumRepository.MaxMutationChunk).forEach { repository.moveAlbums(it, target) }
        request.folders.forEach { repository.moveFolder(it, target) }
    }

    private fun parentName(parentId: Long?): String? =
        parentId?.let { id -> folderNodes.value.firstOrNull { it.id == id }?.name }

    private fun launchAction(onError: (AlbumFolderError) -> Unit, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (rule: IllegalArgumentException) {
                onError(albumFolderError(rule.message))
            } catch (_: Exception) {
                onError(AlbumFolderError.Failed)
            }
        }
    }
}
