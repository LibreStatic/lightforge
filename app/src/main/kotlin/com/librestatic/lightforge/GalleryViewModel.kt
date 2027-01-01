package com.librestatic.lightforge

import com.librestatic.lightforge.core.mediastore.libraryType
import com.librestatic.lightforge.core.data.hideKey
import com.librestatic.lightforge.feature.places.namedPlaces
import com.librestatic.lightforge.feature.places.toPlaceSuggestions
import com.librestatic.lightforge.core.annotation.AnnotationShape
import com.librestatic.lightforge.core.annotation.AnnotationPoint
import com.librestatic.lightforge.core.thumbnail.isViewerAnimated
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.catch

import androidx.room.withTransaction
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import com.librestatic.lightforge.core.mediastore.AdvancedResult
import com.librestatic.lightforge.core.mediastore.HiddenMediaRow
import com.librestatic.lightforge.core.preferences.LibraryFilter
import com.librestatic.lightforge.core.preferences.activeFilters
import com.librestatic.lightforge.feature.folders.ExplorerDragPayload
import com.librestatic.lightforge.feature.folders.FolderLocation
import com.librestatic.lightforge.feature.folders.PickPurpose
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.SystemClock
import android.util.Log
import com.librestatic.lightforge.core.model.EditorSaveProgress
import com.librestatic.lightforge.core.model.EditorSaveStage
import com.librestatic.lightforge.core.model.SaveProgressThrottle
import com.librestatic.lightforge.core.model.withPendingSaveTiles
import com.librestatic.lightforge.feature.photos.PendingEditorSave
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.math.roundToInt
import com.librestatic.lightforge.core.mediastore.VolumeGeneration
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.filter
import androidx.paging.flatMap
import com.librestatic.lightforge.core.data.LibraryMarks
import com.librestatic.lightforge.core.data.MomentRepository
import com.librestatic.lightforge.core.data.withAnnotationReasons as withDataAnnotationReasons
import com.librestatic.lightforge.core.data.fileNameQueryOf
import com.librestatic.lightforge.core.data.withFileNamesFirst
import com.librestatic.lightforge.core.search.FileNameQuery
import com.librestatic.lightforge.core.database.ArchivedMediaEntity
import com.librestatic.lightforge.core.database.StorageCategoryRow
import com.librestatic.lightforge.core.database.StorageFolderRow
import com.librestatic.lightforge.core.database.VirtualAlbumMediaEntity
import com.librestatic.lightforge.core.database.MomentEntity
import com.librestatic.lightforge.core.database.PortableTimelineOverrideEntity
import com.librestatic.lightforge.core.database.MomentMemberRow
import com.librestatic.lightforge.core.database.MomentSummaryRow
import com.librestatic.lightforge.core.data.GalleryTimelineRepository
import com.librestatic.lightforge.core.data.GalleryAlbumRepository
import com.librestatic.lightforge.feature.photos.PhotosGrouping
import com.librestatic.lightforge.core.data.GalleryTrashRepository
import com.librestatic.lightforge.core.data.GalleryArchiveRepository
import com.librestatic.lightforge.core.data.GalleryActivityRepository
import com.librestatic.lightforge.core.data.GalleryActivityEvent
import com.librestatic.lightforge.core.data.GalleryActivityType
import com.librestatic.lightforge.core.data.GalleryHighlight
import com.librestatic.lightforge.core.data.GalleryHighlightsRepository
import com.librestatic.lightforge.core.data.GalleryQueryMediaRepository
import com.librestatic.lightforge.core.data.MediaMetadataRepository
import com.librestatic.lightforge.core.database.AlbumMediaFilter
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.data.IncrementalMediaSynchronizer
import com.librestatic.lightforge.core.data.IncrementalSyncResult
import com.librestatic.lightforge.core.data.InitialMediaScanner
import com.librestatic.lightforge.core.data.MediaStoreChangeMonitor
import com.librestatic.lightforge.core.data.RoomMediaIndexStore
import com.librestatic.lightforge.core.data.RoomSelectionTargetSource
import com.librestatic.lightforge.core.data.RoomViewerMediaSource
import com.librestatic.lightforge.core.data.ServerItemsRepository
import com.librestatic.lightforge.core.data.GallerySearchIndexRepository
import com.librestatic.lightforge.core.data.favoriteHits
import com.librestatic.lightforge.core.data.foldsStacks
import com.librestatic.lightforge.core.data.rawMediaIds
import com.librestatic.lightforge.core.data.toTimelineMedia
import com.librestatic.lightforge.core.search.DateChip
import com.librestatic.lightforge.core.search.Hemisphere
import com.librestatic.lightforge.core.search.ParsedSearchQuery
import com.librestatic.lightforge.core.search.hemisphereForRegion
import com.librestatic.lightforge.core.search.hemisphereFromPhotoLatitudes
import com.librestatic.lightforge.core.search.isLibraryOnlyTypeQuery
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.GalleryDatabaseFactory
import com.librestatic.lightforge.core.mediastore.MediaStoreGenerationProbe
import com.librestatic.lightforge.core.mediastore.MediaStoreReader
import com.librestatic.lightforge.core.mediastore.MediaAction
import com.librestatic.lightforge.core.mediastore.MediaActionLaunch
import com.librestatic.lightforge.core.mediastore.MediaActionReducer
import com.librestatic.lightforge.core.mediastore.MediaActionSnapshot
import com.librestatic.lightforge.core.mediastore.MediaActionTarget
import com.librestatic.lightforge.core.mediastore.MediaStoreActionCoordinator
import com.librestatic.lightforge.core.mediastore.PreparedShareAsset
import com.librestatic.lightforge.core.mediastore.ShareCandidate
import com.librestatic.lightforge.core.mediastore.ShareCoordinator
import com.librestatic.lightforge.core.mediastore.PendingMediaWriter
import com.librestatic.lightforge.core.mediastore.MediaWriteSpec
import com.librestatic.lightforge.core.mediastore.PublishedCopy
import com.librestatic.lightforge.core.mediastore.LocalShareSanitizer
import com.librestatic.lightforge.core.mediastore.ScopedMediaOperations
import com.librestatic.lightforge.core.ml.DetectedContentRepository
import com.librestatic.lightforge.core.ml.CleanupRepository
import com.librestatic.lightforge.core.ml.CleanupSummary
import com.librestatic.lightforge.core.ml.ExactDuplicateGroup
import com.librestatic.lightforge.core.ml.effectiveCleanupKeep
import com.librestatic.lightforge.core.ml.ExactDuplicateRepository
import com.librestatic.lightforge.core.ml.FaceIdentityKey
import com.librestatic.lightforge.core.search.SearchQueryParser
import com.librestatic.lightforge.core.ml.LocalAnalysisOnboardingDecision
import com.librestatic.lightforge.core.ml.LocalAnalysisOnboardingStore
import com.librestatic.lightforge.core.ml.LocalAnalysisFeature
import com.librestatic.lightforge.core.ml.LocalAnalysisSwitchStore
import com.librestatic.lightforge.core.ml.LocalAnalysisSwitches
import com.librestatic.lightforge.core.ml.MlScheduler
import com.librestatic.lightforge.core.ml.MlTaskType
import com.librestatic.lightforge.core.ml.PetCollectionRepository
import com.librestatic.lightforge.core.ml.PetCollectionSettings
import com.librestatic.lightforge.core.ml.PetCollectionSummary
import com.librestatic.lightforge.core.ml.PetType
import com.librestatic.lightforge.core.ml.PeopleRepository
import com.librestatic.lightforge.core.ml.MlRunMode
import com.librestatic.lightforge.core.ml.MlControlState
import com.librestatic.lightforge.core.ml.UserHardwareLease
import com.librestatic.lightforge.core.ml.UserHardwareWorkload
import com.librestatic.lightforge.core.ml.UserHardwareWorkloadGate
import com.librestatic.lightforge.core.search.AppSearchMediaSearchRepository
import com.librestatic.lightforge.core.search.MediaSearchCursor
import com.librestatic.lightforge.core.search.MediaSearchHit
import com.librestatic.lightforge.core.search.SearchConcept
import com.librestatic.lightforge.core.search.SearchMatchReason
import com.librestatic.lightforge.core.search.SearchRankingDebug
import com.librestatic.lightforge.core.search.SearchVocabulary
import com.librestatic.lightforge.core.model.AlbumKey
import com.librestatic.lightforge.core.model.AnalysisEta
import com.librestatic.lightforge.core.model.AnalysisProgress
import com.librestatic.lightforge.core.model.AnalysisWait
import com.librestatic.lightforge.feature.settings.PetIdentitySettingsUi
import com.librestatic.lightforge.core.ml.FaceDetectionMlEngine
import com.librestatic.lightforge.core.ml.ImageLabelMlEngine
import com.librestatic.lightforge.core.model.AlbumSummary
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.CheapMediaDetails
import com.librestatic.lightforge.core.model.ExifLoadResult
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.isAudio
import com.librestatic.lightforge.core.model.isOnDevice
import com.librestatic.lightforge.core.model.isServer
import com.librestatic.lightforge.core.model.TimelineAnchor
import com.librestatic.lightforge.core.model.TimelineDayBucket
import com.librestatic.lightforge.core.model.TimelineEntry
import com.librestatic.lightforge.core.model.TimelineIndex
import com.librestatic.lightforge.core.model.TechnicalMediaDetails
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.model.EditHistory
import com.librestatic.lightforge.core.model.EditOperation
import com.librestatic.lightforge.core.model.EditRecipe
import com.librestatic.lightforge.core.model.RawDevelopmentSettings
import com.librestatic.lightforge.core.model.RawOutputFormat
import com.librestatic.lightforge.core.preferences.GallerySettings
import com.librestatic.lightforge.core.preferences.GallerySettingsRepository
import com.librestatic.lightforge.core.preferences.VideoResumePolicy
import com.librestatic.lightforge.core.preferences.FavoriteBackupRecord
import com.librestatic.lightforge.core.preferences.DismissibleWarning
import com.librestatic.lightforge.core.preferences.GalleryBackupCodec
import com.librestatic.lightforge.core.preferences.GalleryBackupPayload
import com.librestatic.lightforge.core.editing.image.PhotoAutoEnhancementAnalyzer
import com.librestatic.lightforge.core.editing.image.PhotoExportWarning
import com.librestatic.lightforge.core.editing.image.PhotoImageRenderer
import com.librestatic.lightforge.core.editing.image.AutoStraighten
import com.librestatic.lightforge.core.editing.image.grade.ColorTransferLutBuilder
import com.librestatic.lightforge.core.editing.image.grade.PhotoGraders
import com.librestatic.lightforge.core.editing.image.grade.PhotoLut
import com.librestatic.lightforge.core.editing.image.grade.PhotoLutBaker
import com.librestatic.lightforge.feature.photoeditor.PhotoCustomLook
import com.librestatic.lightforge.core.editing.video.VideoEditRecipe
import com.librestatic.lightforge.core.editing.video.VideoGeometry
import com.librestatic.lightforge.core.editing.video.CubeLut
import com.librestatic.lightforge.core.editing.video.CustomLutOption
import com.librestatic.lightforge.core.editing.video.LogProfileDetector
import com.librestatic.lightforge.core.editing.video.LutReference
import com.librestatic.lightforge.core.editing.video.VideoColorGrade
import com.librestatic.lightforge.core.editing.video.VideoEditRecipeCodec
import com.librestatic.lightforge.core.editing.video.VideoOutputQuality
import com.librestatic.lightforge.core.editing.video.VideoDynamicRange
import com.librestatic.lightforge.core.editing.video.VideoOutputCapabilities
import com.librestatic.lightforge.core.editing.video.VideoSourceInfoReader
import com.librestatic.lightforge.core.editing.video.SlowMotionSegment
import com.librestatic.lightforge.core.editing.video.VideoAnnotationLayer
import com.librestatic.lightforge.core.editing.video.VideoAnnotationKeyframe
import com.librestatic.lightforge.core.editing.video.VideoAnnotationTrackingMode
import com.librestatic.lightforge.core.editing.video.VideoAnnotationTracker
import com.librestatic.lightforge.core.editing.video.VideoAnnotationTrackingResult
import com.librestatic.lightforge.core.editing.video.withTrimRange
import com.librestatic.lightforge.core.database.VideoEditRecipeEntity
import com.librestatic.lightforge.core.database.VideoPlaybackPositionEntity
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.database.PhysicalAlbumRow
import com.librestatic.lightforge.core.raw.DngCameraFramingReader
import com.librestatic.lightforge.core.raw.RawDeveloper
import com.librestatic.lightforge.core.raw.RawPreviewSession
import com.librestatic.lightforge.core.raw.isRawMimeOrName
import com.librestatic.lightforge.core.selection.SelectionReducer
import com.librestatic.lightforge.core.selection.SelectionSpec
import com.librestatic.lightforge.core.selection.MediaQuery
import com.librestatic.lightforge.core.thumbnail.NativeImageDecoder
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest
import com.librestatic.lightforge.feature.collections.CleanupDuplicateGroupUi
import com.librestatic.lightforge.feature.collections.CleanupList
import com.librestatic.lightforge.feature.collections.CleanupSection
import com.librestatic.lightforge.feature.collections.CleanupUiState
import com.librestatic.lightforge.feature.collections.LocalMeUiState
import com.librestatic.lightforge.feature.collections.MomentMemberUi
import com.librestatic.lightforge.feature.collections.PeopleUiState
import com.librestatic.lightforge.feature.collections.PersonCardUi
import com.librestatic.lightforge.feature.collections.PersonMemberCardUi
import com.librestatic.lightforge.feature.settings.GalleryFolderOption
import com.librestatic.lightforge.feature.permissions.PermissionCoordinator
import com.librestatic.lightforge.feature.viewer.PhotoFailure
import com.librestatic.lightforge.feature.viewer.PhotoLoadState
import com.librestatic.lightforge.feature.viewer.PhotoPreviewTransition
import com.librestatic.lightforge.feature.viewer.PhotoViewerPipeline
import com.librestatic.lightforge.feature.viewer.ViewerAdjacentPreloadPlanner
import com.librestatic.lightforge.feature.viewer.ViewerUiState
import com.librestatic.lightforge.feature.viewer.viewerNeighbourAfterRemoval
import com.librestatic.lightforge.feature.photoeditor.PhotoEditorContentState
import com.librestatic.lightforge.feature.photoeditor.PhotoPoint
import com.librestatic.lightforge.feature.photoeditor.eraseRegionsFor
import com.librestatic.lightforge.feature.photoeditor.photoGeometryOperations
import com.librestatic.lightforge.feature.photoeditor.photoGeometryProjectable
import com.librestatic.lightforge.feature.photoeditor.projectToEdited
import com.librestatic.lightforge.feature.photoeditor.projectToSource
import com.librestatic.lightforge.feature.objecteraser.InpaintingSession
import com.librestatic.lightforge.feature.subjectclip.SubjectClipper
import com.librestatic.lightforge.feature.videoeditor.VideoEditorContentState
import com.librestatic.lightforge.feature.videoeditor.labelResource
import com.librestatic.lightforge.feature.collage.CollageConfig
import com.librestatic.lightforge.feature.collage.CollageTemplate
import com.librestatic.lightforge.feature.collage.CollageTemplates
import com.librestatic.lightforge.feature.semanticsearch.ReciprocalRankFusion
import com.librestatic.lightforge.feature.semanticsearch.RankedSemanticKey
import com.librestatic.lightforge.feature.semanticsearch.SemanticModelManager
import com.librestatic.lightforge.feature.semanticsearch.SemanticModelManagerState
import com.librestatic.lightforge.feature.semanticsearch.SemanticSearchEngine
import com.librestatic.lightforge.feature.semanticsearch.SemanticAnalysisPriority
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import android.content.ClipData
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.ZoneId
import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.provider.OpenableColumns
import android.provider.MediaStore
import com.librestatic.lightforge.core.mediastore.mediaUri
import android.webkit.MimeTypeMap
import javax.inject.Inject
import org.json.JSONObject
import com.librestatic.lightforge.core.model.ViewerMedia
import com.librestatic.lightforge.core.model.ViewerStack
import com.librestatic.lightforge.core.model.holding

enum class LibraryEngineState { Starting, Indexing, Ready, PermissionRequired, Error }

/** Post-sync library work that runs while the timeline is already browsable. */
/** [MediaDetails] is the background pass that opens files indexing skipped; it never delays the library. */
enum class LibraryMaintenance { SearchIndex, Moments, MediaDetails }

data class GallerySearchUiState(
    val query: String = "",
    val hits: List<MediaSearchHit> = emptyList(),
    val loading: Boolean = false,
    val terminal: Boolean = true,
    val error: Boolean = false,
    /** Semantic search threw; results are keyword-only. Distinct from "no results". */
    val semanticUnavailable: Boolean = false,
    /** Opened from the Dogs or Cats collection: lists exactly the photos its tile counts. */
    val petCollectionOnly: Boolean = false,
)

internal fun GallerySearchUiState.withEditedQuery(value: String): GallerySearchUiState {
    if (value == query) return this
    return GallerySearchUiState(query = value, terminal = value.isBlank())
}

/** Whether searching for [raw] replaces the results instead of reading the same ones again. */
internal fun GallerySearchUiState.isAnotherSearch(raw: String, petCollectionOnly: Boolean): Boolean =
    query.trim() != raw || this.petCollectionOnly != petCollectionOnly

data class PhotoEditorSession(
    val source: EditorMediaSource,
    val history: EditHistory,
    val content: PhotoEditorContentState,
    /** Cancel/save-copy discard only this session's draft, not a restored recipe on entry. */
    val entryRecipe: EditRecipe? = null,
    val entryRecipeUpdatedAtMillis: Long = 0,
    /**
     * Applied experimental eraser dabs, re-applied at full size on Save copy. Stored in upright
     * source coordinates and re-projected through the recipe, unless [eraseGeometry] is set: then
     * they were drawn under a straighten and are in the edited coordinates of that geometry.
     */
    val eraseMarks: List<PhotoPoint> = emptyList(),
    val eraseGeometry: List<EditOperation>? = null,
    /**
     * The eraser state each eraser step of [history] left, keyed by that step's recipe instance (compared by
     * identity). Any other history entry inherits the state of the nearest step before it, see [eraseStepFor].
     */
    val eraseSteps: List<Pair<EditRecipe, PhotoEraseStep>> = emptyList(),
)

data class PhotoEraseStep(val marks: List<PhotoPoint>, val geometry: List<EditOperation>?)

/** The eraser marks in force at [history]'s present: those of the nearest eraser step at or before it. */
internal fun PhotoEditorSession.eraseStepFor(history: EditHistory): PhotoEraseStep {
    fun stepOf(recipe: EditRecipe) = eraseSteps.lastOrNull { it.first === recipe }?.second
    stepOf(history.present)?.let { return it }
    history.past.asReversed().forEach { recipe -> stepOf(recipe)?.let { return it } }
    // A step older than the capped history still applies: the newest one that fell off its start.
    val oldest = (history.past.firstOrNull() ?: history.present).revision
    return eraseSteps.lastOrNull { (recipe, _) -> recipe.revision < oldest && !history.reaches(recipe) }?.second
        ?: PhotoEraseStep(emptyList(), null)
}

private fun EditHistory.reaches(recipe: EditRecipe) =
    present === recipe || past.any { it === recipe } || future.any { it === recipe }

/** Records the current eraser state as a new undoable step, dropping steps of entries undo can no longer reach. */
internal fun PhotoEditorSession.withEraseCheckpoint(): PhotoEditorSession {
    val updated = history.checkpoint()
    val oldest = (updated.past.firstOrNull() ?: updated.present).revision
    // Evicted steps stay only while they are the newest one that fell off: eraseStepFor still needs that one.
    val evicted = eraseSteps.lastOrNull { (recipe, _) -> recipe.revision < oldest && !updated.reaches(recipe) }
    val kept = eraseSteps.filter { step -> updated.reaches(step.first) || step === evicted }
    return copy(
        history = updated,
        eraseSteps = kept + (updated.present to PhotoEraseStep(eraseMarks, eraseGeometry)),
        content = content.copy(canUndo = true, canRedo = false),
    )
}

data class EditorMediaSource(
    val uriString: String,
    val kind: MediaKind,
    val libraryMedia: TimelineMedia? = null,
    val mimeType: String? = null,
    val displayName: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val durationMillis: Long = 0,
) {
    val uri: Uri get() = Uri.parse(uriString)
    val stableId: String get() = libraryMedia?.viewerId ?: uriString
}

/** The experimental eraser and subject clip decode one full-size bitmap; larger photos are refused. */

/** Long side of the Filters tab thumbnails, and of the reference photo decoded for My filters. */
private const val LOOK_THUMBNAIL_PX = 160
private const val REFERENCE_PHOTO_MAX_PX = 1_024

private data class RawPreviewRequest(
    val generation: Long,
    val settings: RawDevelopmentSettings,
    val recipe: EditRecipe,
    val maxDimension: Int,
    val approximate: Boolean,
    val final: Boolean,
    /** Develop the full sensor area as the crop tool's source, so the camera frame can be moved. */
    val fullSensorCropSource: Boolean = false,
)

data class VideoEditorSession(
    val source: EditorMediaSource,
    val baselineRecipe: VideoEditRecipe,
    val recipe: VideoEditRecipe,
    val content: VideoEditorContentState,
    val pendingExportRecipe: VideoEditRecipe? = null,
    val exportJobId: String? = null,
    val id: String = java.util.UUID.randomUUID().toString(),
    val recoverySource: ViewerRestoreSnapshot? = null,
    val recovered: Boolean = false,
    val externalAccessBlocked: Boolean = false,
    val externalAccessChecking: Boolean = false,
    val externalSourceChanged: Boolean = false,
    val externalRecoverySource: ExternalVideoSourceSnapshot? = null,
) {
    fun isDirty(candidate: VideoEditRecipe = recipe): Boolean =
        candidate != (pendingExportRecipe ?: baselineRecipe)
}

data class QuickSlowMotionSaveState(
    val progress: Float? = null,
    val completionGeneration: Long = 0,
)

private const val LibraryLogTag = "LightforgeLibrary"

/** "Select all" in Search reads at most this many more pages of results. */
private const val MaxSearchPagesToSelect = 100
private const val EditorSaveLogTag = "LightforgeEditorSave"
private const val EditorOpeningTag = "LightforgeEditorOpen"
/** Longest side of the placeholder picture a background save leaves in Photos. */
private const val PendingSavePreviewPx = 512
/** How long a finished background save waits for its real tile before the placeholder goes anyway. */
private const val PendingEditorSaveFallbackMillis = 6_000L
/** The cards and day counts above Photos arrive one after another; they are saved together. */
private const val LaunchPhotosSettledMillis = 300L
private const val VIDEO_ANNOTATION_COALESCE_MILLIS = 1_500L

private data class GalleryRuntime(
    val database: GalleryDatabase,
    val timeline: GalleryTimelineRepository,
    val scanner: InitialMediaScanner,
    val synchronizer: IncrementalMediaSynchronizer,
    val indexStore: com.librestatic.lightforge.core.data.HeldTrashIndexStore,
    val generations: MediaStoreGenerationProbe,
    val audio: com.librestatic.lightforge.core.data.AudioSynchronizer,
    var thumbnails: ThumbnailLoader,
    val motionKeyFrames: com.librestatic.lightforge.core.data.MotionKeyFrameRepository,
    val thumbnailFactory: () -> ThumbnailLoader,
    val organizationBackup: GalleryOrganizationBackupAdapter,
    val decoder: NativeImageDecoder,
    val albums: GalleryAlbumRepository,
    val trash: GalleryTrashRepository,
    val archive: GalleryArchiveRepository,
    val serverItems: ServerItemsRepository,
    val marks: LibraryMarks,
    val activity: GalleryActivityRepository,
    val highlights: GalleryHighlightsRepository,
    val queryMedia: GalleryQueryMediaRepository,
    val metadata: MediaMetadataRepository,
    val selectionTargets: RoomSelectionTargetSource,
    val viewerMedia: RoomViewerMediaSource,
    val searchIndex: GallerySearchIndexRepository,
    val moments: MomentRepository,
    val mediaProber: com.librestatic.lightforge.core.data.PendingMediaProber,
    var monitor: MediaStoreChangeMonitor? = null,
)

/** Far above what an export of a very large library takes. */
private const val MaxSettingsFileBytes = 64 * 1024 * 1024

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class GalleryViewModel @Inject constructor(
    application: Application,
    val permissions: PermissionCoordinator,
    private val savedStateHandle: SavedStateHandle,
    private val advancedStorage: com.librestatic.lightforge.core.mediastore.AdvancedStorage,
    private val advancedStatus: AdvancedStorageStatus,
) : AndroidViewModel(application) {
    private val runtime = MutableStateFlow<GalleryRuntime?>(null)
    /** What the app showed last, to open with it while the library loads. */
    internal val launchView = LaunchView(
        application.noBackupFilesDir, viewModelScope,
        usable = permissions.access.value.let {
            it.images != com.librestatic.lightforge.core.model.GrantLevel.None || it.videos != com.librestatic.lightforge.core.model.GrantLevel.None
        },
        connectedVolumes = { connectedVolumeNames(application) },
    )
    private val folderViews = FolderViewCache(
        application.noBackupFilesDir,
        usable = {
            permissions.access.value.let {
                it.images != com.librestatic.lightforge.core.model.GrantLevel.None || it.videos != com.librestatic.lightforge.core.model.GrantLevel.None
            }
        },
        connectedVolumes = { connectedVolumeNames(getApplication()) },
    )

    /**
     * [keys] are being removed from the library, which is also how a photo moved to the private album leaves it: what
     * was kept to show them at once is removed now, before the system is even asked.
     */
    private fun forgetSaved(keys: Set<MediaKey>) {
        if (keys.isEmpty()) return
        folderViews.forget(keys)
        viewModelScope.launch { launchView.forget(keys) }
    }

    /** [keys] stayed after all. */
    private fun allowSaved(keys: Set<MediaKey>) {
        folderViews.allow(keys)
        launchView.allow(keys)
    }

    /** Copies of [keys] went to the private album; the originals may go next. */
    internal fun dropSaved(keys: Set<MediaKey>) {
        viewModelScope.launch(Dispatchers.IO) { folderViews.drop(keys) }
        viewModelScope.launch { launchView.forget(keys); launchView.allow(keys) }
    }

    /** Keeps the top of a folder for the next time it is opened. */
    internal fun saveFolderView(request: AlbumRequest, rows: List<TimelineMedia>, days: List<TimelineDayBucket>) {
        if (rows.any { it.key in pendingLibraryRemovals.value }) return
        viewModelScope.launch(Dispatchers.IO) { folderViews.save(request, rows, days) }
    }

    internal val timelineLook = PhotosTimelineLookStore(application.noBackupFilesDir, viewModelScope, runtime.map { it?.database })
    private val mutableEngineState = MutableStateFlow(LibraryEngineState.Starting)
    private val mutableSearch = MutableStateFlow(GallerySearchUiState())
    val search = mutableSearch.asStateFlow()
    private val mutableSearchIndexReady = MutableStateFlow(false)
    private val mutableLibraryMaintenance = MutableStateFlow<LibraryMaintenance?>(null)
    /** Work that follows a sync while the timeline is already browsable; null when idle. */
    private val mutableMediaDetailsRunning = MutableStateFlow(false)
    private var mediaDetailsJob: Job? = null
    val libraryMaintenance = combine(mutableLibraryMaintenance, mutableMediaDetailsRunning) { maintenance, details ->
        maintenance ?: LibraryMaintenance.MediaDetails.takeIf { details }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val searchIndexReady = mutableSearchIndexReady.asStateFlow()
    private val mlScheduler = MlScheduler(application)
    private val videoExportStore = VideoExportStore.get(application)
    val videoExports = videoExportStore.jobs
    private val mutableVideoExportCompleted = MutableSharedFlow<VideoExportJob>(extraBufferCapacity = 8)
    val videoExportCompleted = mutableVideoExportCompleted.asSharedFlow()
    private var userHardwareLease: UserHardwareLease? = null
    private var userHardwareWorkload: UserHardwareWorkload? = null
    private val localAnalysisOnboardingStore = LocalAnalysisOnboardingStore(application)
    private val peopleAnalysisTasks = listOf(
        MlTaskType.FaceDetection,
        MlTaskType.FaceEmbeddings,
        MlTaskType.PersonClustering,
    )
    private val contentAnalysisTasks = listOf(MlTaskType.ImageLabels, MlTaskType.Ocr)
    private val qrAnalysisTasks = listOf(MlTaskType.QrCodes)
    private val localAnalysisTasks = peopleAnalysisTasks + contentAnalysisTasks + qrAnalysisTasks
    /** Opt-in "Free up space" analysis; both run under the full-library charging/foreground gate. */
    private val cleanupAnalysisTasks = listOf(MlTaskType.ExactDuplicates, MlTaskType.Similarity)
    private val gallerySettingsRepository = GallerySettingsRepository(application)
    /** PDF Studio's Media panel Photos scope (Phase F item 3): the same [LibrarySettings] the
     * Photos timeline queries with, so excluded folders / archive exclusion stay in sync live. */
    val librarySettings =
        gallerySettingsRepository.settings
            .map { it.library }
            .stateIn(viewModelScope, SharingStarted.Eagerly, com.librestatic.lightforge.core.preferences.LibrarySettings())
    val gallerySettings = gallerySettingsRepository.settings.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        GallerySettings(),
    )

    /** The surface chosen to open on, read once from storage so a cold start does not flash the default. */
    suspend fun startScreen() = gallerySettingsRepository.settings.first().operations.startScreen

    /** First-run wizard flag; null while it is being settled, so nothing flashes before it. */
    val onboardingCompleted = kotlinx.coroutines.flow.flow {
        gallerySettingsRepository.resolveOnboarding()
        // Right after the first-run flag: an upgraded install is told apart from a fresh one by it.
        gallerySettingsRepository.resolveAdvancedStorageDefault()
        emitAll(gallerySettingsRepository.onboardingCompleted)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * Marks the wizard done. [analysis] is null when it was skipped, which leaves the existing
     * local-analysis decision (and its later prompt) untouched.
     */
    fun completeOnboarding(analysis: Set<LocalAnalysisFeature>?) {
        viewModelScope.launch { gallerySettingsRepository.setOnboardingCompleted(true) }
        if (analysis == null) return
        val decision = if (analysis.isEmpty()) LocalAnalysisOnboardingDecision.Declined else LocalAnalysisOnboardingDecision.Accepted
        localAnalysisOnboardingStore.setDecision(decision)
        mutableLocalAnalysisOnboarding.value = decision
        // The wizard only offers these; any other remembered choice (Cleanup) is kept as is.
        val offered = setOf(
            LocalAnalysisFeature.People, LocalAnalysisFeature.Content,
            LocalAnalysisFeature.Pets, LocalAnalysisFeature.Semantic,
        )
        updateLocalAnalysisSwitches(fullLibrary = analysis.isNotEmpty()) { current ->
            val kept = current.remembered - offered
            LocalAnalysisSwitches(
                master = analysis.isNotEmpty() || (current.master && kept.isNotEmpty()),
                remembered = analysis + kept,
            )
        }
    }

    fun reopenOnboarding() {
        viewModelScope.launch { gallerySettingsRepository.setOnboardingCompleted(false) }
    }

    suspend fun restoredVideoPosition(media: TimelineMedia): Long = withContext(Dispatchers.IO) {
        if (!gallerySettings.value.playback.rememberVideoPosition || media.kind != MediaKind.Video) {
            return@withContext 0L
        }
        val dao = runtime.value?.database?.libraryDao() ?: return@withContext 0L
        val saved = dao.videoPlaybackPosition(media.key.volumeName, media.key.mediaStoreId)
            ?: return@withContext 0L
        val restored = VideoResumePolicy.restoredPosition(
            enabled = true,
            positionMillis = saved.positionMillis,
            savedDurationMillis = saved.durationMillis,
            currentDurationMillis = media.durationMillis,
        )
        if (restored == null) {
            dao.deleteVideoPlaybackPosition(media.key.volumeName, media.key.mediaStoreId)
            0L
        } else {
            restored
        }
    }

    fun saveVideoPosition(media: TimelineMedia, positionMillis: Long) {
        if (media.kind != MediaKind.Video) return
        viewModelScope.launch(Dispatchers.IO) {
            val dao = runtime.value?.database?.libraryDao() ?: return@launch
            val duration = media.durationMillis.coerceAtLeast(0L)
            val resumable = VideoResumePolicy.shouldPersist(
                enabled = gallerySettings.value.playback.rememberVideoPosition,
                positionMillis = positionMillis,
                durationMillis = duration,
            )
            if (resumable) {
                dao.upsertVideoPlaybackPosition(
                    VideoPlaybackPositionEntity(
                        volumeName = media.key.volumeName,
                        mediaStoreId = media.key.mediaStoreId,
                        positionMillis = positionMillis,
                        durationMillis = duration,
                        updatedAtMillis = System.currentTimeMillis(),
                    ),
                )
            } else {
                dao.deleteVideoPlaybackPosition(media.key.volumeName, media.key.mediaStoreId)
            }
        }
    }
    private val petSettings = PetCollectionSettings(application)
    /** Search keeps archived items (as the Archive copy promises); tiles badge them from this set. */
    val archivedMediaKeys = runtime.filterNotNull()
        .flatMapLatest { it.database.libraryDao().observeArchivedMediaKeys() }
        .map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
    private val localAnalysisSwitchStore = LocalAnalysisSwitchStore(application)
    /** Single source of truth for the "Use local analysis" master switch and its children. */
    private val mutableLocalAnalysisSwitches = MutableStateFlow(
        localAnalysisSwitchStore.load {
            buildSet {
                if (peopleAnalysisTasks.all(mlScheduler::hasConsent)) add(LocalAnalysisFeature.People)
                if (contentAnalysisTasks.all(mlScheduler::hasConsent)) add(LocalAnalysisFeature.Content)
                if (cleanupAnalysisTasks.all(mlScheduler::hasConsent)) add(LocalAnalysisFeature.Cleanup)
                if (qrAnalysisTasks.all(mlScheduler::hasConsent)) add(LocalAnalysisFeature.QrCodes)
                if (petSettings.isEnabled()) add(LocalAnalysisFeature.Pets)
                if (SemanticModelManager.isEnabled(application)) add(LocalAnalysisFeature.Semantic)
            }
        },
    )
    val localAnalysisSwitches = mutableLocalAnalysisSwitches.asStateFlow()
    private val mutableLocalAnalysisOnboarding = MutableStateFlow(localAnalysisOnboardingStore.decision())
    val localAnalysisOnboarding = mutableLocalAnalysisOnboarding.asStateFlow()
    private val mutableDetectedContentEnabled = MutableStateFlow(
        contentAnalysisTasks.all(mlScheduler::hasConsent),
    )
    val detectedContentEnabled = mutableDetectedContentEnabled.asStateFlow()
    private val mutableCleanupAnalysisEnabled = MutableStateFlow(cleanupAnalysisTasks.all(mlScheduler::hasConsent))
    val cleanupAnalysisEnabled = mutableCleanupAnalysisEnabled.asStateFlow()
    @Volatile private var cleanupGroups: Map<String, ExactDuplicateGroup> = emptyMap()
    /** Re-read whenever Room reports a change to hashes, similarity features or media. */
    private val cleanupKeepRevision = MutableStateFlow(0)
    val cleanup = combine(runtime.filterNotNull(), mutableCleanupAnalysisEnabled, cleanupKeepRevision) { active, enabled, _ -> active to enabled }
        .flatMapLatest { (active, enabled) ->
            val dao = active.database.libraryDao()
            combine(
                CleanupRepository(active.database).summary,
                dao.storageBreakdown(),
                dao.biggestFolders(CleanupStorageFolderLimit),
            ) { summary, categories, folders -> Triple(summary, categories, folders) }
                .map { (summary, categories, folders) -> loadCleanup(active, summary, enabled, categories, folders) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CleanupUiState())
    private val mutableFaceAnalysis = MutableStateFlow(mlScheduler.controlState(MlTaskType.FaceDetection))
    val faceAnalysis = mutableFaceAnalysis.asStateFlow()
    private val mutablePeopleAnalysis = MutableStateFlow(peopleControlState())
    val peopleAnalysis = mutablePeopleAnalysis.asStateFlow()
    private val mutablePetCollectionsEnabled = MutableStateFlow(petSettings.isEnabled())
    val petCollectionsEnabled = mutablePetCollectionsEnabled.asStateFlow()
    private val mutablePetAnalysis = MutableStateFlow(mlScheduler.controlState(MlTaskType.ImageLabels))
    val petAnalysis = mutablePetAnalysis.asStateFlow()
    val faceAnalysisProgress = analysisProgress(
        state = mutablePeopleAnalysis,
        processed = { it.observeFaceDetectionProcessedCount(FaceDetectionMlEngine.ModelVersion) },
        completionTimes = { dao, since -> dao.faceDetectionCompletionTimes(FaceDetectionMlEngine.ModelVersion, since) },
    )
    val petAnalysisProgress = analysisProgress(
        state = mutablePetAnalysis,
        processed = { it.observeLabelProcessedCount(ImageLabelMlEngine.ModelVersion) },
        completionTimes = { dao, since -> dao.labelCompletionTimes(ImageLabelMlEngine.ModelVersion, since) },
    )
    private val petRefreshGeneration = MutableStateFlow(0L)
    /** Null until the first read. */
    internal val loadedPets = combine(runtime.filterNotNull(), petRefreshGeneration) { current, _ -> current }
        .flatMapLatest { PetCollectionRepository(it.database).summary() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val petSummary = loadedPets.filterNotNull().stateIn(viewModelScope, SharingStarted.Eagerly, PetCollectionSummary())
    private val peopleRefreshGeneration = MutableStateFlow(0L)
    private val mutablePeopleRead = MutableStateFlow(false)
    /** False while [peopleSummaries] is only empty because it has not been read. */
    val peopleRead = mutablePeopleRead.asStateFlow()
    val peopleSummaries = combine(runtime.filterNotNull(), peopleRefreshGeneration) { current, _ -> current }
        .flatMapLatest { PeopleRepository(it.database).people() }
        .map { rows -> rows.map(::personCard) }
        .onEach { mutablePeopleRead.value = true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val hiddenPeopleSummaries = combine(runtime.filterNotNull(), peopleRefreshGeneration) { current, _ -> current }
        .flatMapLatest { PeopleRepository(it.database).hiddenPeople() }
        .map { rows -> rows.map(::personCard) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private var personMemberLimit = PersonMemberPageSize
    private val mutableSelectedPerson = MutableStateFlow<PersonCardUi?>(null)
    val selectedPerson = mutableSelectedPerson.asStateFlow()
    private val mutableSelectedPersonMembers = MutableStateFlow<List<PersonMemberCardUi>>(emptyList())
    val selectedPersonMembers = mutableSelectedPersonMembers.asStateFlow()
    private val mutableMe = MutableStateFlow<LocalMeUiState?>(null)
    val me = mutableMe.asStateFlow()
    private var faceProgressJob: Job? = null
    private var detailsJob: Job? = null
    private var peopleProgressJob: Job? = null
    private var petProgressJob: Job? = null
    private val mutableBenchmarkMlRunning = MutableStateFlow(false)
    val benchmarkMlRunning = mutableBenchmarkMlRunning.asStateFlow()
    private var benchmarkMlJob: Job? = null
    private var videoLutLoadJob: Job? = null
    private var videoLutLoadId: Long? = null
    private var searchCursor: com.librestatic.lightforge.core.search.SearchResultCursor? = null
    private var searchJob: Job? = null
    private var searchGeneration = 0L
    private var semanticModelManager: SemanticModelManager? = null
    private var semanticSearchEngine: SemanticSearchEngine? = null
    private val mutableSemanticModels = MutableStateFlow(SemanticModelManagerState())
    val semanticModels = mutableSemanticModels.asStateFlow()
    val engineState = mutableEngineState.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        LibraryEngineState.Starting,
    )
    val access = permissions.access
    // The counter makes a repeated jump to the same day (or to the newest photo) restart the pager.
    private data class TimelineJump(val anchor: TimelineAnchor?, val count: Long = 0)
    private val mutableTimelineJump = MutableStateFlow(TimelineJump(null))
    private var timelinePosition: TimelineAnchor? = null
    private var timelinePositionKnown = false

    /** The rows the Photos grid shows now; null at the newest end. A reload of the same view resumes there. */
    fun onTimelinePositionChange(position: TimelineAnchor?) {
        timelinePosition = position
        timelinePositionKnown = true
    }

    /** Restarts the timeline at [anchor]'s day, or at the newest photo when null. */
    fun jumpTimeline(anchor: TimelineAnchor?) {
        timelinePosition = null
        timelinePositionKnown = false
        mutableTimelineJump.update { TimelineJump(anchor, it.count + 1) }
    }

    /**
     * Media whose trash, restore or delete the user just approved. MediaStore applies it and the
     * index catches up one row at a time, so the grids hide these keys at once instead of letting
     * the items drain out one by one under a still-active selection.
     */
    private val pendingLibraryRemovals = MutableStateFlow<Set<MediaKey>>(emptySet())
    private val pendingTrashRemovals = MutableStateFlow<Set<MediaKey>>(emptySet())
    /** What the library grids hide right now, for counts kept outside this view model. */
    internal val hiddenLibraryItems = pendingLibraryRemovals.asStateFlow()

    private fun <T : Any> Flow<PagingData<T>>.withoutPending(
        pending: MutableStateFlow<Set<MediaKey>>,
        key: (T) -> MediaKey?,
    ): Flow<PagingData<T>> = combine(this, pending) { data, hidden ->
        if (hidden.isEmpty()) data else data.filter { item -> key(item)?.let { it !in hidden } ?: true }
    }

    private fun mediaStoreChanged(): Flow<Unit> = callbackFlow {
        val monitor = MediaStoreChangeMonitor(getApplication<Application>().contentResolver, this, 500L) { trySend(Unit) }
        monitor.start()
        awaitClose { monitor.close() }
    }

    /**
     * Hidden items read live from disk (advanced storage mode), already narrowed to what Photos shows: everything
     * while hidden items are shown, else the folders with the "show even if hidden" rule. Empty with the mode off.
     */
    private val hiddenAnimatedProbe by lazy { HiddenAnimatedProbe(getApplication<Application>().contentResolver) }

    private val hiddenOverlayRows: kotlinx.coroutines.flow.StateFlow<List<com.librestatic.lightforge.core.mediastore.HiddenMediaRow>> by lazy {
        combine(
            advancedStatus.status.map { it.active to it.showHidden }.distinctUntilChanged(),
            gallerySettings.map { it.operations.showEvenIfHidden }.distinctUntilChanged(),
        ) { (active, showAll), rules -> Triple(active, showAll, rules) }
            .flatMapLatest { (active, showAll, rules) ->
                if (!active || (!showAll && rules.isEmpty())) {
                    flowOf(emptyList())
                } else {
                    kotlinx.coroutines.flow.merge(flowOf(Unit), mediaStoreChanged())
                        .mapLatest { advancedStorage.queryHiddenMedia() }
                        .combine(gallerySettings.map { it.library }.distinctUntilChanged()) { rows, library ->
                            val sniff = LibraryFilter.Animated in library.activeFilters()
                            hiddenRowsForTimeline(
                                rows,
                                { row -> row.timelineFacts(animated = sniff && hiddenAnimatedProbe.isAnimated(row)) },
                                showAll, rules, library,
                            )
                        }
                        .flowOn(Dispatchers.IO)
                }
            }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    }

    /** The scanned file behind a hidden item in the Photos timeline, so it can be opened elsewhere. */
    fun hiddenOverlayRow(key: MediaKey): com.librestatic.lightforge.core.mediastore.HiddenMediaRow? =
        hiddenOverlayRows.value.firstOrNull { it.volumeName == key.volumeName && it.mediaStoreId == key.mediaStoreId }

    private val serverPhotos = (application as LightforgeApplication).serverPhotos

    /** Whether Photos has photos of servers. Without them it asks the library exactly what it always did. */
    private val serversShown = serverPhotos.shown.shareIn(viewModelScope, SharingStarted.Eagerly, replay = 1)

    /** The kinds of audio that are among the photos: none unless the person asked for it. */
    private val audioShown = gallerySettings.map { if (it.audio.mixIntoLibrary) it.audio.kinds else emptySet() }.distinctUntilChanged()

    /** What Photos has besides the photos of the device: the ones of servers, and audio. */
    private val mixedIn = combine(serversShown, audioShown, ::Pair).distinctUntilChanged()

    /** The file on its server, or null when it is not in Photos any more. */
    internal suspend fun serverRef(key: MediaKey): com.librestatic.lightforge.feature.remotealbums.RemoteMediaRef? = serverPhotos.ref(key)

    /** The photo of Photos for a file of a server; null when Photos does not show it. */
    internal suspend fun serverPhoto(ref: com.librestatic.lightforge.feature.remotealbums.RemoteMediaRef): TimelineMedia? =
        serverPhotos.item(ref)?.toTimelineMedia()

    val timeline: Flow<PagingData<TimelineEntry>> by lazy {
        combine(gallerySettings.map { it.library }, hiddenOverlayRows, mixedIn) { library, hidden, mixed ->
            Triple(library, hidden.map { it.toOverlayMedia() }, mixed)
        }
            .distinctUntilChanged()
            .flatMapLatest { (library, hidden, mixed) ->
                // A different library view has different rows, so an old jump target no longer applies.
                if (library != previousTimelineLibrary) {
                    previousTimelineLibrary = library
                    mutableTimelineJump.value = TimelineJump(null)
                    timelinePosition = null
                    timelinePositionKnown = false
                }
                // Showing or hiding the hidden items needs a new list. Starting it at the last jump (or the top)
                // dropped the rows on screen and threw the grid to an unrelated day. Selecting must never get
                // here: stacks stay folded, because opening them moved the photos under the finger.
                // Only a date order can be resumed by date.
                val position = timelinePosition
                var resuming = timelinePositionKnown && library.sort == com.librestatic.lightforge.core.preferences.LibrarySort.DateTaken
                mutableTimelineJump.flatMapLatest { (jumped) ->
                    val anchor = if (resuming) position else jumped
                    resuming = false
                    runtime.filterNotNull().flatMapLatest {
                        it.timeline.timeline(
                            ZoneId.systemDefault(),
                            library,
                            collapseStacks = true,
                            anchor = anchor,
                            hidden = hidden,
                            servers = mixed.first,
                            audio = mixed.second,
                        )
                    }
                }
            }.cachedIn(viewModelScope)
            .withoutPending(pendingLibraryRemovals) { (it as? TimelineEntry.Media)?.value?.key }
            .combine(mutableEmptiedDays) { data, emptied ->
                if (emptied.isEmpty()) data else data.filter { entry ->
                    entry !is TimelineEntry.DayHeader || entry.epochDay !in emptied ||
                        entry.granularity != com.librestatic.lightforge.core.model.TimelineGrouping.Day
                }
            }
            .withPendingEditorSaveTiles()
            // The saved rows are there from the first frame; Paging keeps them until the library's first page arrives.
            .let { live ->
                val saved = launchView.photos ?: return@let live
                live.startingWith(fixedPage(saved.rows), viewModelScope)
            }
    }

    /** Keeps the top of Photos for the next launch; called by the timeline whenever it settles. */
    internal suspend fun saveLaunchPhotos(
        rows: List<TimelineEntry>,
        pictures: List<com.librestatic.lightforge.core.thumbnail.ThumbnailRequest>,
        loader: ThumbnailLoader,
    ) {
        if (loader === launchView.loader) return
        suspend fun save(cards: List<com.librestatic.lightforge.core.data.GalleryHighlight>, index: TimelineIndex?) = launchView.save(
            SavedPhotos(rows, index?.days?.map { it.copy(cover = null) }, cards, java.time.LocalDate.now().toEpochDay()),
            pictures + cards.map { it.photosCardRequest() }, loader,
        )
        // Checking a large library takes longer than many visits last. With nothing saved yet the next launch
        // would show the app loading again, so what is on screen now is kept at once, even if it gets cut short.
        if (!launchView.hasPhotos) withContext(kotlinx.coroutines.NonCancellable) { save(highlights.value.cards, timelineIndex.value) }
        // Before the first check the list can still be the one from last time.
        mutableEngineState.first { it == LibraryEngineState.Ready }
        combine(highlights, timelineIndex) { memories, index -> memories to index }
            .debounce(LaunchPhotosSettledMillis)
            .collectLatest { (memories, index) -> save(memories.cards, index) }
    }

    /**
     * Places a placeholder tile right before the source of every background save (see [saveEditorCopyInBackground]).
     * Only the set of saves matters here: progress is read by the tile itself, so a tick never re-submits the page data.
     */
    private fun Flow<PagingData<TimelineEntry>>.withPendingEditorSaveTiles(): Flow<PagingData<TimelineEntry>> =
        combine(
            this,
            mutablePendingEditorSaves.map { saves -> saves.map(PendingEditorSave::toSlot) }.distinctUntilChanged(),
        ) { data, slots ->
            if (slots.isEmpty()) data else {
                val seen = HashSet<MediaKey>()
                data.flatMap { entry -> withPendingSaveTiles(entry, slots, seen) { removePendingEditorSave(it.id) } }
            }
        }
    private var previousTimelineLibrary: com.librestatic.lightforge.core.preferences.LibrarySettings? = null

    /** Days whose every item is hidden while its move to trash settles; their headers hide too. */
    private val mutableEmptiedDays = MutableStateFlow<Set<Long>>(emptySet())

    private suspend fun pendingRemovalRows(keys: Set<MediaKey>) = withContext(Dispatchers.IO) {
        val dao = runtime.value?.database?.libraryDao() ?: return@withContext emptyList()
        keys.mapNotNull { dao.media(it.volumeName, it.mediaStoreId) }
    }

    /** Day histogram behind the timeline scrubber; null when the current sort has no dates. */
    val timelineIndex: kotlinx.coroutines.flow.StateFlow<TimelineIndex?> by lazy {
        combine(gallerySettings.map { it.library }, mixedIn, ::Pair)
            .distinctUntilChanged()
            .flatMapLatest { (library, mixed) ->
                runtime.filterNotNull().flatMapLatest {
                    it.timeline.timelineIndex(library, collapseStacks = true, servers = mixed.first, audio = mixed.second)
                }
            }.combine(pendingLibraryRemovals) { index, hidden -> index to hidden }
            .mapLatest { (index, hidden) ->
                val visible = if (index == null || hidden.isEmpty()) VisibleTimelineIndex(index, emptySet())
                else index.withoutHidden(pendingRemovalRows(hidden), ZoneId.systemDefault())
                mutableEmptiedDays.value = visible.emptiedDays
                visible.index
            }.stateIn(viewModelScope, SharingStarted.Eagerly, launchView.photos?.index())
    }
    private val mutableBackupRecovery = MutableStateFlow(BackupRecoveryUiState())
    val backupRecovery = mutableBackupRecovery.asStateFlow()
    private var backupRecoveryJob: Job? = null

    fun recoverIncompleteBackups() {
        if (backupRecoveryJob?.isActive == true) return
        val active = runtime.value ?: return
        backupRecoveryJob = viewModelScope.launch {
            mutableBackupRecovery.value = BackupRecoveryUiState(working = true)
            try {
                val result = GalleryRestoreMediaSession.recover(
                    getApplication<Application>(),
                    com.librestatic.lightforge.feature.settings.LocalBackupTaskStore(getApplication<Application>()).retainedGalleryOperations() +
                        GalleryLocalSharingImportPort.retainedOperations(getApplication<Application>()),
                ) {
                    active.database.galleryRestoreReceiptDao().get(it) != null
                }
                mutableBackupRecovery.value = BackupRecoveryUiState(removed = result.removed, retained = result.retained)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { mutableBackupRecovery.value = BackupRecoveryUiState(failed = true) }
        }
    }

    val organizationBackup = runtime.map { it?.organizationBackup }.stateIn(
        viewModelScope, SharingStarted.Eagerly, null,
    )
    private val thumbnailEpoch = MutableStateFlow(0L)
    val thumbnailLoader = combine(runtime, thumbnailEpoch) { active, _ -> active?.thumbnails ?: launchView.loader }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        launchView.loader,
    )
    // Reuse the complete folder picker query to detect collisions across paging boundaries.
    private val physicalRows = runtime.filterNotNull()
        .flatMapLatest { active -> active.database.libraryDao().physicalAlbumOptions().map { active.albums to it } }
        .shareIn(viewModelScope, SharingStarted.Eagerly, replay = 1)
    /** Items the grids already hide and the index still counts, per album. */
    internal val hiddenAlbumItems = runtime.filterNotNull()
        .flatMapLatest { it.albums.hiddenItemCounts(pendingLibraryRemovals) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    val physicalAlbums: Flow<PagingData<AlbumSummary>> = physicalRows
        .map { (albums, rows) -> albums to com.librestatic.lightforge.core.data.duplicateAlbumNames(rows) }
        .distinctUntilChanged()
        .flatMapLatest { (albums, duplicates) -> albums.physicalAlbums(duplicates) }
        .cachedIn(viewModelScope)
        .withoutHidden(hiddenAlbumItems)
        .withAudioAlbums(
            combine(runtime.filterNotNull(), audioShown, ::Pair).flatMapLatest { (active, kinds) -> audioAlbums(active.database, kinds) },
        )
    val galleryFolderOptions = physicalRows.map { it.second }
        .map { rows ->
            rows.filter(PhysicalAlbumRow::isAvailable).map { row ->
                GalleryFolderOption(
                    volumeName = row.volumeName,
                    bucketId = row.bucketId,
                    relativePath = row.relativePath,
                    displayName = row.displayName ?: row.bucketId.toString(),
                    itemCount = row.itemCount,
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val virtualAlbums: Flow<PagingData<AlbumSummary>> = runtime.filterNotNull()
        .flatMapLatest { it.albums.virtualAlbums() }
        .cachedIn(viewModelScope)
        .withoutHidden(hiddenAlbumItems)
    val trash: Flow<PagingData<TimelineMedia>> = runtime.filterNotNull()
        .flatMapLatest { it.trash.trash() }
        .cachedIn(viewModelScope)
        .withoutPending(pendingTrashRemovals) { it.key }
    val trashCount = runtime.filterNotNull().flatMapLatest { it.trash.countFlow() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0L)
    val archive: Flow<PagingData<TimelineMedia>> = combine(runtime.filterNotNull(), serversShown, ::Pair)
        .flatMapLatest { (active, servers) -> active.archive.media(servers) }
        .cachedIn(viewModelScope)
        .withoutPending(pendingLibraryRemovals) { it.key }
    val memoryExclusionRepository = runtime.map { active ->
        active?.let { com.librestatic.lightforge.core.data.MemoryExclusionRepository(it.database) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val smartAlbumRepository = runtime.map { active ->
        active?.let { com.librestatic.lightforge.core.data.GallerySmartAlbumRepository(it.database) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val photoStackRepository = runtime.map { active ->
        active?.let { com.librestatic.lightforge.core.data.GalleryPhotoStackRepository(it.database) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val burstStackSync = BurstStackSync(viewModelScope, photoStackRepository, gallerySettingsRepository)

    fun setGroupBurstsAutomatically(enabled: Boolean) {
        viewModelScope.launch {
            gallerySettingsRepository.update { it.copy(library = it.library.copy(groupBurstsAutomatically = enabled)) }
        }
    }

    suspend fun createSelectedPhotoStack(): String? {
        val selected = mutableSelection.value as? SelectionSpec.Explicit ?: return null
        if (selected.keys.size < 2 || selectedPdfSources().isEmpty()) return null
        val repo = photoStackRepository.value ?: return null
        return try {
            val id = repo.create(selected.keys.toList())
            if (mutableSelection.value == selected) clearSelection()
            id
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { null }
    }

    /** The viewer's changes to the stack on screen. */
    internal val viewerStacks = ViewerStackController(
        viewModelScope, GalleryPhotoStackEdits { photoStackRepository.value }, ::showChangedStack,
    )

    private fun showChangedStack(moveTo: TimelineMedia?, from: MediaKey?) {
        val current = mutableCurrentMedia.value ?: return
        if (moveTo != null && current.key == from) selectViewerMedia(moveTo, forceWindowReload = true)
        else reloadViewerWindow(current)
    }

    /** Groups the selection and leaves the person where they are; the snackbar offers to look at the stack. */
    fun stackSelection() {
        val count = mutableSelectionCount.value.toInt()
        viewModelScope.launch {
            val id = createSelectedPhotoStack()
            viewerStacks.notify(if (id == null) PhotoStackNotice.CreateFailed else PhotoStackNotice.Created(id, count))
        }
    }

    /** The photos of a stack that are still in the library, in its own order. */
    fun stackPhotos(id: String): Flow<List<TimelineMedia>> =
        photoStackRepository.filterNotNull().flatMapLatest { it.photos(id) }
            .combine(pendingLibraryRemovals) { photos, hidden -> photos.filterNot { it.key in hidden } }

    fun selectAllOfStack(id: String) {
        viewModelScope.launch { stackPhotos(id).first().forEach { setMediaSelected(it, true) } }
    }

    /** Shows a stack in the viewer at its main photo. False when none of its photos can be shown now. */
    suspend fun openPhotoStack(id: String): Boolean {
        val active = runtime.value ?: return false
        val photo = photoStackRepository.value?.openingPhoto(id) ?: return false
        // A filtered library may leave the stack out; then it opens among all the photos.
        val library = currentLibraryQuery()
        val query = if (active.viewerMedia.stackOf(library, photo.key) != null) library
            else MediaQuery(archiveMode = MediaQuery.ArchiveMode.Include)
        openMedia(photo, query)
        return true
    }

    /** Goes back to the viewer after the Stacks surface; false when there is nothing left to show there. */
    suspend fun reopenViewerAfterStacks(stackId: String?): Boolean {
        val current = mutableCurrentMedia.value ?: return false
        val left = if (stackId == null) emptyList() else stackPhotos(stackId).first()
        val next = left.firstOrNull { it.key == current.key }
            ?: current.takeIf { photo ->
                val row = runtime.value?.database?.libraryDao()?.media(photo.key.volumeName, photo.key.mediaStoreId)
                row != null && row.isAccessible && !row.isTrashed && photo.key !in pendingLibraryRemovals.value
            }
            ?: left.firstOrNull()
            ?: return false
        selectViewerMedia(next, forceWindowReload = true)
        return true
    }

    /** Moves every photo of [stack] but [keep] to the trash, with the same request and undo as any other move. */
    fun trashStackExcept(stack: ViewerStack, keep: MediaKey) {
        val targets = stack.othersThan(keep).map { MediaActionTarget(it.key, it.kind) }
        if (targets.isEmpty()) return
        beginTargetsAction(targets, MediaAction.Trash(true), canWaitForUndo = viewerQuery.scope.hidesTrashedAtOnce())
    }

    fun viewerNeighbourAfterTrash(media: TimelineMedia): TimelineMedia? = mutableViewerState.value.let { viewer ->
        viewerNeighbourAfterRemoval(viewer.items, viewer.stacks.holding(media.key), media.key)
    }

    val documentRepository = runtime.map { active ->
        active?.let { com.librestatic.lightforge.core.data.GalleryDocumentRepository(it.database) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    /** PDF Studio's Media panel Photos scope (Phase F item 3), so it can query the SAME
     * isAccessible/isTrashed/archive/excluded-folder-filtered set the Photos timeline itself
     * uses, instead of unfiltered MediaStore. */
    val queryMediaRepository = runtime.map { active ->
        active?.let { com.librestatic.lightforge.core.data.GalleryQueryMediaRepository(it.database) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val documentCount = runtime.filterNotNull().flatMapLatest {
        com.librestatic.lightforge.core.data.GalleryDocumentRepository(it.database).count()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, 0L)

    /** Photos with a stored QR code behind the Collections shortcut; zero while the QR switch is off. */
    val qrPhotoCount = combine(
        runtime.filterNotNull().flatMapLatest { it.database.libraryDao().observeQrPhotoCount() },
        localAnalysisSwitches.map { it.isActive(LocalAnalysisFeature.QrCodes) }.distinctUntilChanged(),
    ) { count, enabled -> if (enabled) count else 0L }.stateIn(viewModelScope, SharingStarted.Eagerly, 0L)

    suspend fun organizeSelectedDocuments(): Boolean {
        val selected = mutableSelection.value as? SelectionSpec.Explicit ?: return false
        if (selectedPdfSources().isEmpty()) return false
        val repository = documentRepository.value ?: return false
        return try {
            repository.classify(selected.keys.toList(), com.librestatic.lightforge.core.data.DocumentCategory.Other)
            if (mutableSelection.value == selected) clearSelection()
            true
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { false }
    }

    /** Null until it has been counted. */
    val archiveTotal = combine(runtime.filterNotNull(), serversShown, ::Pair)
        .flatMapLatest { (active, servers) ->
            if (servers) active.archive.count().combine(active.serverItems.archivedCount()) { device, server -> device + server }
            else active.archive.count()
        }
        .stateIn<Long?>(viewModelScope, SharingStarted.Eagerly, null)
    val archiveCount = archiveTotal.map { it ?: 0L }.stateIn(viewModelScope, SharingStarted.Eagerly, 0L)
    val activity = runtime.filterNotNull().flatMapLatest { it.activity.latest() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList<GalleryActivityEvent>())
    internal val highlights = memoryCards(
        shown = gallerySettingsRepository.settings.map { it.thumbnails.showMemories },
        hidden = gallerySettingsRepository.hiddenMemoryCards,
        library = runtime.map { it?.highlights },
        saved = launchView.photos?.highlightsOn().orEmpty(),
        scope = viewModelScope,
    )
    private val mutableSelectedHighlight = MutableStateFlow<GalleryHighlight?>(null)
    val selectedHighlight = mutableSelectedHighlight.asStateFlow()
    internal val highlightPages = mutableSelectedHighlight.pagesByKey(viewModelScope) { highlight, scope ->
        runtime.filterNotNull()
            .flatMapLatest { it.queryMedia.media(highlight.query) }
            .cachedIn(scope)
            .withoutPending(pendingLibraryRemovals) { it.key }
    }
    /** Null until the first read. */
    internal val loadedMoments = runtime.filterNotNull().flatMapLatest { it.moments.summaries() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val momentSummaries = loadedMoments.map { it.orEmpty() }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    internal val albumListings = AlbumListings<TimelineMedia>(
        viewModelScope,
        media = { request, scope ->
            runtime.filterNotNull()
                .flatMapLatest { active ->
                    flowOf(request).withShuffle { it.sort }.flatMapLatest { (wanted, seed) ->
                        active.albums.media(wanted.key, wanted.filter, wanted.sort, seed, jumping = true)
                    }
                }.cachedIn(scope)
                .withoutPending(pendingLibraryRemovals) { it.key }
        },
        days = { request -> albumRepository.flatMapLatest { it.mediaDays(request.key, request.filter, request.sort) } },
        saved = { request ->
            folderViews.read(request)?.let { view ->
                AlbumSaved(fixedPage(view.rows.filterNot { it.key in pendingLibraryRemovals.value }), view.days)
            }
        },
    )
    private val mutableCurrentMedia = MutableStateFlow<TimelineMedia?>(null)
    val currentMedia = mutableCurrentMedia.asStateFlow()
    private val mutableViewerState = MutableStateFlow(ViewerUiState())
    val viewerState = mutableViewerState.asStateFlow()
    private var viewerQuery = MediaQuery()
    private var viewerWindowJob: Job? = null
    private val mutableSelectedAlbum = MutableStateFlow<AlbumSummary?>(null)
    val selectedAlbum = mutableSelectedAlbum.asStateFlow()
    private val openAlbumCount = MutableStateFlow<LiveAlbumCount?>(null)

    init {
        // The open album was a snapshot of the list row; keep its count live so the top bar follows
        // a move to trash, an undo or new items without leaving the album.
        viewModelScope.launch {
            runtime.filterNotNull()
                .flatMapLatest { active ->
                    openAlbumCounts(mutableSelectedAlbum.map { it?.key }) { active.albums.itemCount(it, pendingLibraryRemovals) }
                }
                .collect { live ->
                    openAlbumCount.value = live
                    mutableSelectedAlbum.update { it?.withLiveCount(live) }
                }
        }
    }
    private val restoredCreationState = CreationRestoreSnapshot.validatedOrNull(savedStateHandle.get<Any>(CreationStateKey))
    private val mutableSelection = MutableStateFlow<SelectionSpec>(restoredCreationState?.selection?.selection ?: SelectionSpec.explicit())
    val selection = mutableSelection.asStateFlow()
    private var selectionRevision = 0L
    private val mutableSelectionCount = MutableStateFlow(restoredCreationState?.selection?.count ?: 0L)
    /** How many of them are on servers when everything is selected; hand-picked ones are counted from their keys. */
    private val selectedOnServers = MutableStateFlow(0L)
    val selectionCount = mutableSelectionCount.asStateFlow()
    /**
     * What the actions on a selection get. Never something of a server, so that none of those actions can take its
     * number for the one of a file of the device.
     */
    private val explicitTargets = DeviceTargets().apply {
        restoredCreationState?.selection?.targets?.forEach { set(it.key, it) }
    }
    private var pendingRestoredViewer = restoredCreationState?.viewer
    private val mutableViewerRestoreSnapshot = MutableStateFlow(pendingRestoredViewer)
    val viewerRestoreSnapshot = mutableViewerRestoreSnapshot.asStateFlow()
    private val mutableViewerSourceChecking = MutableStateFlow(pendingRestoredViewer != null)
    val viewerSourceChecking = mutableViewerSourceChecking.asStateFlow()
    private val mutableViewerRecovered = MutableStateFlow(false)
    val viewerRecovered = mutableViewerRecovered.asStateFlow()
    private val viewerRestoreEpoch = MemoryVideoRequestEpoch()
    private var viewerSnapshotJob: Job? = null
    private val mutablePhotoState = MutableStateFlow<PhotoLoadState?>(null)
    val photoState = mutablePhotoState.asStateFlow()
    private val mutableAdjacentPhotoStates =
        MutableStateFlow<Map<MediaKey, PhotoLoadState.Ready>>(emptyMap())
    val adjacentPhotoStates = mutableAdjacentPhotoStates.asStateFlow()
    private val mutableCheapDetails = MutableStateFlow<CheapMediaDetails?>(null)
    val cheapDetails = mutableCheapDetails.asStateFlow()
    private val mutableExifDetails = MutableStateFlow<ExifLoadResult?>(null)
    val exifDetails = mutableExifDetails.asStateFlow()
    private val mutableTechnicalDetails = MutableStateFlow<TechnicalMediaDetails?>(null)
    val technicalDetails = mutableTechnicalDetails.asStateFlow()
    private val mutableDetectedText = MutableStateFlow<String?>(null)
    val detectedText = mutableDetectedText.asStateFlow()
    private val mutableSystemAction = MutableStateFlow(savedStateHandle[ActionStateKey] as? MediaActionSnapshot)
    val systemAction = mutableSystemAction.asStateFlow()
    private val mutableActionLaunches = MutableSharedFlow<MediaActionLaunch>(extraBufferCapacity = 1)
    val actionLaunches = mutableActionLaunches.asSharedFlow()

    /** Offers an undo for the latest approved move to trash; the deferred advanced-mode folder clean-up rides on it. */
    private val trashUndo = TrashUndoController(
        viewModelScope,
        onWindowClosed = { targets -> settleHeldTrash(targets.mapTo(HashSet()) { it.key }) },
    ) { parents -> advancedOperations.deleteEmptyParents(parents) }
    val trashUndoOffer = trashUndo.offer

    fun undoTrash(offerId: Long) {
        val targets = trashUndo.undo(offerId) ?: return
        val keys = targets.mapTo(HashSet()) { it.key }
        // Shown again before the system is even asked: a held item never left the index.
        showUndoneTrash(keys)
        val hints = trashHintsJob
        if (hints == null || hints.isCompleted) restoreUndoneTrash(targets, keys)
        // Restoring before the trash hints land could let a late hint write the old state back.
        else viewModelScope.launch { hints.join(); restoreUndoneTrash(targets, keys) }
    }

    private fun restoreUndoneTrash(targets: List<MediaActionTarget>, keys: Set<MediaKey>) {
        val started = runCatching { beginTargetsAction(targets, MediaAction.Trash(false)) }
            .onFailure { Log.w(LibraryLogTag, "Undo of a move to trash could not start", it) }.getOrDefault(false)
        // Not started: the items are still in the trash, so the index must say so.
        if (!started) settleHeldTrash(keys)
    }

    private fun showUndoneTrash(keys: Set<MediaKey>) {
        allowSaved(keys)
        pendingLibraryRemovals.update { it - keys }
        searchHitsBeforeTrash?.let { (after, before) ->
            mutableSearch.update { state -> if (state.hits === after) state.copy(hits = before) else state }
        }
        searchHitsBeforeTrash = null
        viewerTrashedKeys.removeAll(keys)
        showUndoneTrashInViewer()
    }

    /** Puts undone items back between the neighbours of the photo on screen. */
    private fun showUndoneTrashInViewer() {
        val current = mutableCurrentMedia.value ?: return
        if (mutableViewerState.value.items.any { it.key == current.key }) reloadViewerWindow(current)
    }

    /** Items inside their undo window: the grids hide them and the index does not know yet (see HeldTrashIndexStore). */
    private val heldTrash = HashSet<MediaKey>()
    private val heldTrashJournal by lazy { HeldTrashJournal(getApplication<Application>()) }
    private var trashCanWaitForUndo = false
    /** Whether the move to trash being asked for leaves part of a stack; read while the system asks. */
    private var trashSplitsStack: kotlinx.coroutines.Deferred<Boolean>? = null
    private var searchHitsBeforeTrash: Pair<List<MediaSearchHit>, List<MediaSearchHit>>? = null

    private fun holdTrash(keys: Set<MediaKey>) {
        val store = runtime.value?.indexStore ?: return
        store.hold(keys)
        heldTrash += keys
        heldTrashJournal.add(keys)
    }

    /** Lets the index read what really happened to [keys]; returns those that were held. */
    private fun releaseHeldTrash(keys: Set<MediaKey>): Set<MediaKey> {
        val released = keys.filterTo(HashSet()) { it in heldTrash }
        if (released.isEmpty()) return released
        heldTrash -= released
        runtime.value?.indexStore?.release(released)
        return released
    }

    fun settleHeldTrash() = settleHeldTrash(heldTrash.toSet())

    private fun settleHeldTrash(keys: Set<MediaKey>) {
        val released = releaseHeldTrash(keys)
        if (released.isEmpty()) return
        viewModelScope.launch {
            runtime.value?.synchronizer?.applyRowHints(released.toList())
            heldTrashJournal.remove(released)
            releasePendingRemovals(listOf(pendingLibraryRemovals), released)
            refreshWidget()
        }
    }
    private var trashHintsJob: Job? = null

    private val mutableHardwareVolumeKeys = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val hardwareVolumeKeys = mutableHardwareVolumeKeys.asSharedFlow()
    private var currentSystemCoordinator: MediaStoreActionCoordinator? = null
    private var handledSystemRequestId: Long? = null
    private var pendingWriteMutation: PendingWriteMutation? = savedStateHandle[WriteMutationStateKey]
    private var photoJob: Job? = null
    private var adjacentPhotoJob: Job? = null
    private var photoEditorJob: Job? = null
    private var photoExperimentalJob: Job? = null
    /** Keeps the downloaded inpainting model compiled while a photo editor is open. */
    private var photoInpainting: InpaintingSession? = null
    private var photoEditorOpenGeneration = 0L
    private var photoAutoEnhancementJob: Job? = null
    private var photoAutoEnhancementGeneration = 0L
    private var photoRecipeJob: Job? = null
    /** Pending discards by photo: reopening one waits for its own, never for another's. */
    private val photoRecipeDiscardJobs = mutableMapOf<MediaKey, Job>()
    private var rawPreviewJob: Job? = null
    private var photoGradeController: PhotoEditorGradeController? = null
    private var photoLookThumbnailJob: Job? = null
    private var photoCustomLookJob: Job? = null
    private var photoAutoStraightenJob: Job? = null
    private val photoCustomLookStore by lazy {
        PhotoCustomLookStore(java.io.File(getApplication<Application>().filesDir, "photo-filters"))
    }
    /** The one renderer for preview, save copy and export, so the saved copy matches the preview. */
    private val photoRenderer: PhotoImageRenderer by lazy {
        PhotoImageRenderer(
            getApplication<Application>().contentResolver,
            grader = PhotoGraders.default(getApplication<Application>()),
            lookResolver = ::resolvePhotoLook,
        )
    }
    private var rawPreviewSession: RawPreviewSession? = null
    private var rawPreviewRequests: Channel<RawPreviewRequest>? = null
    private var rawPreviewGeneration = 0L
    /** Camera framing the editor's "original" comparison preview was developed with. */
    private var rawOriginalFraming: Boolean? = null
    private var rawCropToolActive = false
    private var rawPreviewProfile: RawPreviewProfile? = null
    private var videoEditorJob: Job? = null
    private var videoRecipeJob: Job? = null
    private val videoRecipeDiscardJobs = mutableMapOf<MediaKey, Job>()
    private val editorRefusalChannel = Channel<EditorRefused>(Channel.CONFLATED)
    internal val editorRefusals = editorRefusalChannel.receiveAsFlow()
    private var videoEditorOpenGeneration = 0L
    private var videoAnnotationTrackingJob: Job? = null
    private val videoAnnotationTrackingEpoch = MemoryVideoRequestEpoch()
    private val videoAnnotationUndo = ArrayDeque<List<VideoAnnotationLayer>>()
    private val videoAnnotationRedo = ArrayDeque<List<VideoAnnotationLayer>>()
    /** Layer id and time of the last slider-style edit, so a burst of updates is one undo step. */
    private var videoAnnotationCoalesce: Pair<String, Long>? = null
    private val videoEditHistory = VideoEditHistory()
    private var videoHistoryApplying: VideoEditRecipe? = null
    private var slowMotionSaveJob: Job? = null
    private var bulkCursor: BulkCursor? = savedStateHandle[BulkStateKey]
    private var favoriteImportCursor: FavoriteImportCursor? = savedStateHandle[FavoriteImportStateKey]
    private var externalOpenGeneration = 0L
    private var pendingRestoredExternalVideoEditor = restoredCreationState?.externalVideoEditor
    private var externalVideoEditorSnapshot = pendingRestoredExternalVideoEditor
    private var externalVideoAccessJob: Job? = null
    private val mutableExternalMedia = MutableStateFlow<ExternalMedia?>(pendingRestoredExternalVideoEditor?.source?.toExternalMedia())
    val externalMedia = mutableExternalMedia.asStateFlow()
    private val mutableExternalPhotoState = MutableStateFlow<PhotoLoadState?>(null)
    val externalPhotoState = mutableExternalPhotoState.asStateFlow()
    private val mutableExternalSaved = MutableSharedFlow<Uri>(extraBufferCapacity = 1)
    val externalSaved = mutableExternalSaved.asSharedFlow()
    private val mutablePhotoEditor = MutableStateFlow<PhotoEditorSession?>(null)
    val photoEditor = mutablePhotoEditor.asStateFlow()
    private val mutablePhotoEditorOpening = MutableStateFlow(false)
    val photoEditorOpening = mutablePhotoEditorOpening.asStateFlow()
    private val mutableVideoEditor = MutableStateFlow<VideoEditorSession?>(null)
    // Records a history step whenever the editor's recipe changes, so every setter is undoable
    // without each one having to remember to snapshot itself.
    private val videoHistoryTracker = viewModelScope.launch {
        var previous: VideoEditorSession? = null
        mutableVideoEditor.collect { current ->
            trackVideoHistory(previous, current)
            previous = current
        }
    }
    val videoEditor = mutableVideoEditor.asStateFlow()
    private var pendingRestoredVideoEditor = restoredCreationState?.videoEditor
    private var videoEditorSnapshot = pendingRestoredVideoEditor
    private val mutableVideoEditorSessionId = MutableStateFlow(pendingRestoredVideoEditor?.id ?: pendingRestoredExternalVideoEditor?.id)
    val videoEditorSessionId = mutableVideoEditorSessionId.asStateFlow()
    private val mutableVideoEditorOpening = MutableStateFlow(pendingRestoredVideoEditor != null || pendingRestoredExternalVideoEditor != null)
    val videoEditorOpening = mutableVideoEditorOpening.asStateFlow()
    private val mutableEditorCopyOpened = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val editorCopyOpened = mutableEditorCopyOpened.asSharedFlow()
    private val mutableEditorCopyNotice = MutableSharedFlow<String>(extraBufferCapacity = 1)
    /** Localized notices about lossy fallbacks in a copy that was just saved and opened. */
    val editorCopyNotice = mutableEditorCopyNotice.asSharedFlow()
    private val nextPendingEditorSaveId = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
    private val mutablePendingEditorSaves = MutableStateFlow<List<PendingEditorSave>>(emptyList())
    private val pendingPhotoSaves = PendingPhotoSaves(application)
    internal val pendingWork = PendingWork.of(application)
    private val videoExportMaker = VideoExportMaker(application, pendingWork)
    private val quickVideoSaves = QuickVideoSaves(application)
    private var quickVideoSaveKey: String? = null
    private val photoSaveMaker = PhotoSaveMaker(application, { photoRenderer }, pendingWork::ensureSpace)
    /** The copy the photo editor is covered by, until it is done or the person leaves it in the background. */
    private var photoSaveOnScreen: PhotoSaveRun? = null
    /** Edited copies being saved in the background; each has a placeholder tile in Photos until it is done. */
    val pendingEditorSaves = mutablePendingEditorSaves.asStateFlow()
    private val mutableSavedVideoFrame = MutableSharedFlow<VideoFrameSaveResult>(extraBufferCapacity = 1)
    /** One event per [saveVideoFrame] / [saveVideoEditorFrame]: the saved still or the failure. */
    val savedVideoFrame = mutableSavedVideoFrame.asSharedFlow()
    private var videoFrameJob: Job? = null
    private val mutableQuickSlowMotionSave = MutableStateFlow(QuickSlowMotionSaveState())
    val quickSlowMotionSave = mutableQuickSlowMotionSave.asStateFlow()
    private val mutableSanitizedShare = MutableSharedFlow<Intent>(extraBufferCapacity = 1)
    val sanitizedShare = mutableSanitizedShare.asSharedFlow()
    private val mutableShareError = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val shareError = mutableShareError.asSharedFlow()
    val backupTaskController = GalleryBackupTaskWorker.controller(application)
    private val mutableRemoteBackupController = MutableStateFlow<com.librestatic.lightforge.feature.remotebackup.RemoteBackupController?>(null)
    val remoteBackupController = mutableRemoteBackupController.asStateFlow()
    private val mutableLocalSharingController = MutableStateFlow<com.librestatic.lightforge.feature.localsharing.LocalSharingController?>(null)
    val localSharingController = mutableLocalSharingController.asStateFlow()
    private val mutablePetIdentityRepository = MutableStateFlow<com.librestatic.lightforge.feature.petrecognition.PetIdentityRepository?>(null)
    val petIdentityRepository = mutablePetIdentityRepository.asStateFlow()
    /**
     * Individual-pet analysis progress; null while it is off or its model is missing. Room stamps carry no
     * time, so completion times are sampled here from processed-count increments (bounded to [PetIdentityEtaSamples]).
     */
    val petIdentityProgress: StateFlow<AnalysisProgress?> = mutablePetIdentityRepository.filterNotNull()
        .flatMapLatest { repository ->
            repository.summary.map { it.enabled }.distinctUntilChanged().flatMapLatest { enabled ->
                val installed = enabled && com.librestatic.lightforge.feature.petrecognition.PetModelStore(getApplication()).installed()
                if (!installed) flowOf<AnalysisProgress?>(null) else {
                    val stamps = ArrayDeque<Long>()
                    var last = -1L
                    com.librestatic.lightforge.feature.petrecognition.PetIdentityAnalysisRunner
                        .identityProgress(getApplication(), repository)
                        .map { progress ->
                            val now = System.currentTimeMillis()
                            if (last >= 0 && progress.processed > last) {
                                repeat((progress.processed - last).coerceAtMost(PetIdentityEtaSamples.toLong()).toInt()) { stamps.addLast(now) }
                            }
                            last = progress.processed
                            while (stamps.size > PetIdentityEtaSamples || (stamps.isNotEmpty() && stamps.first() < now - AnalysisEta.WindowMillis)) stamps.removeFirst()
                            AnalysisProgress.of(progress.processed, progress.total, progress.running, null, stamps.toList(), now)
                        }
                }
            }
        }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    /** Suggested groups are an embedding scan, so they are recomputed at most every few seconds and only while observed. */
    private val petSuggestedGroupCount: Flow<Int> = mutablePetIdentityRepository.filterNotNull()
        .flatMapLatest { repository ->
            repository.summary.conflate().map { summary ->
                val fingerprint = summary.modelFingerprint
                val count = if (!summary.enabled || fingerprint == null) 0 else {
                    runCatching { com.librestatic.lightforge.feature.petrecognition.PetGroupSuggestions.load(repository, fingerprint).size }.getOrDefault(0)
                }
                delay(10_000)
                count
            }
        }
        .flowOn(Dispatchers.Default)
    /** The "Individual pets" row on the Local analysis settings page. */
    val petIdentitySettings: StateFlow<PetIdentitySettingsUi> = mutablePetIdentityRepository.filterNotNull()
        .flatMapLatest { repository ->
            combine(repository.summary, petIdentityProgress, petSuggestedGroupCount.onStart { emit(0) }) { summary, progress, groups ->
                PetIdentitySettingsUi(
                    enabled = summary.enabled,
                    identityCount = summary.identityCount,
                    suggestedGroups = groups,
                    photosWithPets = summary.observationCount,
                    progress = progress,
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PetIdentitySettingsUi())
    /** Whether Photos shows its indexing/analysis status cards. */
    val showLibraryStatus: StateFlow<Boolean> = gallerySettingsRepository.settings
        .map { it.analysis.showLibraryStatus }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)
    /** Whole-library item count for the Photos status card; the timeline index follows the active filter. */
    val libraryItemCount: StateFlow<Long?> by lazy {
        runtime.filterNotNull().flatMapLatest { it.database.libraryDao().observeLibraryItemCount() }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }
    val ownSyncController = GalleryOwnSyncWorker.controller(application)
    val offlinePlacesController = GalleryOfflinePlacesWorker.controller(application)
    private val mutablePlacesSource = MutableStateFlow<GalleryPlacesSource?>(null)
    internal val placesSource = mutablePlacesSource.asStateFlow()

    fun openPlacePhoto(key: MediaKey) {
        viewModelScope.launch {
            val active=runtime.value ?: return@launch
            if (mutablePlacesSource.value?.hasLocationAccess()!=true) return@launch
            val row=active.database.libraryDao().media(key.volumeName,key.mediaStoreId) ?: return@launch
            if (!row.isAccessible || row.isTrashed || row.mediaType !in listOf(1,3)) return@launch
            openMedia(row.toTimelineMedia())
        }
    }
    suspend fun placeThumbnail(key: MediaKey, sizePx: Int): android.graphics.Bitmap? {
        val active=runtime.value ?: return null
        if(mutablePlacesSource.value?.hasLocationAccess()!=true) return null
        val row=active.database.libraryDao().media(key.volumeName,key.mediaStoreId) ?: return null
        if(!row.isAccessible || row.isTrashed) return null
        return try { active.thumbnails.load(com.librestatic.lightforge.core.thumbnail.ThumbnailRequest(key,row.generationModified,sizePx,sizePx)) }
        catch(cancelled: CancellationException) { throw cancelled }
        catch(_: Exception) { null }
    }


    val momentRepository = runtime.map { it?.moments }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Album folders for [AlbumFolderViewModel]; built on the active database, null until it is open. */
    val albumFolderRepository: Flow<com.librestatic.lightforge.core.data.AlbumFolderRepository?> =
        runtime.map { it?.database?.let { db -> com.librestatic.lightforge.core.data.AlbumFolderRepository(db) } }

    private val momentTitleGazetteer by lazy {
        com.librestatic.lightforge.feature.places.OfflineGazetteer(com.librestatic.lightforge.feature.places.BundledGazetteer.load())
    }

    private val placeWording = MutableStateFlow(PlaceWording.of(application))

    /** Names places in the language of [context]; this object outlives the activity a language change recreates. */
    fun showPlacesIn(context: Context) { placeWording.value = PlaceWording.of(context) }

    /** No new GPS reads: only current, permission-authorized cached EXIF from visible members. */
    fun momentPlaceLabel(momentId: String): kotlinx.coroutines.flow.Flow<String?> =
        combine(runtime, access, placeWording) { current, permission, wording -> Triple(current, permission.unredactedLocation, wording) }
            .flatMapLatest { (current, allowed, wording) ->
                if (current == null || !allowed) kotlinx.coroutines.flow.flowOf(null)
                else current.database.momentDao().observeLocation(momentId).map { location ->
                    location?.let { momentTitleGazetteer.reverseGeocode(it.latitude, it.longitude) }
                        // The bundled catalogue is sparse. A distant nearest city is not a place label.
                        ?.takeIf { it.distanceKm <= 25.0 }?.city?.let(wording.names::city)
                }
            }.distinctUntilChanged()

    /**
     * Search-tab shortcuts from local indexes (named people, geotagged places, content types).
     * Null until the first build, so the screen shows its static presets meanwhile. Only collected
     * while Search is on screen; the repository rebuilds on library changes, not per frame.
     */
    val searchSuggestions: StateFlow<com.librestatic.lightforge.core.search.SearchSuggestions?> =
        combine(runtime.filterNotNull(), placeWording) { active, wording -> active to wording }.flatMapLatest { (active, wording) ->
            val people = PeopleRepository(active.database).people().map { rows ->
                com.librestatic.lightforge.core.search.namedPeople(
                    rows.map { com.librestatic.lightforge.core.search.PersonCandidate(it.cluster.clusterId, it.cluster.displayName, it.visibleMemberCount) },
                )
            }
            com.librestatic.lightforge.core.data.SearchSuggestionsRepository(active.database).suggestions(
                people = people,
                includePlaces = access.map { it.unredactedLocation }.distinctUntilChanged(),
                loadPlaces = {
                    GalleryPlacesSource(application, active.database)
                        .namedPlaces(null, momentTitleGazetteer, wording.near, wording.names)
                        .toPlaceSuggestions()
                },
            )
        }
            .stateIn<com.librestatic.lightforge.core.search.SearchSuggestions?>(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private var pendingRestoredGif = restoredCreationState?.gif
    private val mutableCreationGifRestoring = MutableStateFlow(pendingRestoredGif != null)
    val creationGifRestoring = mutableCreationGifRestoring.asStateFlow()
    private val mutableCreationGifSessionId = MutableStateFlow(pendingRestoredGif?.id)
    val creationGifSessionId = mutableCreationGifSessionId.asStateFlow()
    private val gifRequestEpoch = MemoryVideoRequestEpoch()
    private val mutableCreationGifSession = MutableStateFlow<CreationGifPreparedSession?>(null)
    val creationGifSession = mutableCreationGifSession.asStateFlow()

    fun canCreateGif(): Boolean {
        val selected = mutableSelection.value as? SelectionSpec.Explicit ?: return false
        return selected.keys.size in 2..60 && selected.keys.all { explicitTargets[it]?.kind == MediaKind.Image }
    }

    suspend fun prepareCreationGif(): Boolean {
        if (mutableCreationGifSession.value != null) return true
        if (pendingRestoredGif != null || mutableCreationGifRestoring.value) return false
        val epoch = gifRequestEpoch.begin()
        pendingRestoredGif = null
        mutableCreationGifRestoring.value = false
        saveCreationState()
        val selected = mutableSelection.value as? SelectionSpec.Explicit ?: return false
        if (!canCreateGif()) return false
        val targets = selected.keys.map { explicitTargets[it] ?: return false }
        val active = runtime.value ?: return false
        val permission = access.value
        val selectedRevision = selectionRevision
        val sources = withContext(Dispatchers.IO) {
            val reader = com.librestatic.lightforge.core.mediastore.MediaStoreReader(getApplication<Application>().contentResolver)
            targets.map { target ->
                val row = active.database.libraryDao().media(target.key.volumeName, target.key.mediaStoreId)
                    ?: return@withContext null
                val actual = reader.readOne(target.key) ?: return@withContext null
                if (!row.isAccessible || row.isTrashed || actual.isTrashed || actual.kind != MediaKind.Image ||
                    actual.generationModified != row.generationModified || actual.generationAdded != row.generationAdded
                ) return@withContext null
                com.librestatic.lightforge.feature.collage.CreationGifSource(target.uri(), actual.generationModified, actual.generationAdded)
            }
        } ?: return false
        if (!gifRequestEpoch.isCurrent(epoch) || selectionRevision != selectedRevision || mutableSelection.value != selected || runtime.value !== active || access.value != permission) return false
        mutableCreationGifSession.value = CreationGifPreparedSession(java.util.UUID.randomUUID().toString(), sources)
        mutableCreationGifSessionId.value = mutableCreationGifSession.value?.id
        saveCreationState()
        return true
    }

    fun clearCreationGif() {
        gifRequestEpoch.cancel()
        pendingRestoredGif = null
        mutableCreationGifRestoring.value = false
        mutableCreationGifSession.value = null
        mutableCreationGifSessionId.value = null
        saveCreationState()
    }

    private suspend fun restorePendingCreationGif(active: GalleryRuntime) {
        val snapshot = pendingRestoredGif ?: return
        val permission = access.value
        // These DTOs are already bounded and validated by CreationRestoreSnapshot. Passing
        // them to the feature does not grant permission to prepare or render their sources.
        val detachedSources = snapshot.sources.map { source ->
            com.librestatic.lightforge.feature.collage.CreationGifSource(
                Uri.parse(source.uri), source.generationModified, source.generationAdded,
            )
        }
        try {
            val available = try {
                withContext(Dispatchers.IO) {
                    val reader = com.librestatic.lightforge.core.mediastore.MediaStoreReader(getApplication<Application>().contentResolver)
                    snapshot.sources.all { source ->
                        val uri = Uri.parse(source.uri)
                        val key = MediaKey(uri.pathSegments.first(), android.content.ContentUris.parseId(uri))
                        val row = active.database.libraryDao().media(key.volumeName, key.mediaStoreId)
                        val actual = reader.readOne(key)
                        row != null && actual != null &&
                            SelectionMemoryVideoPreparation.matchesCurrentPhoto(key, row, actual) &&
                            actual.generationModified == source.generationModified && actual.generationAdded == source.generationAdded
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) { false }
            if (pendingRestoredGif !== snapshot || runtime.value !== active || permission != access.value) return
            // A published GIF is independent of its originals. The feature checks its durable
            // receipt and bytes before Open/Share, while unavailable inputs prohibit a new render.
            mutableCreationGifSession.value = CreationGifPreparedSession(snapshot.id, detachedSources, available)
        } catch (cancelled: CancellationException) { throw cancelled
        } finally {
            if (pendingRestoredGif === snapshot) {
                pendingRestoredGif = null
                mutableCreationGifRestoring.value = false
                saveCreationState()
            }
        }
    }

    internal val creationRuns = CreationRuns.of(application)

    /** Opens a creation that ended after its screen was left. */
    internal fun openCreation(run: CreationRun) {
        val uri = run.uri ?: return
        creationRuns.dismiss(run.id)
        viewModelScope.launch {
            val kind = if (run.kind == CreationKind.MemoryVideo) MediaKind.Video else MediaKind.Image
            openMedia(publishedTimelineMedia(uri, kind) ?: return@launch)
            mutableEditorCopyOpened.emit(Unit)
        }
    }

    fun creationGifExported() {
        viewModelScope.launch { refreshLibrary() }
    }

    private var pendingRestoredCollage = restoredCreationState?.collage
    private val mutableCreationCollageRestoring = MutableStateFlow(pendingRestoredCollage != null)
    val creationCollageRestoring = mutableCreationCollageRestoring.asStateFlow()
    private val mutableCreationCollageSessionId = MutableStateFlow(pendingRestoredCollage?.id)
    val creationCollageSessionId = mutableCreationCollageSessionId.asStateFlow()
    private val collageRequestEpoch = MemoryVideoRequestEpoch()
    private val mutableCreationCollageSession = MutableStateFlow<CreationCollagePreparedSession?>(null)
    val creationCollageSession = mutableCreationCollageSession.asStateFlow()

    fun canCreateCollage(): Boolean = evaluateCollageSelection() is CollagePreparation.Ready

    /**
     * Reports exactly why a collage cannot be started so the caller can explain it to the user
     * instead of collapsing every cause into one generic snackbar.
     */
    internal fun evaluateCollageSelection(): CollagePreparation {
        if (mutableCreationCollageSession.value != null) return CollagePreparation.Ready
        if (pendingRestoredCollage != null) {
            return CollagePreparation.Rejected(CollageRejection.DraftPending, 0)
        }
        val selected = mutableSelection.value as? SelectionSpec.Explicit
            ?: return CollagePreparation.Rejected(CollageRejection.NothingSelected, 0)
        val count = selected.keys.size
        return when {
            count == 0 -> CollagePreparation.Rejected(CollageRejection.NothingSelected, 0)
            count == 1 -> CollagePreparation.Rejected(CollageRejection.NotEnoughSelection, count)
            count > 4 -> CollagePreparation.Rejected(CollageRejection.TooMany, count)
            !selected.keys.all { explicitTargets[it]?.kind == MediaKind.Image } ->
                CollagePreparation.Rejected(CollageRejection.NonImageSelected, count)
            else -> CollagePreparation.Ready
        }
    }

    internal suspend fun prepareCreationCollage(): CollagePreparation {
        // Back from an unresolved publication retains this exact session. The next Collage
        // action resumes it rather than silently replacing its receipt with a new request.
        if (mutableCreationCollageSession.value != null) return CollagePreparation.Ready
        val preflight = evaluateCollageSelection()
        if (preflight is CollagePreparation.Rejected) return preflight
        val epoch = collageRequestEpoch.begin()
        pendingRestoredCollage = null
        mutableCreationCollageRestoring.value = false
        saveCreationState()
        val selected = mutableSelection.value as? SelectionSpec.Explicit
            ?: return CollagePreparation.Rejected(CollageRejection.NothingSelected, 0)
        val unavailable = CollagePreparation.Rejected(CollageRejection.SourceUnavailable, selected.keys.size)
        val targets = selected.keys.map { explicitTargets[it] ?: return unavailable }
        val active = runtime.value ?: return unavailable
        val permission = access.value
        val selectedRevision = selectionRevision
        val sources = withContext(Dispatchers.IO) {
            val reader = com.librestatic.lightforge.core.mediastore.MediaStoreReader(getApplication<Application>().contentResolver)
            targets.map { target ->
                val row = active.database.libraryDao().media(target.key.volumeName, target.key.mediaStoreId)
                    ?: return@withContext null
                val actual = reader.readOne(target.key) ?: return@withContext null
                if (!row.isAccessible || row.isTrashed || actual.isTrashed || actual.kind != MediaKind.Image ||
                    actual.generationModified != row.generationModified || actual.generationAdded != row.generationAdded
                ) {
                    return@withContext null
                }
                com.librestatic.lightforge.feature.collage.CreationCollageSource(target.uri(), actual.generationModified, actual.generationAdded)
            }
        } ?: return unavailable
        if (!collageRequestEpoch.isCurrent(epoch) || selectionRevision != selectedRevision || mutableSelection.value != selected || runtime.value !== active || access.value != permission) return unavailable
        mutableCreationCollageSession.value = CreationCollagePreparedSession(java.util.UUID.randomUUID().toString(), sources)
        mutableCreationCollageSessionId.value = mutableCreationCollageSession.value?.id
        saveCreationState()
        return CollagePreparation.Ready
    }

    fun clearCreationCollage() {
        collageRequestEpoch.cancel()
        pendingRestoredCollage = null
        mutableCreationCollageRestoring.value = false
        mutableCreationCollageSession.value = null
        mutableCreationCollageSessionId.value = null
        saveCreationState()
    }

    private suspend fun restorePendingCreationCollage(active: GalleryRuntime) {
        val snapshot = pendingRestoredCollage ?: return
        val permission = access.value
        // These DTOs are already bounded and validated by CreationRestoreSnapshot. Passing
        // them to the feature does not grant permission to prepare or render their sources.
        val detachedSources = snapshot.sources.map { source ->
            com.librestatic.lightforge.feature.collage.CreationCollageSource(
                Uri.parse(source.uri), source.generationModified, source.generationAdded,
            )
        }
        try {
            val available = try {
                withContext(Dispatchers.IO) {
                    val reader = com.librestatic.lightforge.core.mediastore.MediaStoreReader(getApplication<Application>().contentResolver)
                    snapshot.sources.all { source ->
                        val uri = Uri.parse(source.uri)
                        val key = MediaKey(uri.pathSegments.first(), android.content.ContentUris.parseId(uri))
                        val row = active.database.libraryDao().media(key.volumeName, key.mediaStoreId)
                        val actual = reader.readOne(key)
                        row != null && actual != null &&
                            SelectionMemoryVideoPreparation.matchesCurrentPhoto(key, row, actual) &&
                            actual.generationModified == source.generationModified && actual.generationAdded == source.generationAdded
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) { false }
            if (pendingRestoredCollage !== snapshot || runtime.value !== active || permission != access.value) return
            // A published PNG is independent of its originals. The feature checks its durable
            // receipt and bytes before Open/Share, while unavailable inputs prohibit a new render.
            mutableCreationCollageSession.value = CreationCollagePreparedSession(snapshot.id, detachedSources, available)
        } catch (cancelled: CancellationException) { throw cancelled
        } finally {
            if (pendingRestoredCollage === snapshot) {
                pendingRestoredCollage = null
                mutableCreationCollageRestoring.value = false
                saveCreationState()
            }
        }
    }

    fun creationCollageExported() {
        viewModelScope.launch { refreshLibrary() }
    }

    data class ManualMomentSession(
        val draft: com.librestatic.lightforge.core.data.ManualMomentDraft,
        val sources: List<TimelineMedia>,
        val originSelection: CreationSelectionSnapshot?,
        val originSelectionRevision: Long?,
        /** Title, order and choices so far. Unfolding the device rebuilds the screen, not this. */
        val edits: com.librestatic.lightforge.feature.collections.ManualMomentEdits =
            com.librestatic.lightforge.feature.collections.ManualMomentEdits(),
    ) {
        /** Screenshots and documents, which only enter the memory when the person includes them. */
        val specialKeys: Set<MediaKey> = draft.sources.filter { it.requiresSpecialMedia }.mapTo(mutableSetOf()) { it.key }
    }
    private var pendingRestoredManualMoment = restoredCreationState?.manualMoment
    private val restoredManualOriginRevision = selectionRevision
    private val mutableManualMomentSessionId = MutableStateFlow(pendingRestoredManualMoment?.id)
    val manualMomentSessionId = mutableManualMomentSessionId.asStateFlow()
    private val mutableManualMomentRestoring = MutableStateFlow(pendingRestoredManualMoment != null)
    val manualMomentRestoring = mutableManualMomentRestoring.asStateFlow()
    private val mutableManualMomentSession = MutableStateFlow<ManualMomentSession?>(null)
    val manualMomentSession = mutableManualMomentSession.asStateFlow()
    private val mutableManualMomentBusy = MutableStateFlow(false)
    val manualMomentBusy = mutableManualMomentBusy.asStateFlow()
    private val mutableManualMomentError = MutableStateFlow(false)
    val manualMomentError = mutableManualMomentError.asStateFlow()
    enum class ManualMomentRecoveryStatus { Committed, Missing, Conflict, Unavailable }
    data class ManualMomentRecovery(val request: ManualMomentCreateRequest?, val status: ManualMomentRecoveryStatus)
    private val manualMomentPendingStore by lazy {
        ManualMomentPendingCreateStore(java.io.File(getApplication<Application>().noBackupFilesDir.canonicalFile, "manual-memory-pending"))
    }
    private val mutableManualMomentPendingCreate = MutableStateFlow<ManualMomentCreateRequest?>(null)
    val manualMomentPendingCreate = mutableManualMomentPendingCreate.asStateFlow()
    private val mutableManualMomentAcknowledgementToken = MutableStateFlow<String?>(null)
    val manualMomentAcknowledgementToken = mutableManualMomentAcknowledgementToken.asStateFlow()
    private val mutableManualMomentRecovery = MutableStateFlow<ManualMomentRecovery?>(null)
    val manualMomentRecovery = mutableManualMomentRecovery.asStateFlow()
    private var manualMomentRecoveryChecking = true
    private var manualMomentJournalUnavailable = false

    private fun clearManualDraftForPending(request: ManualMomentCreateRequest) {
        val id = request.draft.id
        if (pendingRestoredManualMoment?.id == id) pendingRestoredManualMoment = null
        if (mutableManualMomentSession.value?.draft?.id == id) mutableManualMomentSession.value = null
        if (mutableManualMomentSessionId.value == id) mutableManualMomentSessionId.value = null
        if (pendingRestoredManualMoment == null) mutableManualMomentRestoring.value = false
    }

    /**
     * The app closed while a memory was being saved. The person already asked for it, so it is finished
     * without questions; they are only asked when it cannot be done.
     */
    private suspend fun finishInterruptedManualMoment(active: GalleryRuntime) {
        val finished = try {
            withContext(Dispatchers.IO) {
                val request = manualMomentPendingStore.read() ?: return@withContext null
                val repo = com.librestatic.lightforge.core.data.ManualMomentRepository(active.database)
                val status = repo.committedStatus(
                    request.draft.toDraft(), request.orderedKeys, request.title, request.includeSpecialMedia, request.cover)
                check(status != com.librestatic.lightforge.core.data.ManualMomentCommitStatus.Conflict)
                val missing = status == com.librestatic.lightforge.core.data.ManualMomentCommitStatus.Missing
                if (missing) {
                    verifyManualMomentProviderSources(request)
                    // The same id is used again, so it can never be saved twice.
                    repo.create(request.draft.toDraft(), request.orderedKeys, request.title, request.includeSpecialMedia, request.cover)
                }
                check(manualMomentPendingStore.clear(request))
                request to missing
            }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: Exception) { null }
        finished?.let { (request, missing) ->
            clearManualDraftForPending(request)
            saveCreationState()
            if (missing && request.title.isNotBlank()) viewModelScope.launch {
                // The screen may not be there yet to say it.
                mutableSettingsNotice.subscriptionCount.first { it > 0 }
                mutableSettingsNotice.emit(
                    getApplication<Application>().getString(R.string.memory_saved_after_closing, request.title))
            }
        }
        reconcilePendingManualMomentCreate(active)
    }

    private suspend fun reconcilePendingManualMomentCreate(active: GalleryRuntime) {
        mutableManualMomentAcknowledgementToken.value = null
        manualMomentRecoveryChecking = true
        var request: ManualMomentCreateRequest? = null
        try {
            request = withContext(Dispatchers.IO) { manualMomentPendingStore.read() }
            val status = request?.let { value -> withContext(Dispatchers.IO) {
                com.librestatic.lightforge.core.data.ManualMomentRepository(active.database).committedStatus(
                    value.draft.toDraft(), value.orderedKeys, value.title, value.includeSpecialMedia, value.cover,
                )
            } }
            if (runtime.value !== active) return
            mutableManualMomentPendingCreate.value = request
            manualMomentJournalUnavailable = false
            mutableManualMomentRecovery.value = request?.let { value -> ManualMomentRecovery(value, when (status) {
                com.librestatic.lightforge.core.data.ManualMomentCommitStatus.Committed -> ManualMomentRecoveryStatus.Committed
                com.librestatic.lightforge.core.data.ManualMomentCommitStatus.Missing -> ManualMomentRecoveryStatus.Missing
                else -> ManualMomentRecoveryStatus.Conflict
            }) }
            if (request != null) {
                // The durable reviewed request, not possibly older SavedState, owns pending Save recovery.
                if (pendingRestoredManualMoment?.id == request.draft.id) pendingRestoredManualMoment = null
                if (mutableManualMomentSession.value?.draft?.id == request.draft.id) mutableManualMomentSession.value = null
                if (pendingRestoredManualMoment == null) mutableManualMomentRestoring.value = false
                saveCreationState()
            }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: Exception) {
            manualMomentJournalUnavailable = true
            mutableManualMomentPendingCreate.value = request
            mutableManualMomentRecovery.value = ManualMomentRecovery(request, ManualMomentRecoveryStatus.Unavailable)
        } finally { manualMomentRecoveryChecking = false }
    }

    fun checkManualMomentRecovery() {
        if (mutableManualMomentBusy.value || manualMomentRecoveryChecking) return
        val active = runtime.value ?: return
        viewModelScope.launch {
            mutableManualMomentBusy.value = true
            try { reconcilePendingManualMomentCreate(active) } finally { mutableManualMomentBusy.value = false }
        }
    }

    /** Closing this notice does not acknowledge or discard the durable Save request. */
    fun hideManualMomentRecovery() { if (!mutableManualMomentBusy.value) mutableManualMomentRecovery.value = null }

    private fun verifyManualMomentProviderSources(request: ManualMomentCreateRequest) {
        val reader = com.librestatic.lightforge.core.mediastore.MediaStoreReader(getApplication<Application>().contentResolver)
        val sources = request.draft.sources.associateBy { it.key }
        for (key in request.orderedKeys) {
            val expected = sources.getValue(key)
            val actual = checkNotNull(reader.readOne(key))
            check(actual.kind == MediaKind.Image && !actual.isTrashed &&
                actual.generationAdded == expected.generationAdded && actual.generationModified == expected.generationModified)
        }
    }

    /** User-triggered Retry/Open: recheck receipt before provider access. */
    suspend fun resumePendingManualMomentCreate(): String? {
        if (mutableManualMomentBusy.value || manualMomentRecoveryChecking) return null
        val request = mutableManualMomentPendingCreate.value ?: return null
        val active = runtime.value ?: return null
        val permission = access.value
        mutableManualMomentBusy.value = true
        mutableManualMomentError.value = false
        return try {
            val id = withContext(Dispatchers.IO) {
                check(manualMomentPendingStore.read() == request)
                val repo = com.librestatic.lightforge.core.data.ManualMomentRepository(active.database)
                when (repo.committedStatus(request.draft.toDraft(), request.orderedKeys, request.title, request.includeSpecialMedia, request.cover)) {
                    com.librestatic.lightforge.core.data.ManualMomentCommitStatus.Committed -> request.draft.id
                    com.librestatic.lightforge.core.data.ManualMomentCommitStatus.Conflict -> error("Conflicting pending manual request")
                    com.librestatic.lightforge.core.data.ManualMomentCommitStatus.Missing -> {
                        verifyManualMomentProviderSources(request)
                        check(runtime.value === active && permission == access.value)
                        manualMomentPendingStore.put(request) // Re-fsync a previous publication whose acknowledgement failed.
                        repo.create(request.draft.toDraft(), request.orderedKeys, request.title, request.includeSpecialMedia, request.cover)
                            .also { ManualMomentCommitProbe.afterCommit(getApplication(), request) }
                    }
                }
            }
            if (runtime.value !== active || mutableManualMomentPendingCreate.value != request) return null
            openMoment(id)
            mutableManualMomentAcknowledgementToken.value = request.token
            // Recovery never consumes a selection that may belong to a newer task/user action.
            clearManualDraftForPending(request)
            mutableManualMomentRecovery.value = null
            saveCreationState()
            id
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: Exception) {
            mutableManualMomentError.value = true
            reconcilePendingManualMomentCreate(active)
            null
        } finally { mutableManualMomentBusy.value = false }
    }

    /** Called only after the expected loaded Moment has been displayed, never at Room commit time. */
    suspend fun acknowledgeManualMomentCreate(momentId: String) {
        val request = mutableManualMomentPendingCreate.value?.takeIf { it.draft.id == momentId } ?: return
        if (mutableManualMomentRecovery.value != null || selectedMoment.value?.momentId != momentId ||
            mutableManualMomentAcknowledgementToken.value != request.token) return
        val active = runtime.value ?: return
        try {
            withContext(Dispatchers.IO) {
                val status = com.librestatic.lightforge.core.data.ManualMomentRepository(active.database).committedStatus(
                    request.draft.toDraft(), request.orderedKeys, request.title, request.includeSpecialMedia, request.cover,
                )
                check(manualMomentMayAcknowledge(request, mutableManualMomentAcknowledgementToken.value,
                    selectedMoment.value?.momentId, status))
                val cleared = manualMomentPendingStore.clear(request)
                check(cleared || manualMomentPendingStore.read() == null)
            }
            if (mutableManualMomentPendingCreate.value == request) {
                mutableManualMomentPendingCreate.value = null
                mutableManualMomentAcknowledgementToken.value = null
            }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: Exception) {
            // Keep the marker and an explicit retry instead of silently accepting a failed durable acknowledgement.
            mutableManualMomentAcknowledgementToken.value = null
            mutableManualMomentRecovery.value = ManualMomentRecovery(request, ManualMomentRecoveryStatus.Unavailable)
        }
    }

    /** Explicitly dismisses only this recovery record; never deletes a saved memory or any source. */
    suspend fun dismissManualMomentRecovery(): Boolean {
        if (mutableManualMomentBusy.value || manualMomentRecoveryChecking) return false
        val request = mutableManualMomentPendingCreate.value ?: return false
        mutableManualMomentBusy.value = true
        return try {
            withContext(Dispatchers.IO) { check(manualMomentPendingStore.clear(request)) }
            mutableManualMomentPendingCreate.value = null
            mutableManualMomentAcknowledgementToken.value = null
            mutableManualMomentRecovery.value = null
            manualMomentJournalUnavailable = false
            clearManualDraftForPending(request)
            saveCreationState()
            true
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: Exception) {
            mutableManualMomentRecovery.value = ManualMomentRecovery(request, ManualMomentRecoveryStatus.Unavailable)
            false
        } finally { mutableManualMomentBusy.value = false }
    }

    private val manualMomentEpoch = MemoryVideoRequestEpoch()
    fun cancelPendingManualMomentPreparation() { manualMomentEpoch.cancel() }
    fun clearManualMoment() {
        if (mutableManualMomentBusy.value) return
        manualMomentEpoch.cancel()
        pendingRestoredManualMoment = null
        mutableManualMomentRestoring.value = false
        mutableManualMomentSessionId.value = null
        mutableManualMomentSession.value = null
        mutableManualMomentError.value = false
        saveCreationState()
    }

    suspend fun prepareManualMoment(documentKeys: List<MediaKey>? = null): Boolean {
        if (mutableManualMomentBusy.value || manualMomentRecoveryChecking) return false
        if (mutableManualMomentPendingCreate.value != null || manualMomentJournalUnavailable) {
            checkManualMomentRecovery()
            return false
        }
        val epoch = manualMomentEpoch.begin()
        pendingRestoredManualMoment = null
        mutableManualMomentRestoring.value = false
        saveCreationState()
        val selected = mutableSelection.value
        val revision = selectionRevision
        val origin = if (documentKeys == null) CreationRestoreSnapshot.capture(
            selected, explicitTargets.values, mutableSelectionCount.value,
        )?.selection ?: return false else null
        val keys = documentKeys?.toList() ?: (selected as? SelectionSpec.Explicit)?.keys?.toList() ?: return false
        if (!SelectionMemoryVideoPreparation.acceptsSelection(keys)) return false
        val active = runtime.value ?: return false
        val permission = access.value
        val prepared = withContext(Dispatchers.IO) {
            val repository = com.librestatic.lightforge.core.data.ManualMomentRepository(active.database)
            val draft = repository.prepare(keys)
            val sources = draft.sources.map { currentManualMomentPhoto(active, it) ?: return@withContext null }
            ManualMomentSession(draft, sources, origin, if (origin != null) revision else null,
                com.librestatic.lightforge.feature.collections.handPickedMemoryEdits(
                    special = origin != null && draft.sources.any { it.requiresSpecialMedia }))
        } ?: return false
        if (!manualMomentEpoch.isCurrent(epoch) || runtime.value !== active || permission != access.value ||
            (documentKeys == null && (selected != mutableSelection.value || revision != selectionRevision))) return false
        mutableManualMomentError.value = false
        mutableManualMomentSession.value = prepared
        mutableManualMomentSessionId.value = prepared.draft.id
        saveCreationState()
        return true
    }

    /** The photo as the library and the device have it now, or null when they no longer agree on it. */
    private suspend fun currentManualMomentPhoto(
        active: GalleryRuntime,
        snapshot: com.librestatic.lightforge.core.data.ManualMomentSource,
    ): TimelineMedia? {
        val row = active.database.libraryDao().media(snapshot.key.volumeName, snapshot.key.mediaStoreId) ?: return null
        val actual = com.librestatic.lightforge.core.mediastore.MediaStoreReader(getApplication<Application>().contentResolver)
            .readOne(snapshot.key) ?: return null
        if (!SelectionMemoryVideoPreparation.matchesCurrentPhoto(snapshot.key, row, actual) ||
            row.generationAdded != snapshot.generationAdded || row.generationModified != snapshot.generationModified) return null
        return TimelineMedia(snapshot.key, MediaKind.Image, row.generationModified, row.timelineSortMillis,
            row.width, row.height, row.durationMillis, isFavorite = row.isFavorite,
            displayName = row.displayName, sizeBytes = row.sizeBytes)
    }

    /**
     * Adds photos to the memory being reviewed, which stays the same draft with its title, order and
     * cover. Photos taken out before leave the draft for good, so they do not count for the limit.
     */
    internal suspend fun addToManualMoment(keys: List<MediaKey>): MemoryAddNotice? {
        val session = mutableManualMomentSession.value ?: return null
        val active = runtime.value ?: return null
        if (mutableManualMomentBusy.value) return null
        val permission = access.value
        val current = session.edits.keys(session.draft.sources.map { it.key })
        val fresh = keys.distinct() - current.toSet()
        if (fresh.isEmpty()) return null
        mutableManualMomentBusy.value = true
        try {
            val room = com.librestatic.lightforge.core.data.ManualMomentRepository.MaxPhotos - current.size
            val (accepted, limited) = withContext(Dispatchers.IO) {
                val repository = com.librestatic.lightforge.core.data.ManualMomentRepository(active.database)
                val eligible = repository.eligible(fresh)
                val chosen = eligible.take(room.coerceAtLeast(0))
                val photos = if (chosen.isEmpty()) emptyList()
                    else repository.prepare(chosen).sources.mapNotNull { source -> currentManualMomentPhoto(active, source)?.let { source to it } }
                photos to (chosen.size < eligible.size)
            }
            if (runtime.value !== active || permission != access.value || mutableManualMomentSession.value !== session) return null
            if (accepted.isNotEmpty()) {
                val kept = current.toSet()
                mutableManualMomentSession.value = session.copy(
                    draft = session.draft.copy(sources = session.draft.sources.filter { it.key in kept } + accepted.map { it.first }),
                    sources = session.sources.filter { it.key in kept } + accepted.map { it.second },
                )
                session.edits.append(current, accepted.map { it.first.key }, special = accepted.any { it.first.requiresSpecialMedia })
                mutableManualMomentError.value = false
                saveCreationState()
            }
            return when {
                limited -> MemoryAddNotice.Limit
                accepted.size < fresh.size -> MemoryAddNotice.Unavailable
                else -> null
            }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: Exception) { return MemoryAddNotice.Unavailable
        } finally { mutableManualMomentBusy.value = false }
    }

    private fun ownsManualOrigin(origin: CreationSelectionSnapshot?, revision: Long?): Boolean =
        manualMomentOwnsSelection(origin, revision, mutableSelection.value,
            explicitTargets.values.toList(), mutableSelectionCount.value, selectionRevision)

    /** Rehydrate the original UUID only. Restoring a review never calls prepare/create. */
    private suspend fun restorePendingManualMoment(active: GalleryRuntime) {
        val snapshot = pendingRestoredManualMoment ?: return
        val permission = access.value
        try {
            val sources = withContext(Dispatchers.IO) {
                val reader = com.librestatic.lightforge.core.mediastore.MediaStoreReader(getApplication<Application>().contentResolver)
                snapshot.sources.map { source ->
                    val row = active.database.momentDao().manualSource(source.key.volumeName, source.key.mediaStoreId)
                        ?: return@withContext null
                    val actual = reader.readOne(source.key) ?: return@withContext null
                    if (!SelectionMemoryVideoPreparation.matchesCurrentPhoto(source.key, row, actual) ||
                        row.generationAdded != source.generationAdded || row.generationModified != source.generationModified)
                        return@withContext null
                    TimelineMedia(source.key, MediaKind.Image, row.generationModified, row.timelineSortMillis,
                        row.width, row.height, row.durationMillis, isFavorite = row.isFavorite,
                        displayName = row.displayName, sizeBytes = row.sizeBytes)
                }
            }
            if (pendingRestoredManualMoment !== snapshot || runtime.value !== active || permission != access.value) return
            if (sources != null) mutableManualMomentSession.value = ManualMomentSession(
                snapshot.toDraft(), sources, snapshot.originSelection,
                restoredManualOriginRevision.takeIf { ownsManualOrigin(snapshot.originSelection, it) },
            )
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: Exception) {
            // Retain an explicit unavailable/Back route; never substitute fewer sources or save automatically.
        } finally {
            if (pendingRestoredManualMoment === snapshot) {
                pendingRestoredManualMoment = null
                mutableManualMomentRestoring.value = false
                saveCreationState()
            }
        }
    }

    private var memorySavedFromSelection = false

    /** True once after the selection was emptied because its photos were saved as a memory. */
    fun takeMemorySavedFromSelection(): Boolean = memorySavedFromSelection.also { memorySavedFromSelection = false }

    suspend fun createManualMoment(title: String, orderedKeys: List<MediaKey>, includeSpecialMedia: Boolean, cover: MediaKey): String? {
        if (mutableManualMomentBusy.value || manualMomentRecoveryChecking) return null
        if (mutableManualMomentPendingCreate.value != null || manualMomentJournalUnavailable) {
            checkManualMomentRecovery()
            return null
        }
        val session = mutableManualMomentSession.value ?: return null
        val active = runtime.value ?: return null
        val permission = access.value
        mutableManualMomentBusy.value = true
        mutableManualMomentError.value = false
        return try {
            val request = ManualMomentCreateRequest.capture(session.draft, title, orderedKeys, includeSpecialMedia, cover)
            // Publish in-memory ownership before suspension: cancellation cannot hide a durable intent and admit a new draft.
            mutableManualMomentPendingCreate.value = request
            val id = withContext(Dispatchers.IO) {
                check(manualMomentPendingStore.read() == null) { "Resolve the existing pending Save first" }
                val repo = com.librestatic.lightforge.core.data.ManualMomentRepository(active.database)
                val status = repo.committedStatus(request.draft.toDraft(), request.orderedKeys, request.title, request.includeSpecialMedia, request.cover)
                check(status != com.librestatic.lightforge.core.data.ManualMomentCommitStatus.Conflict)
                if (status == com.librestatic.lightforge.core.data.ManualMomentCommitStatus.Missing) verifyManualMomentProviderSources(request)
                check(runtime.value === active && permission == access.value && mutableManualMomentSession.value === session)
                manualMomentPendingStore.put(request) // Durably publish the reviewed intent BEFORE any Room write.
                if (status == com.librestatic.lightforge.core.data.ManualMomentCommitStatus.Committed) request.draft.id
                else repo.create(request.draft.toDraft(), request.orderedKeys, request.title, request.includeSpecialMedia, request.cover)
                    .also { ManualMomentCommitProbe.afterCommit(getApplication(), request) }
            }
            mutableManualMomentPendingCreate.value = request
            if (runtime.value !== active || permission != access.value || mutableManualMomentSession.value !== session) {
                reconcilePendingManualMomentCreate(active)
                return null
            }
            openMoment(id)
            mutableManualMomentAcknowledgementToken.value = request.token
            val consumeSelection = ownsManualOrigin(session.originSelection, session.originSelectionRevision)
            mutableManualMomentSession.value = null
            mutableManualMomentSessionId.value = null
            pendingRestoredManualMoment = null
            memorySavedFromSelection = consumeSelection
            if (consumeSelection) clearSelection() else saveCreationState()
            id
        } catch (cancelled: CancellationException) {
            mutableManualMomentPendingCreate.value?.let {
                mutableManualMomentRecovery.value = ManualMomentRecovery(it, ManualMomentRecoveryStatus.Unavailable)
            }
            throw cancelled
        } catch (_: Exception) {
            mutableManualMomentError.value = true
            reconcilePendingManualMomentCreate(active)
            null
        } finally { mutableManualMomentBusy.value = false }
    }

    private var pendingRestoredVideo = restoredCreationState?.video
    private val mutableMemoryVideoRestoring = MutableStateFlow(pendingRestoredVideo != null)
    val memoryVideoRestoring = mutableMemoryVideoRestoring.asStateFlow()
    private val mutableMemoryVideoSources = MutableStateFlow<List<com.librestatic.lightforge.core.editing.video.MemoryVideoSource>>(emptyList())
    val memoryVideoSources = mutableMemoryVideoSources.asStateFlow()
    private val mutableMemoryVideoTitle = MutableStateFlow(pendingRestoredVideo?.title)
    val memoryVideoTitle = mutableMemoryVideoTitle.asStateFlow()

    private val memoryVideoRequestEpoch = MemoryVideoRequestEpoch()
    fun cancelPendingMemoryVideoPreparation() { memoryVideoRequestEpoch.cancel() }

    private val mutableMemoryVideoSessionId = MutableStateFlow(pendingRestoredVideo?.id)
    val memoryVideoSessionId = mutableMemoryVideoSessionId.asStateFlow()

    fun canCreateSelectionVideo(): Boolean {
        val selected = mutableSelection.value as? SelectionSpec.Explicit ?: return false
        return SelectionMemoryVideoPreparation.acceptsSelection(selected.keys.toList()) &&
            selected.keys.all { explicitTargets[it]?.kind == MediaKind.Image }
    }

    suspend fun prepareSelectionVideo(): Boolean {
        val requestEpoch = memoryVideoRequestEpoch.begin()
        // An explicit new request owns this route even when preparation later fails.
        pendingRestoredVideo = null
        mutableMemoryVideoRestoring.value = false
        saveCreationState()
        val selected = mutableSelection.value as? SelectionSpec.Explicit ?: return false
        if (!canCreateSelectionVideo()) return false
        val active = runtime.value ?: return false
        val permission = access.value
        val prepared = withContext(Dispatchers.IO) {
            val reader = com.librestatic.lightforge.core.mediastore.MediaStoreReader(getApplication<Application>().contentResolver)
            SelectionMemoryVideoPreparation.prepare(selected.keys.toList(),
                indexed = { active.database.libraryDao().media(it.volumeName, it.mediaStoreId) },
                current = reader::readOne)
        } ?: return false
        if (!memoryVideoRequestEpoch.isCurrent(requestEpoch) || mutableSelection.value != selected || runtime.value !== active || access.value != permission) return false
        mutableMemoryVideoTitle.value = null
        mutableMemoryVideoSources.value = prepared.sources
        mutableMemoryVideoSessionId.value = prepared.id
        pendingRestoredVideo = null
        mutableMemoryVideoRestoring.value = false
        saveCreationState()
        return true
    }

    suspend fun prepareSelectedMemoryVideo(): Boolean {
        val requestEpoch = memoryVideoRequestEpoch.begin()
        // An explicit new request owns this route even when preparation later fails.
        pendingRestoredVideo = null
        mutableMemoryVideoRestoring.value = false
        saveCreationState()
        val id = selectedMoment.value?.momentId ?: return false
        val active = runtime.value ?: return false
        val permission = access.value
        val repository = active.moments
        val detail = repository.observeMoment(id).first() ?: return false
        // A video is made from files that are here.
        val rows = repository.members(id).filter { MediaKey(it.media.volumeName, it.media.mediaStoreId).isOnDevice }
        if (!memoryVideoRequestEpoch.isCurrent(requestEpoch) || rows.isEmpty() || rows.size > 120 || mutableSelectedMomentId.value != id || runtime.value !== active || access.value != permission) return false
        mutableMemoryVideoTitle.value = detail.title
        mutableMemoryVideoSources.value = rows.map { row ->
            com.librestatic.lightforge.core.editing.video.MemoryVideoSource(
                android.content.ContentUris.withAppendedId(
                    (if (com.librestatic.lightforge.core.model.MislabelledMedia.indexedAsVideo(row.media.volumeName, row.media.mediaStoreId, false)) android.provider.MediaStore.Video.Media.getContentUri(row.media.volumeName)
            else android.provider.MediaStore.Images.Media.getContentUri(row.media.volumeName)), row.media.mediaStoreId
                ), row.media.generationModified, row.media.generationAdded
            )
        }
        mutableMemoryVideoSessionId.value = java.util.UUID.randomUUID().toString()
        pendingRestoredVideo = null
        mutableMemoryVideoRestoring.value = false
        saveCreationState()
        return true
    }

    fun clearMemoryVideo() {
        memoryVideoRequestEpoch.cancel()
        pendingRestoredVideo = null
        mutableMemoryVideoRestoring.value = false
        mutableMemoryVideoSessionId.value = null
        mutableMemoryVideoSources.value = emptyList()
        mutableMemoryVideoTitle.value = null
        saveCreationState()
    }

    /** Small task state only: no media bytes, cryptographic keys, passwords, exports or background replay. */
    private fun saveCreationState() {
        val video = pendingRestoredVideo ?: mutableMemoryVideoSessionId.value?.let { id ->
            val sources = mutableMemoryVideoSources.value
            if (sources.isEmpty() || sources.any { it.expectedGeneration == null || it.expectedGenerationAdded == null }) null
            else CreationVideoSnapshot(id, mutableMemoryVideoTitle.value, sources.map {
                CreationVideoSourceSnapshot(it.uri.toString(), requireNotNull(it.expectedGeneration), requireNotNull(it.expectedGenerationAdded))
            })
        }
        val collage = pendingRestoredCollage ?: mutableCreationCollageSession.value?.let { session ->
            if (session.sources.any { it.expectedGeneration == null || it.expectedGenerationAdded == null }) null
            else CreationCollageSnapshot(session.id, session.sources.map {
                CreationVideoSourceSnapshot(it.uri.toString(), requireNotNull(it.expectedGeneration), requireNotNull(it.expectedGenerationAdded))
            })
        }
        val gif = pendingRestoredGif ?: mutableCreationGifSession.value?.let { session ->
            if (session.sources.any { it.expectedGeneration == null || it.expectedGenerationAdded == null }) null
            else CreationGifSnapshot(session.id, session.sources.map {
                CreationVideoSourceSnapshot(it.uri.toString(), requireNotNull(it.expectedGeneration), requireNotNull(it.expectedGenerationAdded))
            })
        }
        savedStateHandle[CreationStateKey] = CreationRestoreSnapshot.capture(
            mutableSelection.value, explicitTargets.values, mutableSelectionCount.value, video, collage, gif,
            pendingRestoredViewer ?: mutableViewerRestoreSnapshot.value,
            pendingRestoredVideoEditor ?: videoEditorSnapshot,
            pendingRestoredManualMoment?.let { snapshot ->
                snapshot.copy(originSelection = snapshot.originSelection?.takeIf {
                    ownsManualOrigin(it, restoredManualOriginRevision)
                })
            } ?: mutableManualMomentSession.value?.let { session ->
                ManualMomentRestoreSnapshot.capture(session.draft, session.originSelection?.takeIf {
                    ownsManualOrigin(it, session.originSelectionRevision)
                })
            },
            pendingRestoredExternalVideoEditor ?: externalVideoEditorSnapshot,
        )
    }

    /** Never render a restored URI before its current access, identity and both generations agree. */
    private suspend fun restorePendingCreationVideo(active: GalleryRuntime) {
        val snapshot = pendingRestoredVideo ?: return
        val permission = access.value
        try {
            val restored = withContext(Dispatchers.IO) {
                val reader = com.librestatic.lightforge.core.mediastore.MediaStoreReader(getApplication<Application>().contentResolver)
                snapshot.sources.map { source ->
                    val uri = Uri.parse(source.uri)
                    val key = MediaKey(uri.pathSegments.first(), android.content.ContentUris.parseId(uri))
                    val row = active.database.libraryDao().media(key.volumeName, key.mediaStoreId) ?: return@withContext null
                    val actual = reader.readOne(key) ?: return@withContext null
                    if (!SelectionMemoryVideoPreparation.matchesCurrentPhoto(key, row, actual) ||
                        actual.generationModified != source.generationModified || actual.generationAdded != source.generationAdded)
                        return@withContext null
                    com.librestatic.lightforge.core.editing.video.MemoryVideoSource(uri, source.generationModified, source.generationAdded)
                }
            }
            if (pendingRestoredVideo !== snapshot || runtime.value !== active || permission != access.value) return
            if (restored != null) {
                mutableMemoryVideoSources.value = restored
                mutableMemoryVideoTitle.value = snapshot.title
                mutableMemoryVideoSessionId.value = snapshot.id
            }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: Exception) {
            // The ordinary unavailable route offers Back; never silently substitute fewer sources.
        } finally {
            if (pendingRestoredVideo === snapshot) {
                pendingRestoredVideo = null
                mutableMemoryVideoRestoring.value = false
                saveCreationState()
            }
        }
    }

    private val mutableSelectedMomentId = MutableStateFlow(savedStateHandle.get<String>(SelectedMomentStateKey))
    val selectedMoment = combine(runtime, mutableSelectedMomentId) { current, id -> current to id }
        .flatMapLatest { (current, id) ->
            if (current == null || id == null) flowOf<MomentEntity?>(null)
            else current.moments.observeMoment(id).map { it?.takeUnless { row -> row.state == "DISMISSED" } }.onStart { emit(null) }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val selectedMomentCover = combine(runtime, mutableSelectedMomentId) { current, id -> current to id }
        .flatMapLatest { (current, id) ->
            if (current == null || id == null) flowOf<MediaKey?>(null)
            else current.moments.observeCover(id).onStart { emit(null) }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Opens and saves the editor of a saved memory; null while the library is not open. */
    fun momentEditor(): com.librestatic.lightforge.core.data.MomentEditRepository? =
        runtime.value?.let { com.librestatic.lightforge.core.data.MomentEditRepository(it.database) }

    private val participantsReload = MutableStateFlow(0L)
    private val mutableParticipantsLoadFailed = MutableStateFlow(false)
    val participantsLoadFailed = mutableParticipantsLoadFailed.asStateFlow()
    val momentParticipants = combine(runtime, mutableSelectedMomentId, participantsReload) { current, id, _ -> current to id }
        .flatMapLatest { (current, id) ->
            mutableParticipantsLoadFailed.value = false
            if (current == null || id == null) flowOf<com.librestatic.lightforge.feature.collections.MomentParticipantsSnapshot?>(null)
            else com.librestatic.lightforge.core.data.MomentParticipantsRepository(current.database, com.librestatic.lightforge.core.ml.PersonClusteringMlEngine.AlgorithmVersion)
                .observe(id).map { state ->
                    if (state == null) { mutableParticipantsLoadFailed.value = true; null }
                    else com.librestatic.lightforge.feature.collections.MomentParticipantsSnapshot(state.momentId, state.revision,
                        if (state.manual) com.librestatic.lightforge.feature.collections.MomentParticipantsMode.Manual else com.librestatic.lightforge.feature.collections.MomentParticipantsMode.Automatic,
                        state.selectedIds, state.people.map { person -> PersonCardUi(person.clusterId, person.displayName, person.memberCount,
                            MediaKey(person.coverVolumeName, person.coverMediaStoreId)) }, state.automaticIds,
                        coverGenerations = state.people.associate { it.clusterId to it.coverGenerationModified })
                }.onStart { emit(null) }.catch { error ->
                    if (error is CancellationException) throw error
                    mutableParticipantsLoadFailed.value = true; emit(null)
                }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun reloadMomentParticipants() { participantsReload.value++ }

    suspend fun applyMomentParticipants(request: com.librestatic.lightforge.feature.collections.MomentParticipantsApplyRequest): com.librestatic.lightforge.feature.collections.MomentParticipantsApplyResult {
        val active = runtime.value ?: return com.librestatic.lightforge.feature.collections.MomentParticipantsApplyResult.Unavailable
        if (mutableSelectedMomentId.value != request.momentId) return com.librestatic.lightforge.feature.collections.MomentParticipantsApplyResult.Unavailable
        val result = com.librestatic.lightforge.core.data.MomentParticipantsRepository(active.database, com.librestatic.lightforge.core.ml.PersonClusteringMlEngine.AlgorithmVersion)
            .apply(request.momentId, request.expectedRevision, request.mode == com.librestatic.lightforge.feature.collections.MomentParticipantsMode.Manual, request.selectedIds)
        return when (result) {
            com.librestatic.lightforge.core.data.MomentParticipantsWrite.Saved -> com.librestatic.lightforge.feature.collections.MomentParticipantsApplyResult.Saved
            com.librestatic.lightforge.core.data.MomentParticipantsWrite.Conflict -> com.librestatic.lightforge.feature.collections.MomentParticipantsApplyResult.Conflict
            com.librestatic.lightforge.core.data.MomentParticipantsWrite.Unavailable -> com.librestatic.lightforge.feature.collections.MomentParticipantsApplyResult.Unavailable
        }
    }

    // Process-wide: a second MainActivity (own VM) must not run a full scan concurrently with this one.
    private val refreshMutex = processWideRefreshMutex

    fun onHardwareVolumeKey() {
        mutableHardwareVolumeKeys.tryEmit(Unit)
    }

    private val mutableCollectionLayoutFailed = MutableStateFlow(false)
    val collectionLayoutFailed = mutableCollectionLayoutFailed.asStateFlow()
    private var collectionLayoutSave: Job? = null

    /** Each change carries the whole order, so a newer one replaces a save that has not finished. */
    fun saveCollectionLayout(order: List<String>, hidden: Set<String>) {
        val previous = collectionLayoutSave
        collectionLayoutSave = viewModelScope.launch {
            previous?.cancelAndJoin()
            try {
                gallerySettingsRepository.update { it.copy(library = it.library.copy(collectionOrder = order, hiddenCollections = hidden)) }
                mutableCollectionLayoutFailed.value = false
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) { mutableCollectionLayoutFailed.value = true }
        }
    }

    fun updateGallerySettings(transform: (GallerySettings) -> GallerySettings) {
        viewModelScope.launch { gallerySettingsRepository.update(transform) }
    }

    suspend fun rememberGridScreen(screen: com.librestatic.lightforge.core.preferences.GridScreen) =
        gallerySettingsRepository.rememberGridScreen(screen)

    private val mutableSettingsNotice = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** Localized outcome of the settings export, import and reset actions. */
    val settingsNotice = mutableSettingsNotice.asSharedFlow()

    fun resetGallerySettings() {
        viewModelScope.launch {
            try {
                gallerySettingsRepository.reset()
                notifySettings(R.string.settings_reset_done)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                notifySettings(R.string.settings_reset_failed)
            }
        }
    }

    private fun notifySettings(message: Int) {
        mutableSettingsNotice.tryEmit(getApplication<Application>().getString(message))
    }

    fun exportGallerySettings(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val favorites = runtime.value?.database?.libraryDao()?.favoriteMediaForBackup().orEmpty()

                val backup = settingsBackupFile(getApplication(), gallerySettingsRepository.exportJson(), favorites)
                val output = checkNotNull(getApplication<Application>().contentResolver.openOutputStream(uri))
                output.bufferedWriter().use { it.write(backup) }
                notifySettings(R.string.settings_export_done)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                notifySettings(R.string.settings_export_failed)
            }
        }
    }

    private val mutablePendingSettingsImport = MutableStateFlow<GalleryBackupPayload?>(null)
    /** A settings file with servers, shown to the person before anything of it is applied. */
    val pendingSettingsImport = mutablePendingSettingsImport.asStateFlow()

    fun importGallerySettings(uri: Uri) = importSettingsText {
        getApplication<Application>().contentResolver.openInputStream(uri)?.use {
            String(readAtMost(it, MaxSettingsFileBytes), Charsets.UTF_8)
        } ?: throw IllegalStateException("Unreadable settings file")
    }

    /** From wherever the file is; the person sees the same preview and warnings. */
    fun importSettingsText(read: suspend () -> String) {
        viewModelScope.launch(Dispatchers.IO) {
            val payload = try {
                GalleryBackupCodec.decode(GalleryBackupCodec.parse(read()))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A corrupt, unsupported or unreadable file must not crash the app or change anything.
                notifySettings(R.string.settings_import_failed)
                return@launch
            }
            if (payload.remoteServers != null) mutablePendingSettingsImport.value = payload
            else applySettingsImport(payload)
        }
    }

    fun finishSettingsImport() {
        mutablePendingSettingsImport.value = null
    }

    private fun readAtMost(input: java.io.InputStream, limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return output.toByteArray()
            output.write(buffer, 0, read)
            require(output.size() <= limit) { "Settings file too large" }
        }
    }

    /** False when nothing was changed. */
    suspend fun applySettingsImport(payload: GalleryBackupPayload): Boolean = withContext(Dispatchers.IO) {
        try {
            gallerySettingsRepository.importJson(payload.settings)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            notifySettings(R.string.settings_import_failed)
            return@withContext false
        }
        notifySettings(R.string.settings_import_done)
            val dao = runtime.value?.database?.libraryDao() ?: return@withContext true
            val targets = payload.favorites.mapNotNull { record ->
                val exact = dao.media(record.volumeName, record.mediaStoreId)
                    ?.takeIf { it.matchesBackupRecord(record, requireIdentityConfidence = true) }
                val resolved = exact ?: dao.mediaByBackupFingerprint(
                    record.displayName,
                    record.mimeType,
                    record.sizeBytes,
                ).filter { it.matchesBackupRecord(record, requireIdentityConfidence = false) }
                    .singleOrNull()
                resolved?.takeUnless(MediaItemEntity::isFavorite)?.toActionTarget()
            }.distinctBy(MediaActionTarget::key)
            if (targets.isNotEmpty()) withContext(Dispatchers.Main) { beginFavoriteImport(targets) }
        true
    }

    init {
        var knownExportStatuses = videoExportStore.jobs.value.associate { it.id to it.status }
        viewModelScope.launch {
            videoExportStore.jobs.collect { jobs ->
                jobs.forEach { job ->
                    if (job.status == VideoExportJobStatus.Completed &&
                        knownExportStatuses[job.id] != VideoExportJobStatus.Completed
                    ) {
                        mutableVideoExportCompleted.emit(job)
                        val editor = mutableVideoEditor.value
                        val external = mutableExternalMedia.value
                        if (external != null && editor?.exportJobId == job.id) {
                            val output = Uri.parse(job.outputUri)
                            if (external.editMode) {
                                mutableExternalSaved.emit(output)
                            } else {
                                mutableExternalMedia.value = null
                                mutableExternalPhotoState.value = null
                                mutableVideoEditor.value = null
                                publishedTimelineMedia(output, MediaKind.Video)?.let(::openMedia)
                                mutableEditorCopyOpened.emit(Unit)
                            }
                        }
                        viewModelScope.launch { refreshLibrary() }
                    }
                }
                knownExportStatuses = jobs.associate { it.id to it.status }
                val session = mutableVideoEditor.value ?: return@collect
                mutableVideoEditor.value = session.withVideoExportState(jobs)
                captureVideoEditorRecovery()
            }
        }
        if (mlScheduler.hasConsent(MlTaskType.FaceDetection)) monitorFaceProgress()
        if (mlScheduler.hasConsent(MlTaskType.PersonClustering)) monitorPeopleProgress()
        if (mlScheduler.hasConsent(MlTaskType.ImageLabels)) monitorPetProgress()
        viewModelScope.launch {
            val created = try {
                // Before anything is shown: a drive taken out while the app was closed must not leave gray tiles.
                withContext(Dispatchers.IO) { createRuntime(application).also { it.synchronizer.hideDisconnectedVolumes(application) } }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                mutableEngineState.value = LibraryEngineState.Error
                pendingRestoredViewer = null
                mutableViewerSourceChecking.value = false
                pendingRestoredVideoEditor = null
                mutableVideoEditorOpening.value = false
                pendingRestoredGif = null
                mutableCreationGifRestoring.value = false
                pendingRestoredCollage = null
                mutableCreationCollageRestoring.value = false
                pendingRestoredVideo = null
                mutableMemoryVideoRestoring.value = false
                pendingRestoredManualMoment = null
                mutableManualMomentRestoring.value = false
                saveCreationState()
                return@launch
            }
            runtime.value = created
            observeSearchJournal(created)
            serverPhotos.start()
            mutablePetIdentityRepository.value = GalleryPetIdentityRepository(created.database,application.contentResolver).also(::observePetIdentityBacklog)
            mutableLocalSharingController.value = GalleryLocalSharingWorker.controller(application,created.database)
            mutableLocalSharingController.value?.reconcile()
            mutablePlacesSource.value = GalleryPlacesSource(application,created.database)
            GalleryOfflinePlacesWorker.reconcile(application,offlinePlacesController)
            mutableRemoteBackupController.value = GalleryRemoteBackupWorker.controller(application, created.database)
            mutableRemoteBackupController.value?.reconcile()
            backupTaskController.reconcile()
            recoverIncompleteBackups()
            viewModelScope.launch { creationRuns.left.collect { clearSelection() } }
            viewModelScope.launch { goOnWithVideoExports() }
            viewModelScope.launch {
                finishInterruptedPhotoSaves(created)
                creationRuns.recover { kind, session ->
                    if (kind == CreationKind.Gif && creationGifSessionId.value == session) clearCreationGif()
                    if (kind == CreationKind.Collage && creationCollageSessionId.value == session) clearCreationCollage()
                }
            }
            viewModelScope.launch(Dispatchers.IO) {
                created.moments.changes().debounce(750L).collect {
                        // Database mutations also cover portable restores and local analysis;
                        // they need not wait for a later foreground MediaStore refresh.
                        try { created.moments.generateIfNeeded() }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) {
                            // The durable checkpoint remains resumable; make the retry path visible.
                            mutableShareError.emit(getApplication<Application>().getString(R.string.memory_discovery_failed))
                        }
                    }
            }

            viewModelScope.launch(Dispatchers.IO) { runCatching { created.motionKeyFrames.pruneOrphans() } }
            viewModelScope.launch {
                thumbnailLoader.filterNotNull().flatMapLatest { it.memoryPressureGeneration }.collect { generation ->
                    if (generation > 0) {
                        adjacentPhotoJob?.cancel()
                        mutableAdjacentPhotoStates.value = emptyMap()
                    }
                }
            }
            viewModelScope.launch {
                // The loader just made already reads the current ones; replacing it would load every tile twice.
                created.motionKeyFrames.versions().distinctUntilChanged().drop(1).collect {
                    val previous = created.thumbnails
                    created.thumbnails = created.thumbnailFactory()
                    thumbnailEpoch.value++
                    adjacentPhotoJob?.cancel()
                    mutableAdjacentPhotoStates.value = emptyMap()
                    mutableCurrentMedia.value?.takeIf { it.kind == MediaKind.Image }?.let { renderViewerMedia(it) }
                    previous.close()
                }
            }
            viewModelScope.launch {
                mutableEngineState.first { it == LibraryEngineState.Ready }
                delay(10_000)
                launchView.pictures.release()
            }
            semanticModelManager = SemanticModelManager(application, created.database).also { manager ->
                manager.initializeEnabledDefault(
                    mutableLocalAnalysisOnboarding.value == LocalAnalysisOnboardingDecision.Accepted,
                )
                val semanticActive = mutableLocalAnalysisSwitches.value.isActive(LocalAnalysisFeature.Semantic)
                if (SemanticModelManager.isEnabled(application) != semanticActive) manager.setEnabled(semanticActive)
                semanticSearchEngine = SemanticSearchEngine(application, created.database, manager)
                viewModelScope.launch { manager.state.collect { mutableSemanticModels.value = it } }
                manager.ensureAutomaticDownload(
                    mutableLocalAnalysisOnboarding.value == LocalAnalysisOnboardingDecision.Accepted,
                )
            }
            created.monitor = MediaStoreChangeMonitor(application.contentResolver, viewModelScope) { batch ->
                // The search_index_journal triggers record these writes; observeSearchJournal indexes them.
                batch.rowHints.forEach { created.synchronizer.applyRowHint(it) }
                semanticModelManager?.scheduleActiveIndexUpdate()
                // Most notifications name the synthetic `external` volume and yield no row hint. The
                // generation delta still finds new and changed rows, and the id-only absence sweep finds
                // deletions, so a full rescan (minutes on a large library) is left to the synchronizer.
                refreshLibrary(
                    reconcileUnobservedChanges = batch.requiresFullVolumeReconciliation,
                )
            }.also { it.start() }
            viewModelScope.launch { volumeChanges(application).debounce(500).collect { refreshLibrary() } }
            // Left by a process that ended inside an undo window: the index still lists them as not trashed.
            heldTrashJournal.keys().takeIf { it.isNotEmpty() }?.let { left ->
                viewModelScope.launch {
                    left.forEach { created.synchronizer.applyRowHint(it) }
                    heldTrashJournal.remove(left)
                }
            }
            finishInterruptedManualMoment(created)
            refreshLibrary(reconcileUnobservedChanges = true)
            restorePendingCreationVideo(created)
            restorePendingCreationCollage(created)
            restorePendingCreationGif(created)
            restorePendingManualMoment(created)
            restorePendingViewer(created)
            restorePendingVideoEditor(created)
            restorePendingExternalVideoEditor()
            if (mutableEngineState.value == LibraryEngineState.Ready) refreshSelectionCount()
            semanticModelManager?.scheduleActiveIndexUpdate()
        }
    }

    /** After a media permission prompt: refresh and reload the grids even if nothing changed. */
    fun onPermissionRequestResult() = onForeground(invalidateViews = true)

    fun onForeground(invalidateViews: Boolean = false) {
        mutablePlacesSource.value?.refreshPermission()
        ownSyncController.reconcile()
        mlScheduler.onAppForegrounded()
        if (mutablePetIdentityRepository.value != null) kickPetIdentityAnalysis()
        semanticModelManager?.onAppForegrounded()
        if (mlScheduler.hasConsent(MlTaskType.FaceDetection)) monitorFaceProgress()
        if (mlScheduler.hasConsent(MlTaskType.PersonClustering)) monitorPeopleProgress()
        if (mlScheduler.hasConsent(MlTaskType.ImageLabels)) monitorPetProgress()
        val before = permissions.access.value.unredactedLocation
        val after = permissions.revalidate().unredactedLocation
        if (before && !after) viewModelScope.launch { runtime.value?.metadata?.onLocationPermissionRevoked() }
        viewModelScope.launch { refreshLibrary(invalidateViews = invalidateViews) }
        revalidateExternalGrant()
    }

    fun onBackground() {
        timelineLook.onBackground()
        mlScheduler.onAppBackgrounded()
        com.librestatic.lightforge.core.ml.ServerPhotoAnalysisWorker.request(getApplication())
        semanticModelManager?.onAppBackgrounded()
        // WorkManager owns durable analysis. These jobs only refresh visible UI and would
        // otherwise poll SharedPreferences/Room while full-library work waits for power.
        faceProgressJob?.cancel()
        peopleProgressJob?.cancel()
        petProgressJob?.cancel()
    }

    fun setSearchQuery(value: String) {
        if (value == mutableSearch.value.query) return
        clearSelectionOfOldResults()
        cancelSearchExecution()
        mutableSearch.value = mutableSearch.value.withEditedQuery(value)
    }

    /** The selection bar must never act on photos of a search that is no longer on screen. */
    private fun clearSelectionOfOldResults() {
        if (mutableSelection.value != SelectionReducer.clear()) clearSelection()
    }

    /** Runs a search for [text] picked elsewhere (the viewer's detected text); line breaks become spaces. */
    fun searchForText(text: String) {
        val words = text.replace('"', ' ').trim().replace(Regex("\\s+"), " ")
        if (words.isEmpty()) return
        // Quoted: a date or filter word in the photo's text is part of the text, not a filter.
        val query = "\"$words\""
        setSearchQuery(query)
        search(query)
    }

    /** Runs the current search again; a pet collection stays that collection. */
    fun refreshSearch() = mutableSearch.value.let { search(it.query, it.petCollectionOnly) }

    /**
     * Opens the Collections tile called [label] in Search. Dogs and Cats list exactly what their tile counts;
     * for the other tiles that open a search (favourites, QR codes) this is a plain search.
     */
    fun openPetCollection(label: String) {
        setSearchQuery(label)
        search(label, petCollectionOnly = true)
    }

    fun search(value: String = mutableSearch.value.query, petCollectionOnly: Boolean = false) {
        val raw = value.trim()
        if (raw.isEmpty()) return
        if (mutableSearch.value.isAnotherSearch(raw, petCollectionOnly)) clearSelectionOfOldResults()
        val generation = cancelSearchExecution()
        mutableSearch.value = GallerySearchUiState(
            query = raw, loading = true, terminal = false, petCollectionOnly = petCollectionOnly,
        )
        searchJob = viewModelScope.launch {
            try {
                faceSearchHits(raw)?.let { found ->
                    val hits = if (petCollectionOnly) found else found.withFileNamesFirst(
                        runtime.value?.database?.libraryDao(), FileNameQuery(raw, prefixes = false),
                    )
                    if (isCurrentSearch(generation, raw)) {
                        mutableSearch.value = GallerySearchUiState(raw, hits, false, true, false)
                    }
                    return@launch
                }
                petSearchCursor(raw, petCollectionOnly)?.let { cursor ->
                    if (!isCurrentSearch(generation, raw)) return@launch
                    searchCursor = cursor
                    searchAnnotationFilter = com.librestatic.lightforge.core.data.LibraryAnnotationFilter.None
                    val page = cursor.nextPage().let { first ->
                        if (petCollectionOnly) first else first.copy(
                            hits = first.hits.withFileNamesFirst(
                                runtime.value?.database?.libraryDao(), FileNameQuery(raw, wholeWords = true),
                            ),
                        )
                    }
                    if (isCurrentSearch(generation, raw)) {
                        mutableSearch.value = GallerySearchUiState(
                            raw, page.hits, terminal = page.isTerminal, petCollectionOnly = petCollectionOnly,
                        )
                    }
                    return@launch
                }
                runtime.value?.database?.let { resolveSearchHemisphere(it) }
                val repository = AppSearchMediaSearchRepository(getApplication(), parser = searchQueryParser())
                val parsed = repository.parse(raw)
                var scope = searchScopeFilter(parsed)
                // The index holds no people: a person's photos come from the library, and narrow any typed words.
                var personKeys: Set<MediaKey>? = null
                if (parsed.personIds.isNotEmpty()) {
                    val people = runtime.value?.database?.let(::PeopleRepository)
                    val found = personSearchHits(parsed) { id ->
                        people?.members(id, PersonSearchLimit).orEmpty().map { personHit(raw, it.media, it.membership.similarity.toDouble(), "person") }
                    }.let { hits -> scope?.invoke(hits) ?: hits }
                    if (parsed.normalizedTerms.isEmpty()) {
                        if (isCurrentSearch(generation, raw)) {
                            mutableSearch.value = GallerySearchUiState(raw, found.withDateReason(parsed), false, true, false)
                        }
                        return@launch
                    }
                    val keys = found.mapTo(HashSet()) { it.key }
                    personKeys = keys
                    val others = scope
                    scope = { hits -> (others?.invoke(hits) ?: hits).filter { it.key in keys } }
                }
                val indexed = if (personKeys == null) parsed else parsed.copy(personIds = emptyList())
                val scopeFilter = scope
                val libraryDao = runtime.value?.database?.libraryDao()
                // Filter-only RAW / selfie queries are listed from the library: the index is capped per page and
                // post-filtering it would show a handful of a count in the hundreds.
                val cursor = if (libraryDao != null && isLibraryOnlyTypeQuery(parsed)) {
                    com.librestatic.lightforge.core.data.LibraryTypeSearchCursor(
                        libraryDao, raw, parsed.rawOnly, parsed.selfieOnly, parsed.folderPath?.let(::likePrefixPattern),
                        qrOnly = parsed.hasQr, annotation = com.librestatic.lightforge.core.data.annotationFilterOf(parsed),
                    )
                } else repository.search(indexed, 100, scopeFilter)
                if (!isCurrentSearch(generation, raw)) {
                    cursor.close()
                    return@launch
                }
                val withServers = if (personKeys == null && serversShown.first() && com.librestatic.lightforge.core.data.asksForFavorites(parsed)) {
                    runtime.value?.serverItems?.favoriteHits(parsed)?.takeIf { it.isNotEmpty() }
                        ?.let { com.librestatic.lightforge.core.data.ServerFavoritesCursor(cursor, it) }
                } else null
                searchCursor = withServers ?: cursor
                val indexPage = (withServers ?: cursor).nextPage()
                val annotationFilter = com.librestatic.lightforge.core.data.annotationTextFilterOf(parsed)
                // Free text also matches the user's tags and descriptions, which the index does not hold.
                val page = if (libraryDao != null && parsed.normalizedTerms.isNotEmpty()) {
                    val own = com.librestatic.lightforge.core.data.LibraryTypeSearchCursor(
                        libraryDao, raw, parsed.rawOnly, parsed.selfieOnly, parsed.folderPath?.let(::likePrefixPattern),
                        qrOnly = parsed.hasQr, annotation = com.librestatic.lightforge.core.data.annotationTextFilterOf(parsed),
                    ).nextPage().hits.filter { personKeys?.contains(it.key) != false }
                    val seen = indexPage.hits.mapTo(HashSet()) { it.key }
                    indexPage.copy(hits = indexPage.hits + own.filter { it.key !in seen })
                } else indexPage
                // A city or country, in the app language or in English, also finds the photos taken there.
                val placeHits = runtime.value?.database?.let { database ->
                    placePhotoHits(
                        parsed, GalleryPlacesSource(getApplication(), database), momentTitleGazetteer, placeWording.value.names,
                    ) { database.libraryDao().media(it.volumeName, it.mediaStoreId) }
                }.orEmpty().let { hits -> scopeFilter?.invoke(hits) ?: hits }
                // Filter-only queries such as "favorites" have no text to embed; semantic hits
                // would add unrelated photos to an exact filter.
                var semanticUnavailable = false
                val semanticHits = if (parsed.normalizedTerms.isEmpty()) emptyList()
                else try {
                    // A recognized date expression is a filter, not part of what the photos should look like.
                    val semanticQuery = if (parsed.dateChip == null) raw else parsed.normalizedTerms.joinToString(" ")
                    semanticSearchEngine?.search(semanticQuery).orEmpty()
                        .let { hits -> scopeFilter?.invoke(hits) ?: hits }
                        .filter(parsed::acceptsHit)
                        .let { hits -> withoutRuledOutPets(raw, hits) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Throwable) {
                    // Model, LiteRT or lease failures fall back to keyword results, visibly.
                    android.util.Log.w("GalleryViewModel", "Semantic search failed", failure)
                    semanticUnavailable = true
                    emptyList()
                }
                searchAnnotationFilter = annotationFilter
                val fused = fuseSearchHits(page.hits.withPlaceHits(placeHits), semanticHits).withDateReason(parsed)
                val hits = if (petCollectionOnly) fused
                    else fused.withFileNamesFirst(libraryDao, fileNameQueryOf(parsed), parsed, scopeFilter)
                if (isCurrentSearch(generation, raw)) {
                    mutableSearch.value = GallerySearchUiState(
                        raw,
                        hits.withSearchAnnotationReasons(annotationFilter),
                        false,
                        page.isTerminal,
                        false,
                        semanticUnavailable,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                if (isCurrentSearch(generation, raw)) {
                    mutableSearch.value = GallerySearchUiState(raw, error = true, petCollectionOnly = petCollectionOnly)
                }
            }
        }
    }

    @Volatile private var searchHemisphere: Hemisphere? = null

    /** The parser for the Search tab: natural-language dates follow the device clock, locale week and hemisphere. */
    fun searchQueryParser(): SearchQueryParser {
        val locale = java.util.Locale.getDefault()
        return SearchQueryParser(
            clock = java.time.Clock.systemDefaultZone(),
            hemisphere = searchHemisphere ?: hemisphereForRegion(locale.country) ?: Hemisphere.North,
            weekStart = java.time.temporal.WeekFields.of(locale).firstDayOfWeek,
            language = locale.language,
        )
    }

    /** The date chip for [raw] as typed, so the Search field shows how a date expression is read. */
    fun searchDateChip(raw: String): DateChip? = if (raw.isBlank()) null else searchQueryParser().parse(raw).dateChip

    /** Locale region first; a region-less locale falls back to where most geotagged photos were taken. */
    private suspend fun resolveSearchHemisphere(database: GalleryDatabase) {
        if (searchHemisphere != null || hemisphereForRegion(java.util.Locale.getDefault().country) != null) return
        searchHemisphere = runCatching {
            hemisphereFromPhotoLatitudes(database.placesDao().placeCells(60).map { it.latitude to it.itemCount })
        }.getOrNull()
    }

    /** Hits inside a typed date expression also matched by date; the chip already says so, the tile says it per hit. */
    private fun List<MediaSearchHit>.withDateReason(parsed: ParsedSearchQuery): List<MediaSearchHit> =
        if (parsed.dateChip == null) this else map {
            it.copy(reasons = SearchMatchReason.merge(it.reasons, listOf(SearchMatchReason(SearchMatchReason.Kind.Date))))
        }

    /** Combines the filters the index cannot judge itself: `in:`, `type:raw`, `type:selfie` and `has:qr`. */
    private fun searchScopeFilter(parsed: ParsedSearchQuery): (suspend (List<MediaSearchHit>) -> List<MediaSearchHit>)? {
        val filters = buildList {
            parsed.folderPath?.let { add(folderScopeFilter(it)) }
            if (parsed.rawOnly) add(libraryIdFilter { db, volume, ids -> db.rawMediaIds(volume, ids) })
            if (parsed.selfieOnly) add(libraryIdFilter { db, volume, ids -> db.libraryDao().idsInSelfieFolders(volume, ids) })
            if (parsed.hasQr) add(libraryIdFilter { db, volume, ids -> db.libraryDao().idsWithQr(volume, ids) })
            if (parsed.tags.isNotEmpty()) {
                add(libraryIdFilter { db, volume, ids -> db.annotationDao().idsWithAllTags(volume, ids, parsed.tags, parsed.tags.size) })
            }
            if (parsed.ratingMin != null || parsed.ratingMax != null) {
                add(libraryIdFilter { db, volume, ids ->
                    db.annotationDao().idsWithRating(volume, ids, parsed.ratingMin ?: 0, parsed.ratingMax ?: 5)
                })
            }
        }
        if (filters.isEmpty()) return null
        return { hits -> filters.fold(hits) { remaining, filter -> if (remaining.isEmpty()) remaining else filter(remaining) } }
    }

    /** Keeps the hits whose ids [matching] returns for their volume, judged from the library index. */
    private fun libraryIdFilter(
        matching: suspend (GalleryDatabase, String, List<Long>) -> List<Long>,
    ): suspend (List<MediaSearchHit>) -> List<MediaSearchHit> = { hits ->
        val database = runtime.value?.database
        if (database == null) emptyList() else {
            val inside = hits.groupBy { it.key.volumeName }.flatMap { (volume, group) ->
                group.map { it.key.mediaStoreId }.chunked(500).flatMap { ids -> matching(database, volume, ids).map { volume to it } }
            }.toSet()
            hits.filter { (it.key.volumeName to it.key.mediaStoreId) in inside }
        }
    }

    /** Keeps the search hits inside the folder an `in:` token names (and below it), judged from the library index. */
    private fun folderScopeFilter(folderPath: String): suspend (List<MediaSearchHit>) -> List<MediaSearchHit> = { hits ->
        val dao = runtime.value?.database?.libraryDao()
        if (dao == null) {
            emptyList()
        } else {
            val pattern = likePrefixPattern(folderPath)
            val inside = hits.groupBy { it.key.volumeName }.flatMap { (volume, group) ->
                group.map { it.key.mediaStoreId }.chunked(500).flatMap { ids -> dao.idsInFolder(volume, ids, pattern).map { volume to it } }
            }.toSet()
            hits.filter { (it.key.volumeName to it.key.mediaStoreId) in inside }
        }
    }

    private fun fuseSearchHits(keyword: List<MediaSearchHit>, semantic: List<MediaSearchHit>): List<MediaSearchHit> {
        if (semantic.isEmpty()) return keyword
        fun MediaSearchHit.encodedKey() = "${key.volumeName}:${key.mediaStoreId}"
        val keywordByKey = keyword.associateBy { it.encodedKey() }
        val semanticByKey = semantic.associateBy { it.encodedKey() }
        val byKey = keywordByKey + semanticByKey
        return ReciprocalRankFusion.fuse(
            keyword.map { RankedSemanticKey(it.encodedKey(), it.debug.rankingSignal) },
            semantic.map { RankedSemanticKey(it.encodedKey(), it.debug.rankingSignal) },
        ).mapNotNull { fused ->
            byKey[fused.key]?.let { hit ->
                hit.copy(
                    debug = SearchRankingDebug(
                        mutableSearch.value.query,
                        "hybrid-rrf",
                        fused.score,
                        hit.debug.matchedProperties,
                    ),
                    reasons = SearchMatchReason.merge(keywordByKey[fused.key]?.reasons.orEmpty(), semanticByKey[fused.key]?.reasons.orEmpty()),
                )
            }
        }
    }

    fun setSemanticSearchEnabled(enabled: Boolean) = updateLocalAnalysisSwitches {
        it.withFeature(LocalAnalysisFeature.Semantic, enabled)
    }

    private fun runSemanticSearch(enabled: Boolean) {
        semanticModelManager?.setEnabled(enabled)
        // Turning semantic search on is the user's consent to fetch the recommended model.
        if (enabled) semanticModelManager?.ensureAutomaticDownload(localAnalysisAccepted = true)
    }
    fun downloadSemanticModel(modelId: String) {
        semanticModelManager?.download(modelId, userInitiated = true)
    }
    fun cancelSemanticModelDownload(modelId: String) { semanticModelManager?.cancelDownload(modelId) }
    fun activateSemanticModel(modelId: String, allowUnsupported: Boolean) {
        semanticModelManager?.activate(modelId, allowUnsupported)
    }
    fun deleteSemanticModel(modelId: String) { semanticModelManager?.deleteModel(modelId) }
    fun deleteAllSemanticModels() { semanticModelManager?.deleteAllModels() }
    fun useAutomaticSemanticModel() { semanticModelManager?.useAutomaticSelection() }

    private fun cancelSearchExecution(): Long {
        searchJob?.cancel()
        searchJob = null
        searchCursor?.close()
        searchCursor = null
        return ++searchGeneration
    }

    private fun isCurrentSearch(generation: Long, raw: String): Boolean =
        searchGeneration == generation && mutableSearch.value.query.trim() == raw

    private suspend fun faceSearchHits(raw: String): List<MediaSearchHit>? {
        val concept = when (SearchVocabulary.resolve(raw)) {
            SearchConcept.Me -> SearchConcept.Me
            SearchConcept.People -> SearchConcept.People
            else -> return null
        }
        val repository = runtime.value?.database?.let(::PeopleRepository) ?: return emptyList()
        val rows = if (concept == SearchConcept.Me) {
            repository.meMatches().map { it.media to it.match.similarity.toDouble() }
        } else {
            repository.people().first().flatMap { person ->
                repository.members(person.cluster.clusterId).map {
                    it.media to it.membership.similarity.toDouble()
                }
            }
        }
        return rows
            .distinctBy { (media) -> MediaKey(media.volumeName, media.mediaStoreId) }
            .sortedByDescending { (media) -> media.timelineSortMillis }
            .take(200)
            .map { (media, similarity) ->
                personHit(raw, media, similarity, "face-${concept.name.lowercase(java.util.Locale.ROOT)}")
            }
    }

    private fun personHit(raw: String, media: MediaItemEntity, similarity: Double, signal: String) = MediaSearchHit(
        key = MediaKey(media.volumeName, media.mediaStoreId),
        kind = if (media.mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO) MediaKind.Video else MediaKind.Image,
        displayName = media.displayName,
        timelineSortMillis = media.timelineSortMillis,
        generationModified = media.generationModified,
        favorite = media.isFavorite,
        debug = SearchRankingDebug(raw, signal, similarity, listOf("faceEmbedding")),
        durationMillis = media.durationMillis,
        width = media.width,
        height = media.height,
        reasons = listOf(SearchMatchReason(SearchMatchReason.Kind.Person)),
    )

    /**
     * Dog and cat searches read the same labels as the pet collection counts, so the Collections tile and Search
     * always agree. A typed search also takes the items whose own text says the word; null is any other search.
     */
    private suspend fun petSearchCursor(
        raw: String,
        collectionOnly: Boolean,
    ): com.librestatic.lightforge.core.data.PetSearchCursor? {
        // A Collections tile names the animal in the app language; a typed "chat" may be a conversation.
        val language = if (collectionOnly) null else java.util.Locale.getDefault().language
        val label = petLabelOf(SearchVocabulary.petAskedFor(raw, language)) ?: return null
        val database = runtime.filterNotNull().first().database
        return com.librestatic.lightforge.core.data.PetSearchCursor(
            database.libraryDao(), database.annotationDao(), raw, label,
            words = if (collectionOnly) emptySet() else SearchVocabulary.spellings(raw),
        )
    }

    private fun petLabelOf(concept: SearchConcept?): String? = when (concept) {
        SearchConcept.Dog -> com.librestatic.lightforge.core.ml.PetType.Dog.canonicalLabel
        SearchConcept.Cat -> com.librestatic.lightforge.core.ml.PetType.Cat.canonicalLabel
        else -> null
    }

    /**
     * Looks are a guess, the pet recogniser is not: in a query that names a pet among other words, the photos
     * the recogniser already checked without finding that pet are left out of the look-alike [hits]. Those whose own
     * tags, description, name or text say the word stay: the recogniser can miss a pet the person named.
     */
    private suspend fun withoutRuledOutPets(raw: String, hits: List<MediaSearchHit>): List<MediaSearchHit> {
        val language = java.util.Locale.getDefault().language
        val pets = SearchVocabulary.petsNamedIn(raw, language)
        val labels = pets.mapNotNull(::petLabelOf)
        val database = runtime.value?.database
        if (hits.isEmpty() || labels.isEmpty() || database == null) return hits
        val dao = database.libraryDao()
        val byVolume = hits.groupBy({ it.key.volumeName }, { it.key.mediaStoreId })
        // "Dog and cat" keeps the photos with either of them.
        val ruledOut = labels.map { label ->
            byVolume.flatMap { (volume, ids) ->
                ids.chunked(500).flatMap { chunk -> dao.idsAnalysedWithoutLabel(volume, chunk, label) }.map { MediaKey(volume, it) }
            }.toSet()
        }.reduce { one, other -> one intersect other }
        val named = com.librestatic.lightforge.core.data.keysSayingAnyOf(
            pets.flatMapTo(HashSet()) { SearchVocabulary.wordsFor(it, language) },
            hits.filter { it.key in ruledOut }, dao, database.annotationDao(),
        )
        return hits.filterNot { it.key in ruledOut && it.key !in named }
    }

    private var searchAnnotationFilter = com.librestatic.lightforge.core.data.LibraryAnnotationFilter.None

    /** Tag, description and rating reasons for the hits that matched through the user's annotations. */
    private suspend fun List<MediaSearchHit>.withSearchAnnotationReasons(filter: com.librestatic.lightforge.core.data.LibraryAnnotationFilter): List<MediaSearchHit> {
        val dao = runtime.value?.database?.annotationDao() ?: return this
        return withDataAnnotationReasons(filter, dao)
    }

    fun loadMoreSearch() {
        val cursor = searchCursor ?: return
        if (mutableSearch.value.loading || mutableSearch.value.terminal) return
        val generation = searchGeneration
        val raw = mutableSearch.value.query.trim()
        mutableSearch.value = mutableSearch.value.copy(loading = true)
        searchJob = viewModelScope.launch {
            runCatching { cursor.nextPage().let { it.copy(hits = it.hits.withSearchAnnotationReasons(searchAnnotationFilter)) } }.onSuccess { page ->
                if (isCurrentSearch(generation, raw) && searchCursor === cursor) {
                    mutableSearch.value = mutableSearch.value.copy(
                        hits = (mutableSearch.value.hits + page.hits).distinctBy { hit ->
                            "${hit.key.volumeName}:${hit.key.mediaStoreId}"
                        },
                        loading = false,
                        terminal = page.isTerminal,
                    )
                }
            }.onFailure {
                if (it is CancellationException) throw it
                if (isCurrentSearch(generation, raw)) {
                    mutableSearch.value = mutableSearch.value.copy(loading = false, error = true)
                }
            }
        }
    }

    /** The OCR match of [key] when the viewer was opened from a search result list; null otherwise. */
    fun viewerSearchReason(key: MediaKey): SearchMatchReason? =
        if (viewerQuery.scope !is MediaQuery.Scope.Search) null
        else mutableSearch.value.hits.firstOrNull { it.key == key }?.reasons?.firstOrNull { it.snippet != null }

    fun openSearchHit(hit: MediaSearchHit) {
        viewModelScope.launch {
            val active = runtime.value ?: return@launch
            val media = if (hit.key.isServer) active.serverItems.shown(hit.key.mediaStoreId)?.toTimelineMedia()
                else active.database.libraryDao().media(hit.key.volumeName, hit.key.mediaStoreId)?.toTimelineMedia()
            openMedia(
                media ?: return@launch,
                MediaQuery(scope = MediaQuery.Scope.Search(mutableSearch.value.query.trim().lowercase())),
            )
        }
    }

    fun acceptLocalAnalysisDefaults() {
        localAnalysisOnboardingStore.setDecision(LocalAnalysisOnboardingDecision.Accepted)
        mutableLocalAnalysisOnboarding.value = LocalAnalysisOnboardingDecision.Accepted
        updateLocalAnalysisSwitches(fullLibrary = true) { LocalAnalysisSwitches.AllOn }
    }

    fun declineLocalAnalysisDefaults() {
        localAnalysisOnboardingStore.setDecision(LocalAnalysisOnboardingDecision.Declined)
        mutableLocalAnalysisOnboarding.value = LocalAnalysisOnboardingDecision.Declined
        updateLocalAnalysisSwitches { LocalAnalysisSwitches.AllOff }
        viewModelScope.launch {
            (localAnalysisTasks + cleanupAnalysisTasks).reversed().forEach { mlScheduler.deleteDerivedData(it) }
            refreshLocalAnalysisControls()
        }
    }

    /** "Use local analysis": off pauses every child, on restores each child's own last choice. */
    fun setAllLocalAnalysisEnabled(enabled: Boolean) =
        updateLocalAnalysisSwitches(fullLibrary = true) { it.withMaster(enabled) }

    fun setPeopleAnalysisEnabled(enabled: Boolean) = updateLocalAnalysisSwitches {
        it.withFeature(LocalAnalysisFeature.People, enabled)
    }

    fun setContentAnalysisEnabled(enabled: Boolean) = updateLocalAnalysisSwitches {
        it.withFeature(LocalAnalysisFeature.Content, enabled)
    }

    fun setCleanupAnalysisEnabled(enabled: Boolean) = updateLocalAnalysisSwitches {
        it.withFeature(LocalAnalysisFeature.Cleanup, enabled)
    }

    fun setQrCodeAnalysisEnabled(enabled: Boolean) {
        updateLocalAnalysisSwitches { it.withFeature(LocalAnalysisFeature.QrCodes, enabled) }
        // Switching the feature off removes what it stored; the master switch only pauses and keeps it.
        if (!enabled) viewModelScope.launch { qrAnalysisTasks.forEach { mlScheduler.deleteDerivedData(it) } }
    }

    /**
     * Persists the new switch state and starts or stops only the features whose effective state
     * changed. [fullLibrary] keeps the master switch's historical full-library pass.
     */
    private fun updateLocalAnalysisSwitches(
        fullLibrary: Boolean = false,
        transform: (LocalAnalysisSwitches) -> LocalAnalysisSwitches,
    ) {
        val previous = mutableLocalAnalysisSwitches.value
        val next = transform(previous)
        localAnalysisSwitchStore.save(next)
        mutableLocalAnalysisSwitches.value = next
        val changes = previous.changedTo(next)
        changes.forEach { (feature, active) ->
            when (feature) {
                LocalAnalysisFeature.People -> runPeopleAnalysis(active)
                LocalAnalysisFeature.Content -> runContentAnalysis(active)
                LocalAnalysisFeature.Cleanup -> runCleanupAnalysis(active)
                LocalAnalysisFeature.Pets -> if (active) runPetCollections() else stopPetCollections()
                LocalAnalysisFeature.Semantic -> runSemanticSearch(active)
                LocalAnalysisFeature.QrCodes -> runQrAnalysis(active)
            }
        }
        // Pet collections also need image labels; stop them once neither feature wants them.
        if (!next.isActive(LocalAnalysisFeature.Content) && !next.isActive(LocalAnalysisFeature.Pets)) {
            contentAnalysisTasks.forEach { mlScheduler.setConsent(it, false) }
        }
        if (fullLibrary && changes.any { it.value }) viewModelScope.launch {
            if (changes[LocalAnalysisFeature.People] == true) mlScheduler.restart(MlTaskType.FaceDetection, MlRunMode.FullLibrary)
            if (changes[LocalAnalysisFeature.Content] == true) {
                contentAnalysisTasks.forEach { mlScheduler.restart(it, MlRunMode.FullLibrary) }
            }
            if (changes[LocalAnalysisFeature.QrCodes] == true) mlScheduler.restart(MlTaskType.QrCodes, MlRunMode.FullLibrary)
            refreshLocalAnalysisControls()
        }
        refreshLocalAnalysisControls()
    }

    private fun runPeopleAnalysis(enabled: Boolean) {
        if (enabled) {
            peopleAnalysisTasks.forEach {
                mlScheduler.grantConsent(it)
                mlScheduler.unpause(it)
            }
            enqueueNextPeopleStage()
            monitorFaceProgress()
            monitorPeopleProgress()
        } else {
            peopleAnalysisTasks.forEach { mlScheduler.setConsent(it, false) }
            faceProgressJob?.cancel()
            peopleProgressJob?.cancel()
            mutableFaceAnalysis.value = mlScheduler.controlState(MlTaskType.FaceDetection)
            mutablePeopleAnalysis.value = peopleControlState()
        }
    }

    private fun runQrAnalysis(enabled: Boolean) {
        qrAnalysisTasks.forEach {
            if (enabled) {
                mlScheduler.grantConsent(it)
                mlScheduler.unpause(it)
                mlScheduler.enqueue(it, MlRunMode.Recent)
            } else {
                mlScheduler.setConsent(it, false)
            }
        }
    }

    private fun runContentAnalysis(enabled: Boolean) {
        if (enabled) {
            contentAnalysisTasks.forEach {
                mlScheduler.grantConsent(it)
                mlScheduler.unpause(it)
                mlScheduler.enqueue(it, MlRunMode.Recent)
            }
            mutableDetectedContentEnabled.value = true
            monitorPetProgress()
        } else {
            contentAnalysisTasks.forEach { mlScheduler.setConsent(it, false) }
            petProgressJob?.cancel()
            mutableDetectedContentEnabled.value = false
            mutablePetAnalysis.value = mlScheduler.controlState(MlTaskType.ImageLabels)
        }
    }

    fun deleteAllLocalAnalysisData() {
        updateLocalAnalysisSwitches { it.withMaster(false) }
        viewModelScope.launch {
            (localAnalysisTasks + cleanupAnalysisTasks).reversed().forEach { mlScheduler.deleteDerivedData(it) }
            refreshLocalAnalysisControls()
        }
    }

    private fun refreshLocalAnalysisControls() {
        mutableDetectedContentEnabled.value = contentAnalysisTasks.all(mlScheduler::hasConsent)
        mutableFaceAnalysis.value = mlScheduler.controlState(MlTaskType.FaceDetection)
        mutablePeopleAnalysis.value = peopleControlState()
        mutablePetAnalysis.value = mlScheduler.controlState(MlTaskType.ImageLabels)
    }

    fun enableFaceDetection() {
        mlScheduler.grantConsent(MlTaskType.FaceDetection)
        mlScheduler.enqueue(MlTaskType.FaceDetection, MlRunMode.Recent)
        monitorFaceProgress()
    }

    fun pauseFaceDetection() {
        mlScheduler.pause(MlTaskType.FaceDetection)
        mutableFaceAnalysis.value = mlScheduler.controlState(MlTaskType.FaceDetection)
        faceProgressJob?.cancel()
    }

    fun resumeFaceDetection() {
        mlScheduler.resume(MlTaskType.FaceDetection, MlRunMode.Recent)
        monitorFaceProgress()
    }

    fun analyzeAllFaces() {
        viewModelScope.launch {
            mlScheduler.restart(MlTaskType.FaceDetection, MlRunMode.FullLibrary)
            monitorFaceProgress()
        }
    }

    fun deleteFaceDetectionData() {
        viewModelScope.launch {
            mlScheduler.deleteDerivedData(MlTaskType.FaceDetection)
            faceProgressJob?.cancel()
            peopleProgressJob?.cancel()
            mutableSelectedPerson.value = null
            mutableSelectedPersonMembers.value = emptyList()
            mutableMe.value = null
            mutableFaceAnalysis.value = mlScheduler.controlState(MlTaskType.FaceDetection)
            mutablePeopleAnalysis.value = peopleControlState()
        }
    }

    fun enablePeopleRecognition() = setPeopleAnalysisEnabled(true)

    fun pausePeopleRecognition() {
        listOf(MlTaskType.FaceDetection, MlTaskType.FaceEmbeddings, MlTaskType.PersonClustering).forEach(mlScheduler::pause)
        mutablePeopleAnalysis.value = peopleControlState()
        peopleProgressJob?.cancel()
    }

    fun resumePeopleRecognition() {
        listOf(MlTaskType.FaceDetection, MlTaskType.FaceEmbeddings, MlTaskType.PersonClustering).forEach {
            mlScheduler.grantConsent(it)
            mlScheduler.unpause(it)
        }
        enqueueNextPeopleStage()
        mutablePeopleAnalysis.value = peopleControlState()
        monitorFaceProgress()
        monitorPeopleProgress()
    }

    fun analyzeAllPeople() {
        viewModelScope.launch {
            listOf(MlTaskType.FaceDetection, MlTaskType.FaceEmbeddings, MlTaskType.PersonClustering).forEach(mlScheduler::grantConsent)
            // All engines query missing/stale rows. Keep valid detections, embeddings and
            // memberships instead of rebuilding the complete people database.
            mlScheduler.restart(MlTaskType.FaceDetection, MlRunMode.FullLibrary)
            monitorFaceProgress()
            monitorPeopleProgress()
        }
    }

    fun deletePeopleRecognitionData() {
        viewModelScope.launch {
            listOf(MlTaskType.PersonClustering, MlTaskType.FaceEmbeddings, MlTaskType.FaceDetection).forEach {
                mlScheduler.deleteDerivedData(it)
            }
            peopleRefreshGeneration.value++
            peopleProgressJob?.cancel()
            faceProgressJob?.cancel()
            mutableSelectedPerson.value = null
            mutableSelectedPersonMembers.value = emptyList()
            mutableMe.value = null
            mutableFaceAnalysis.value = mlScheduler.controlState(MlTaskType.FaceDetection)
            mutablePeopleAnalysis.value = peopleControlState()
        }
    }

    fun openPerson(clusterId: String) {
        val selected = peopleSummaries.value.firstOrNull { it.clusterId == clusterId } ?: return
        mutableSelectedPerson.value = selected
        personMemberLimit = PersonMemberPageSize
        loadPersonMembers(clusterId)
    }

    /** The person page is a lazy grid; it asks for the next page when it reaches the end. */
    fun loadMorePersonMembers() {
        val clusterId = mutableSelectedPerson.value?.clusterId ?: return
        if (mutableSelectedPersonMembers.value.size < personMemberLimit) return
        personMemberLimit += PersonMemberPageSize
        loadPersonMembers(clusterId)
    }

    private fun loadPersonMembers(clusterId: String) {
        viewModelScope.launch {
            val repo = runtime.value?.database?.let(::PeopleRepository) ?: return@launch
            val members = repo.members(clusterId, personMemberLimit).map {
                personMemberCard(it.media, it.membership.faceOrdinal)
            }
            if (mutableSelectedPerson.value?.clusterId == clusterId) mutableSelectedPersonMembers.value = members
        }
    }

    fun openMediaByKey(key: MediaKey, sourceQuery: MediaQuery = MediaQuery()) {
        viewModelScope.launch {
            if (key.isServer) {
                runtime.value?.serverItems?.shown(key.mediaStoreId)?.let { openMedia(it.toTimelineMedia(), sourceQuery) }
                return@launch
            }
            val row = runtime.value?.database?.libraryDao()?.media(key.volumeName, key.mediaStoreId) ?: return@launch
            if (!row.isAccessible || row.isTrashed) return@launch
            openMedia(row.toTimelineMedia(), sourceQuery)
        }
    }

    fun mergePersonInto(sourceClusterId: String, targetClusterId: String) {
        viewModelScope.launch {
            val repo = runtime.value?.database?.let(::PeopleRepository) ?: return@launch
            try {
                repo.merge(targetClusterId, sourceClusterId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                // A concurrent clustering pass can remove either person; keep the page as is.
                android.util.Log.w("GalleryViewModel", "Merging people failed", failure)
                return@launch
            }
            peopleRefreshGeneration.value++
            // The merged person no longer exists; show the person it joined.
            peopleSummaries.first { people -> people.none { it.clusterId == sourceClusterId } }
            openPerson(targetClusterId)
        }
    }

    fun splitPersonFaces(clusterId: String, faces: List<PersonMemberCardUi>) {
        viewModelScope.launch {
            val repo = runtime.value?.database?.let(::PeopleRepository) ?: return@launch
            try {
                repo.split(clusterId, faces.map { FaceIdentityKey(it.key.volumeName, it.key.mediaStoreId, it.faceOrdinal) })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                android.util.Log.w("GalleryViewModel", "Splitting a person failed", failure)
                return@launch
            }
            val before = peopleSummaries.value.firstOrNull { it.clusterId == clusterId }?.memberCount
            peopleRefreshGeneration.value++
            loadPersonMembers(clusterId)
            // The header count comes from the people summary; refresh it so it matches the grid.
            val updated = kotlinx.coroutines.withTimeoutOrNull(5_000L) {
                peopleSummaries.first { people -> people.firstOrNull { it.clusterId == clusterId }?.memberCount != before }
            }?.firstOrNull { it.clusterId == clusterId }
            if (updated != null && mutableSelectedPerson.value?.clusterId == clusterId) mutableSelectedPerson.value = updated
        }
    }

    private fun runCleanupAnalysis(enabled: Boolean) {
        cleanupAnalysisTasks.forEach {
            if (enabled) {
                mlScheduler.grantConsent(it)
                mlScheduler.unpause(it)
                mlScheduler.enqueue(it, MlRunMode.FullLibrary)
            } else mlScheduler.setConsent(it, false)
        }
        mutableCleanupAnalysisEnabled.value = enabled
    }

    private suspend fun loadCleanup(
        active: GalleryRuntime,
        summary: CleanupSummary,
        enabled: Boolean,
        categories: List<StorageCategoryRow>,
        folders: List<StorageFolderRow>,
    ): CleanupUiState =
        withContext(Dispatchers.IO) {
            val repository = CleanupRepository(active.database)
            val storedKeeps = repository.keepChoices()
            val dao = active.database.libraryDao()
            val loaded = ExactDuplicateRepository(active.database).groups(null, CleanupGroupLimit).map { group ->
                val members = active.selectionTargets.page(repository.exactDuplicateGroupQuery(group), null, CleanupPreviewLimit)
                    .map { it.key }
                val keep = effectiveCleanupKeep(group.recommendedKeep, storedKeeps[group.id], members)
                group.copy(recommendedKeep = keep) to members
            }
            cleanupGroups = loaded.associate { (group, _) -> group.id to group }
            val largeVideos = repository.largeVideosQuery()
            val blurry = repository.blurryCandidatesQuery()
            val screenshots = repository.screenshotsQuery()
            CleanupUiState(
                loading = false,
                analysisEnabled = enabled,
                duplicateGroups = loaded.map { (group, members) ->
                    CleanupDuplicateGroupUi(
                        id = group.id,
                        members = members,
                        keep = group.recommendedKeep,
                        memberCount = group.memberCount,
                        recoverableBytes = group.recoverableBytes,
                        memberFolders = cleanupCopyLabels(
                            members.mapNotNull { key -> dao.media(key.volumeName, key.mediaStoreId)?.let { key to it } },
                        ),
                    )
                },
                duplicateGroupCount = summary.exactGroupCount,
                duplicateBytes = summary.exactRecoverableBytes,
                largeVideos = active.selectionTargets.page(largeVideos, null, CleanupPreviewLimit).map { it.key },
                largeVideoCount = active.selectionTargets.count(largeVideos),
                largeVideoBytes = summary.largeVideoBytes,
                screenshots = active.selectionTargets.page(screenshots, null, CleanupPreviewLimit).map { it.key },
                screenshotCount = active.selectionTargets.count(screenshots),
                screenshotBytes = summary.screenshotBytes,
                blurry = active.selectionTargets.page(blurry, null, CleanupPreviewLimit).map { it.key },
                blurryCount = active.selectionTargets.count(blurry),
                blurryBytes = summary.blurryBytes,
                storage = storageBreakdownUi(categories, folders, deviceStorageBytes(getApplication())),
            )
        }

    /** Remembers which copy of a duplicate group to keep, then refreshes the cleanup state. */
    fun setCleanupKeep(groupId: String, key: MediaKey) {
        val active = runtime.value ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { CleanupRepository(active.database).setKeepChoice(groupId, key) }
            // The summary flow does not change when only the choice does, so force a reload.
            cleanupKeepRevision.value++
        }
    }

    /** Every copy except the effective keep goes through the shared select-all trash pipeline. */
    fun trashDuplicateCopies(groupId: String) {
        val group = cleanupGroups[groupId] ?: return
        val query = runtime.value?.database?.let(::CleanupRepository)?.exactDuplicateGroupQuery(group) ?: return
        beginQueryAction(SelectionSpec.queryAll(query, listOf(group.recommendedKeep)), MediaAction.Trash(true))
    }

    fun trashCleanupSection(section: CleanupSection) {
        val repository = runtime.value?.database?.let(::CleanupRepository) ?: return
        beginQueryAction(SelectionSpec.queryAll(cleanupSectionQuery(repository, section)), MediaAction.Trash(true))
    }

    private fun cleanupSectionQuery(repository: CleanupRepository, section: CleanupSection) = when (section) {
        CleanupSection.LargeVideos -> repository.largeVideosQuery()
        CleanupSection.Screenshots -> repository.screenshotsQuery()
        CleanupSection.Blurry -> repository.blurryCandidatesQuery()
    }

    /** Opens a cleanup item so the viewer pages through the list it was opened from. */
    fun openCleanupMedia(key: MediaKey, list: CleanupList) {
        val repository = runtime.value?.database?.let(::CleanupRepository) ?: return
        val query = when (list) {
            is CleanupList.DuplicateGroup -> cleanupGroups[list.groupId]?.let(repository::exactDuplicateGroupQuery)
            is CleanupList.Section -> cleanupSectionQuery(repository, list.section)
        } ?: return openMediaByKey(key)
        openMediaByKey(key, query)
    }

    fun unhidePerson(clusterId: String) {
        viewModelScope.launch {
            runtime.value?.database?.let(::PeopleRepository)?.unhide(clusterId)
            peopleRefreshGeneration.value++
        }
    }

    fun closePerson() {
        mutableSelectedPerson.value = null
        mutableSelectedPersonMembers.value = emptyList()
    }

    fun renamePerson(clusterId: String, name: String?) {
        viewModelScope.launch {
            runtime.value?.database?.let(::PeopleRepository)?.rename(clusterId, name)
            peopleRefreshGeneration.value++
            mutableSelectedPerson.value = mutableSelectedPerson.value?.takeIf { it.clusterId == clusterId }?.copy(displayName = name)
        }
    }

    fun hidePerson(clusterId: String) {
        viewModelScope.launch {
            runtime.value?.database?.let(::PeopleRepository)?.hide(clusterId)
            peopleRefreshGeneration.value++
            mutableSelectedPerson.value = null
            mutableSelectedPersonMembers.value = emptyList()
        }
    }

    fun setSelectedPersonAsMe(clusterId: String) {
        viewModelScope.launch {
            runtime.value?.database?.let(::PeopleRepository)?.setAsMeFromCluster(clusterId)
            refreshMeState()
        }
    }

    fun resetMe() {
        viewModelScope.launch {
            runtime.value?.database?.let(::PeopleRepository)?.resetMe()
            mutableMe.value = null
        }
    }

    fun enablePetCollections() = updateLocalAnalysisSwitches { it.withFeature(LocalAnalysisFeature.Pets, true) }

    fun disablePetCollections() = updateLocalAnalysisSwitches { it.withFeature(LocalAnalysisFeature.Pets, false) }

    private fun runPetCollections() {
        petSettings.setEnabled(true)
        mutablePetCollectionsEnabled.value = true
        mlScheduler.grantConsent(MlTaskType.ImageLabels)
        mlScheduler.unpause(MlTaskType.ImageLabels)
        // Enabling a library collection is an explicit request to classify the whole
        // library. A recent-only pass silently misses older pet photos.
        viewModelScope.launch {
            mlScheduler.restart(MlTaskType.ImageLabels, MlRunMode.FullLibrary)
            mutablePetAnalysis.value = mlScheduler.controlState(MlTaskType.ImageLabels)
            monitorPetProgress()
            kickPetIdentityAnalysis()
        }
        mutableDetectedContentEnabled.value = true
    }

    private fun stopPetCollections() {
        petSettings.setEnabled(false)
        mutablePetCollectionsEnabled.value = false
    }

    fun suppressPetType(type: PetType) {
        viewModelScope.launch {
            runtime.value?.let { DetectedContentRepository(it.database).suppressLabel(type.canonicalLabel) }
        }
    }

    fun restorePetType(type: PetType) {
        viewModelScope.launch {
            runtime.value?.let { DetectedContentRepository(it.database).unsuppressLabel(type.canonicalLabel) }
            if (mlScheduler.hasConsent(MlTaskType.ImageLabels)) {
                mlScheduler.enqueue(MlTaskType.ImageLabels, MlRunMode.Recent)
            }
        }
    }

    /** Background individual-pet analysis (WorkManager). Safe to call often; a running pass is never interrupted. */
    private fun kickPetIdentityAnalysis() {
        viewModelScope.launch {
            runCatching {
                com.librestatic.lightforge.feature.petrecognition.PetIdentityAnalysisWorker.enqueue(
                    getApplication(), com.librestatic.lightforge.feature.petrecognition.PetAnalysisTrigger.Kick,
                )
            }
        }
    }

    /**
     * Library changes, a new opt-in and app start all surface as photos left to analyze. A false-to-true
     * transition queues the worker without replacing a waiting request; it no-ops while pets are off.
     */
    private fun observePetIdentityBacklog(repository: com.librestatic.lightforge.feature.petrecognition.PetIdentityRepository) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.progress.map { it.remaining > 0 }.distinctUntilChanged().debounce(3_000L).collect { pending ->
                if (pending) runCatching {
                    com.librestatic.lightforge.feature.petrecognition.PetIdentityAnalysisWorker.enqueue(getApplication())
                }
            }
        }
    }

    private fun monitorPetProgress() {
        petProgressJob?.cancel()
        petProgressJob = viewModelScope.launch {
            while (isActive) {
                val current = mlScheduler.controlState(MlTaskType.ImageLabels)
                mutablePetAnalysis.value = current
                if (!current.requested &&
                    current.status == com.librestatic.lightforge.core.ml.MlCheckpoint.Status.Complete
                ) {
                    // The summary joins label and media tables. Re-subscribe after the final
                    // chunk so every device observes the complete counts immediately.
                    petRefreshGeneration.value++
                    // Species labels narrow the individual-pet sources, so they are ready now.
                    kickPetIdentityAnalysis()
                    break
                }
                // Nothing requested and nothing running means the worker gave up (or never ran).
                if (!current.consentGranted || current.paused || !current.isPending()) break
                delay(500)
            }
        }
    }

    private fun monitorFaceProgress() {
        faceProgressJob?.cancel()
        faceProgressJob = viewModelScope.launch {
            while (isActive) {
                val current = mlScheduler.controlState(MlTaskType.FaceDetection)
                mutableFaceAnalysis.value = current
                if (!current.consentGranted || current.paused ||
                    current.status == com.librestatic.lightforge.core.ml.MlCheckpoint.Status.Complete ||
                    !current.isPending()
                ) break
                delay(500)
            }
        }
    }

    private fun personCard(row: com.librestatic.lightforge.core.database.PersonClusterSummaryRow) = PersonCardUi(
        clusterId = row.cluster.clusterId,
        displayName = row.cluster.displayName,
        memberCount = row.visibleMemberCount,
        coverKey = row.coverVolumeName?.let { volume ->
            row.coverMediaStoreId?.let { id -> MediaKey(volume, id) }
        },
    )

    /** Distinct eligible photos with a current run, plus an ETA from the recent completion stamps. */
    private fun analysisProgress(
        state: kotlinx.coroutines.flow.StateFlow<MlControlState>,
        processed: (com.librestatic.lightforge.core.database.LibraryDao) -> Flow<Long>,
        completionTimes: suspend (com.librestatic.lightforge.core.database.LibraryDao, Long) -> List<Long>,
    ): kotlinx.coroutines.flow.StateFlow<AnalysisProgress> = runtime.filterNotNull()
        .flatMapLatest { active ->
            val dao = active.database.libraryDao()
            combine(processed(dao), dao.observeAnalysisEligiblePhotoCount(), state) { done, total, control ->
                Triple(done, total, control)
            }.conflate().map { (done, total, control) ->
                val running = control.status == com.librestatic.lightforge.core.ml.MlCheckpoint.Status.Running
                val now = System.currentTimeMillis()
                val times = if (running && total > done) completionTimes(dao, now - AnalysisEta.WindowMillis) else emptyList()
                val wait = control.waitReason?.takeIf { control.requested }?.let {
                    when (it) {
                        com.librestatic.lightforge.core.ml.MlBackoffWait.Charging -> AnalysisWait.Battery
                        com.librestatic.lightforge.core.ml.MlBackoffWait.Thermal -> AnalysisWait.Heat
                    }
                }
                AnalysisProgress.of(done, total, running, wait, times, now).also { delay(1_000) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AnalysisProgress.Empty)

    private fun MlControlState.isPending(): Boolean =
        requested || status == com.librestatic.lightforge.core.ml.MlCheckpoint.Status.Running

    private fun peopleControlState(): MlControlState {
        val tasks = listOf(MlTaskType.FaceDetection, MlTaskType.FaceEmbeddings, MlTaskType.PersonClustering)
        val states = tasks.map(mlScheduler::controlState)
        val statuses = states.mapNotNull { it.status }
        val status = when {
            statuses.any { it == com.librestatic.lightforge.core.ml.MlCheckpoint.Status.Running } -> com.librestatic.lightforge.core.ml.MlCheckpoint.Status.Running
            states.any { it.paused } -> com.librestatic.lightforge.core.ml.MlCheckpoint.Status.Paused
            statuses.size == tasks.size && statuses.all { it == com.librestatic.lightforge.core.ml.MlCheckpoint.Status.Complete } -> com.librestatic.lightforge.core.ml.MlCheckpoint.Status.Complete
            statuses.isNotEmpty() || states.any { it.requested } -> com.librestatic.lightforge.core.ml.MlCheckpoint.Status.Ready
            else -> null
        }
        val active = states.firstOrNull { it.status == com.librestatic.lightforge.core.ml.MlCheckpoint.Status.Running }
            ?: states.firstOrNull { it.requested }
            ?: states.firstOrNull { it.status != com.librestatic.lightforge.core.ml.MlCheckpoint.Status.Complete }
        return MlControlState(
            consentGranted = states.all { it.consentGranted },
            paused = states.any { it.paused },
            completedItems = states.sumOf { it.completedItems },
            status = status,
            requested = states.any { it.requested },
            runMode = active?.runMode,
            activeTask = active?.activeTask,
            waitReason = states.firstNotNullOfOrNull { it.waitReason },
        )
    }

    private fun nextPeopleTask(): MlTaskType? {
        val face = mlScheduler.checkpoint(MlTaskType.FaceDetection)
        val embeddings = mlScheduler.checkpoint(MlTaskType.FaceEmbeddings)
        val clustering = mlScheduler.checkpoint(MlTaskType.PersonClustering)
        return when {
            face?.status != com.librestatic.lightforge.core.ml.MlCheckpoint.Status.Complete -> MlTaskType.FaceDetection
            embeddings?.status != com.librestatic.lightforge.core.ml.MlCheckpoint.Status.Complete -> MlTaskType.FaceEmbeddings
            clustering?.status != com.librestatic.lightforge.core.ml.MlCheckpoint.Status.Complete -> MlTaskType.PersonClustering
            else -> null
        }
    }

    /**
     * Starts the first unfinished People stage. Later stages are chained by MlChunkWorker, so
     * this is only needed for explicit user actions and to recover a chain stopped mid-way.
     */
    private fun enqueueNextPeopleStage() {
        val next = nextPeopleTask() ?: return
        if (!mlScheduler.hasConsent(next)) return
        // Face detection may be a bounded recent update. Embedding every detected face and
        // rebuilding clusters are library-wide passes and must retain the charging gate.
        mlScheduler.enqueue(next, if (next == MlTaskType.FaceDetection) MlRunMode.Recent else MlRunMode.FullLibrary)
    }

    /** UI observer only: MlChunkWorker schedules each People stage after the previous one. */
    private fun monitorPeopleProgress() {
        peopleProgressJob?.cancel()
        peopleProgressJob = viewModelScope.launch {
            val stages = listOf(MlTaskType.FaceDetection, MlTaskType.FaceEmbeddings, MlTaskType.PersonClustering)
            // A chain stopped between stages (for example before this fix) is picked up once here.
            if (nextPeopleTask() != MlTaskType.FaceDetection && !peopleControlState().isPending()) enqueueNextPeopleStage()
            var idlePolls = 0
            while (isActive) {
                val next = nextPeopleTask()
                val current = peopleControlState()
                mutablePeopleAnalysis.value = current
                refreshMeState()
                if (next == null) {
                    // Person clustering writes several related tables in one background pass.
                    // Re-subscribing guarantees the UI observes the completed projection even
                    // on devices where Room's multi-table invalidation arrives late.
                    peopleRefreshGeneration.value++
                    break
                }
                if (stages.any { mlScheduler.controlState(it).paused }) break
                // The worker hands over between stages; two idle polls in a row mean the chain
                // stopped (gave up or lost consent) rather than being between stages.
                idlePolls = if (current.isPending()) 0 else idlePolls + 1
                if (idlePolls >= 2) break
                delay(750)
            }
        }
    }

    private suspend fun refreshMeState() {
        val repo = runtime.value?.database?.let(::PeopleRepository) ?: return
        val state = repo.meState() ?: run { mutableMe.value = null; return }
        val matches = repo.meMatches().map {
            personMemberCard(it.media, it.match.faceOrdinal)
        }
        mutableMe.value = LocalMeUiState(state.referenceCount, state.isReady, state.matchCount, matches)
    }

    /** Benchmark-build hook that runs real bundled analysis against the indexed physical library. */
    internal fun startBenchmarkMlLoad() {
        if (!BuildConfig.BUILD_TYPE.contains("benchmark", ignoreCase = true)) return
        benchmarkMlJob?.cancel()
        benchmarkMlJob = viewModelScope.launch {
            mutableEngineState.first { it == LibraryEngineState.Ready }
            val tasks = listOf(MlTaskType.ImageLabels, MlTaskType.Ocr, MlTaskType.Similarity)
            tasks.forEach { mlScheduler.deleteDerivedData(it) }
            tasks.forEach {
                mlScheduler.grantConsent(it)
                check(mlScheduler.enqueue(it, MlRunMode.Recent))
            }
            var observedRunning = false
            while (isActive) {
                val checkpoints = tasks.mapNotNull(mlScheduler::checkpoint)
                observedRunning = observedRunning || checkpoints.any {
                    it.status == com.librestatic.lightforge.core.ml.MlCheckpoint.Status.Running
                }
                val complete = checkpoints.size == tasks.size && checkpoints.all {
                        it.status == com.librestatic.lightforge.core.ml.MlCheckpoint.Status.Complete
                    }
                mutableBenchmarkMlRunning.value = observedRunning && !complete
                if (complete) break
                delay(50)
            }
            mutableBenchmarkMlRunning.value = false
        }
    }

    private val mutablePendingFolderShortcut = MutableStateFlow<FolderLocation?>(null)

    /** A folder a launcher shortcut asked to open; the screen opens it and calls [consumeFolderShortcut]. */
    val pendingFolderShortcut = mutablePendingFolderShortcut.asStateFlow()

    fun consumeFolderShortcut() {
        mutablePendingFolderShortcut.value = null
    }

    private val mutablePendingSystemDestination = MutableStateFlow<SystemDestination?>(null)

    /** A screen a shortcut, the Quick Settings tile or a widget asked to open; see [consumeSystemDestination]. */
    internal val pendingSystemDestination = mutablePendingSystemDestination.asStateFlow()

    fun consumeSystemDestination() {
        mutablePendingSystemDestination.value = null
    }

    fun openExternal(intent: Intent): Boolean {
        intent.systemDestination()?.let {
            mutablePendingSystemDestination.value = it
            return true
        }
        intent.folderShortcutLocation()?.let {
            mutablePendingFolderShortcut.value = it
            return true
        }
        val action = intent.action
        val uri = intent.data ?: return false
        if (action != Intent.ACTION_VIEW && action != Intent.ACTION_EDIT) return false
        // Activity recreation replays its original Intent before runtime initialization.
        // Keep the restored draft authoritative until an explicit checked recovery.
        if (externalVideoDraftIsRestoring(pendingRestoredExternalVideoEditor ?: externalVideoEditorSnapshot,
                mutableVideoEditorSessionId.value, mutableVideoEditorOpening.value, uri.toString())) return true
        // A repeated edit request must not discard a draft whose grant has expired.
        val currentEditor = mutableVideoEditor.value
        if (currentEditor?.source?.libraryMedia == null && currentEditor?.source?.uri == uri &&
            mutableExternalMedia.value?.uri == uri) {
            revalidateExternalGrant()
            return true
        }
        val mime = runCatching { getApplication<Application>().contentResolver.libraryType(uri) }.getOrNull() ?: intent.type
        val kind = when {
            mime?.startsWith("image/") == true -> MediaKind.Image
            mime?.startsWith("video/") == true -> MediaKind.Video
            else -> return false
        }
        val available = canOpen(uri)
        closePhotoEditor()
        closeVideoEditor()
        val generation = ++externalOpenGeneration
        val request = ExternalMedia(
            uri = uri,
            mimeType = mime,
            kind = kind,
            editMode = action == Intent.ACTION_EDIT,
            available = available,
        )
        mutableExternalMedia.value = request
        if (available && kind == MediaKind.Image) loadExternalPhoto(uri)
        if (available) viewModelScope.launch(Dispatchers.IO) {
            val probed = probeExternalMedia(request)
            withContext(Dispatchers.Main) {
                if (externalOpenGeneration == generation && mutableExternalMedia.value?.uri == uri) {
                    mutableExternalMedia.value = probed
                    // Never let a stale successful metadata probe undo a foreground revocation.
                    revalidateExternalGrant()
                }
            }
        }
        return true
    }

    fun openExternalEditor() {
        if (externalVideoDraftIsRestoring(pendingRestoredExternalVideoEditor ?: externalVideoEditorSnapshot,
                mutableVideoEditorSessionId.value, mutableVideoEditorOpening.value)) return
        val external = mutableExternalMedia.value?.takeIf { it.available && it.metadataReady } ?: return
        val stableId = external.uri.toString()
        if (mutablePhotoEditor.value?.source?.uriString == stableId ||
            mutableVideoEditor.value?.source?.uriString == stableId
        ) return
        val source = EditorMediaSource(
            uriString = external.uri.toString(),
            kind = external.kind,
            mimeType = external.mimeType,
            displayName = external.displayName,
            width = external.width,
            height = external.height,
            durationMillis = external.durationMillis,
        )
        if (external.kind == MediaKind.Image) openPhotoEditor(source) else openVideoEditor(source)
    }

    fun clearExternal() {
        externalOpenGeneration++
        closePhotoEditor()
        closeVideoEditor()
        mutableExternalMedia.value = null
        mutableExternalPhotoState.value = null
    }

    fun saveExternalCopy() {
        val external = mutableExternalMedia.value?.takeIf { it.editMode && it.available } ?: return
        viewModelScope.launch {
            val concreteMime = external.mimeType?.takeUnless { '*' in it }
                ?: if (external.kind == MediaKind.Image) "image/jpeg" else "video/mp4"
            val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(concreteMime)
                ?: if (external.kind == MediaKind.Image) "jpg" else "mp4"
            val name = "Lightforge-copy-${System.currentTimeMillis()}.$extension"
            val copy = PendingMediaWriter(getApplication<Application>().contentResolver).copy(
                external.uri,
                MediaWriteSpec(
                    MediaStore.VOLUME_EXTERNAL_PRIMARY,
                    external.kind,
                    name,
                    concreteMime,
                    if (external.kind == MediaKind.Image) "Pictures/Lightforge" else "Movies/Lightforge",
                ),
            )
            mutableExternalSaved.emit(copy.uri)
        }
    }

    /** Pairs each request with the shuffle it shows; only a random order starts over when the shuffle changes. */
    private fun <T> Flow<T>.withShuffle(sort: (T) -> AlbumSort): Flow<Pair<T, Long>> =
        combine(this, AlbumShuffle.seed) { request, seed -> request to if (sort(request) == AlbumSort.Random) seed else 0L }
            .distinctUntilChanged()

    /** [reopen] when the person opens the album, so that it starts at its top with nothing from before. */
    fun selectAlbum(key: AlbumKey, filter: AlbumMediaFilter, sort: AlbumSort, reopen: Boolean = false) {
        albumListings.show(AlbumRequest(key, filter, sort), reopen)
    }

    /** The filter and sort remembered for [key], or the defaults when the user never changed them. */
    suspend fun albumView(key: AlbumKey): Pair<AlbumMediaFilter, AlbumSort> =
        AlbumViewPrefs.decode(gallerySettingsRepository.settings.first().operations.folderViewOptions[AlbumViewPrefs.keyOf(key)])
            ?: AlbumViewPrefs.Default

    /** Remembers the filter and sort of [key] for the next time it is opened. */
    fun saveAlbumView(key: AlbumKey, filter: AlbumMediaFilter, sort: AlbumSort) {
        viewModelScope.launch {
            gallerySettingsRepository.update { settings ->
                val map = settings.operations.folderViewOptions + (AlbumViewPrefs.keyOf(key) to AlbumViewPrefs.encode(filter, sort))
                settings.copy(operations = settings.operations.copy(folderViewOptions = map))
            }
        }
    }

    /** How the photos of [key] are divided by date; by days until the user says something else. */
    fun albumGrouping(key: AlbumKey): Flow<PhotosGrouping> =
        gallerySettingsRepository.settings
            .map { settings ->
                val kept = settings.operations.folderViewOptions[AlbumViewPrefs.groupingKeyOf(key)]
                PhotosGrouping.entries.firstOrNull { it.name == kept } ?: PhotosGrouping.Day
            }
            .distinctUntilChanged()

    fun saveAlbumGrouping(key: AlbumKey, grouping: PhotosGrouping) {
        viewModelScope.launch {
            gallerySettingsRepository.update { settings ->
                val map = settings.operations.folderViewOptions + (AlbumViewPrefs.groupingKeyOf(key) to grouping.name)
                settings.copy(operations = settings.operations.copy(folderViewOptions = map))
            }
        }
    }

    /** The albums and folders of the device, once the library is open. */
    internal val albumRepository: Flow<GalleryAlbumRepository> get() = runtime.filterNotNull().map { it.albums }

    fun selectAlbum(album: AlbumSummary, filter: AlbumMediaFilter, sort: AlbumSort, reopen: Boolean = false) {
        albumReturnsToCleanup = false
        // The listing first: nothing may draw the new title over the photos of the album before.
        selectAlbum(album.key, filter, sort, reopen)
        mutableSelectedAlbum.value = album.withLiveCount(openAlbumCount.value)
    }

    /** True while the open album was reached from Free up space, so Back goes there instead of Collections. */
    var albumReturnsToCleanup: Boolean
        get() = savedStateHandle[AlbumFromCleanupKey] ?: false
        set(value) { savedStateHandle[AlbumFromCleanupKey] = value }

    /** Closes the album shown in the Collections list-detail pane, which then shows its placeholder. */
    fun clearAlbum() {
        mutableSelectedAlbum.value = null
    }

    /** The media stored in one device folder (optionally with its subfolders), for the folder explorer's inline grid. */
    fun folderMedia(
        volumeName: String,
        relativePath: String,
        includeSubfolders: Boolean,
        filter: AlbumMediaFilter = AlbumMediaFilter.All,
        sort: AlbumSort = AlbumSort.NewestFirst,
    ): Flow<PagingData<TimelineMedia>> =
        runtime.filterNotNull().withShuffle { sort }
            .flatMapLatest { (active, seed) ->
                active.albums.mediaInFolder(volumeName, relativePath, includeSubfolders, filter, sort, seed, jumping = true)
            }
            .withoutPending(pendingLibraryRemovals) { it.key }

    /** Opens the viewer over a device folder, so swiping stays inside that folder (and its subfolders when asked) in the order the grid shows. */
    fun openFolderMedia(
        media: TimelineMedia,
        volumeName: String,
        relativePath: String,
        includeSubfolders: Boolean,
        filter: AlbumMediaFilter = AlbumMediaFilter.All,
        sort: AlbumSort = AlbumSort.NewestFirst,
    ) = openMedia(
        media,
        folderQuery(MediaQuery.Scope.Folder(volumeName, relativePath, includeSubfolders), filter, sort),
    )

    /** Relative path to bucket id of the indexed folders at or under [prefix]. */
    suspend fun folderBuckets(volumeName: String, prefix: String): Map<String, Long> = withContext(Dispatchers.IO) {
        val dao = runtime.value?.database?.libraryDao() ?: return@withContext emptyMap()
        val normalized = prefix.trim('/') + "/"
        dao.folderSummaries().first()
            .filter { it.volumeName == volumeName && it.bucketId != null && it.relativePath?.startsWith(normalized) == true }
            .associate { it.relativePath!! to it.bucketId!! }
    }

    /** Moves the folder rules of a renamed or moved folder to its new path and bucket. */
    suspend fun folderRelocated(
        oldVolume: String,
        oldPrefix: String,
        newVolume: String,
        newPrefix: String,
        previousBuckets: Map<String, Long>,
    ) {
        val after = folderBuckets(newVolume, newPrefix)
        val bucketMap = bucketRelocation(previousBuckets, oldPrefix, newPrefix, after)
        gallerySettingsRepository.update { settings ->
            val rules = relocateFolderRules(settings.library.folderRules, oldVolume, oldPrefix, newVolume, newPrefix, bucketMap)
            val operations = settings.operations
            val pinned = relocateFolderKeys(operations.pinnedFolders, oldVolume, oldPrefix, newVolume, newPrefix)
            val shown = relocateFolderKeys(operations.showEvenIfHidden, oldVolume, oldPrefix, newVolume, newPrefix)
            val covers = relocateFolderKeyedMap(operations.folderCovers, oldVolume, oldPrefix, newVolume, newPrefix)
            settings.copy(
                library = if (rules == settings.library.folderRules) settings.library else settings.library.copy(folderRules = rules),
                operations = operations.copy(pinnedFolders = pinned, showEvenIfHidden = shown, folderCovers = covers),
            )
        }
    }

    /** Re-reads one folder subtree from MediaStore (after a hide, unhide or rename), then refreshes the library. */
    suspend fun reconcileFolder(volumeName: String, relativePathPrefix: String) {
        val active = runtime.value ?: return
        active.synchronizer.reconcileFolder(volumeName, relativePathPrefix)
        refreshLibrary()
    }

    /** The folder explorer's Refresh: a full catch-up with MediaStore. */
    suspend fun refreshFolders() = refreshLibrary(reconcileUnobservedChanges = true)

    fun toggleSelection(media: TimelineMedia) {
        setMediaSelected(
            media = media,
            selected = !SelectionReducer.isSelected(mutableSelection.value, media.key),
        )
    }

    /** Idempotent selection mutation used by drag gestures and accessibility actions. */
    fun setMediaSelected(media: TimelineMedia, selected: Boolean) {
        // Audio among the photos has a list of its own to be selected in, without any action for photos.
        if (media.key.isAudio) return
        val stack = media.stack
        if (stack != null) setStackSelected(media, stack, selected) else setPhotoSelected(media, selected)
    }

    /** How many selected items are on the device and how many on a server. */
    internal val selectionPlaces: kotlinx.coroutines.flow.StateFlow<SelectionPlaces> =
        combine(mutableSelection, mutableSelectionCount, selectedOnServers) { selected, count, servers -> selected.places(count, servers) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, SelectionPlaces())

    private fun setPhotoSelected(media: TimelineMedia, selected: Boolean) {
        val before = mutableSelection.value
        // A list of the device alone was selected.
        if (!media.key.isOnDevice && before is SelectionSpec.QueryAll) return
        val wasSelected = SelectionReducer.isSelected(before, media.key)
        if (wasSelected == selected) return
        val updated = SelectionReducer.setSelected(before, media.key, selected)
        selectionRevision++
        mutableSelection.value = updated
        when (updated) {
            is SelectionSpec.Explicit -> {
                if (SelectionReducer.isSelected(updated, media.key) && media.key.isOnDevice) {
                    explicitTargets[media.key] = MediaActionTarget(media.key, media.kind)
                } else explicitTargets.remove(media.key)
                mutableSelectionCount.value = updated.keys.size.toLong()
            }
            is SelectionSpec.QueryAll -> {
                explicitTargets.clear()
                mutableSelectionCount.value = (
                    mutableSelectionCount.value + if (selected) 1 else -1
                ).coerceAtLeast(0)
            }
            is SelectionSpec.Everywhere -> {
                explicitTargets.clear()
                val change = if (selected) 1 else -1
                if (media.key.isServer) selectedOnServers.value = (selectedOnServers.value + change).coerceAtLeast(0)
                mutableSelectionCount.value = (mutableSelectionCount.value + change).coerceAtLeast(0)
            }
        }
        saveCreationState()
        if (updated !is SelectionSpec.Explicit) refreshSelectionCount()
    }

    /** The rest of a stack goes next to its [cover], not behind whatever was picked while it was being read. */
    private fun addStackPhotos(cover: TimelineMedia, members: List<TimelineMedia>) {
        val before = mutableSelection.value as? SelectionSpec.Explicit
            ?: return members.forEach { setPhotoSelected(it, true) }
        val updated = SelectionReducer.insertAfter(before, cover.key, members.map { it.key })
        val byKey = members.associateBy { it.key }
        val targets = updated.keys.mapNotNull { key ->
            explicitTargets[key] ?: byKey[key]?.let { MediaActionTarget(it.key, it.kind) }
        }
        selectionRevision++
        explicitTargets.clear()
        targets.forEach { explicitTargets[it.key] = it }
        mutableSelection.value = updated
        mutableSelectionCount.value = updated.keys.size.toLong()
        saveCreationState()
    }

    /** Which stack each photo is in, to number the tiles of Photos while selecting. */
    val stackOfPhotos: kotlinx.coroutines.flow.StateFlow<Map<MediaKey, String>> by lazy {
        photoStackRepository.filterNotNull().flatMapLatest { it.stackOfPhotos() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    }

    /** A late count cannot revive Clear or overwrite a new selection of the same query (ABA). */
    private fun refreshSelectionCount() {
        val selected = mutableSelection.value
        val device = when (selected) {
            is SelectionSpec.Explicit -> return
            is SelectionSpec.QueryAll -> selected
            is SelectionSpec.Everywhere -> selected.device
        }
        val revision = selectionRevision
        val active = runtime.value ?: return
        viewModelScope.launch {
            try {
                val count = active.selectionTargets.count(device.querySnapshot)
                val servers = if (selected is SelectionSpec.Everywhere) withContext(Dispatchers.IO) { active.serverItems.countOf(device.querySnapshot) } else 0
                if (selectionRevision == revision && mutableSelection.value == selected && runtime.value === active) {
                    val remaining = SelectionReducer.count(selected, count, servers)
                    // With everything deselected by hand the query must go too: left behind with a zero count
                    // it kept matching, so every new photo showed up already selected.
                    if (remaining <= 0) clearSelection() else {
                        selectedOnServers.value = remaining - SelectionReducer.count(device, count)
                        mutableSelectionCount.value = remaining
                        saveCreationState()
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) { /* Retain query; unavailable storage must not crash task restoration. */ }
        }
    }

    private val timelineStackJobs = HashMap<String, Job>()

    /** The photos behind each stack selected in Photos, so letting go of one takes them all at once. */
    private val selectedStackMembers = HashMap<String, List<TimelineMedia>>()

    private fun cancelStackSelection() {
        timelineStackJobs.values.forEach { it.cancel() }
        timelineStackJobs.clear()
        selectedStackMembers.clear()
    }

    /**
     * A stack stays one tile while selecting and stands for all its photos. The tile answers at once; the
     * other photos follow when they are read. Each stack has its own job, so dragging over several, or going
     * on to pick other photos, never drops one.
     */
    private fun setStackSelected(media: TimelineMedia, stack: com.librestatic.lightforge.core.model.TimelineStack, selected: Boolean) {
        if (SelectionReducer.isSelected(mutableSelection.value, media.key) == selected) return
        timelineStackJobs.remove(stack.id)?.cancel()
        setPhotoSelected(media, selected)
        val known = selectedStackMembers.remove(stack.id)
        if (!selected && known != null) {
            known.forEach { setPhotoSelected(it, false) }
            return
        }
        val active = runtime.value ?: return
        val library = gallerySettings.value.library
        timelineStackJobs[stack.id] = viewModelScope.launch {
            try {
                val members = active.timeline.selectStack(stack, library)
                if (selected) addStackPhotos(media, members) else members.forEach { setPhotoSelected(it, false) }
                if (selected) selectedStackMembers[stack.id] = members
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) {
                // Never act on part of a stack that looks selected as a whole.
                if (selected) setPhotoSelected(media, false)
                mutableShareError.emit(getApplication<Application>().getString(
                    com.librestatic.lightforge.feature.photos.R.string.timeline_stack_changed))
            }
        }
    }

    fun clearSelection() {
        // A denied confirmation's retry belongs to the selection that asked for it.
        dismissCancelledSystemAction()
        cancelStackSelection()
        selectionRevision++
        mutableSelection.value = SelectionReducer.clear()
        explicitTargets.clear()
        mutableSelectionCount.value = 0
        saveCreationState()
    }

    /** After something was done to the files of the device: what is on a server was not touched and stays selected. */
    private fun clearDeviceSelection() {
        val selected = mutableSelection.value
        if (selected !is SelectionSpec.Everywhere) return keepSelected(selected.onServersOnly())
        val revision = selectionRevision
        viewModelScope.launch {
            val shown = try {
                withContext(Dispatchers.IO) { runtime.value?.serverItems?.keysOf(selected.device.querySnapshot) }.orEmpty()
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) {
                Log.w(LibraryLogTag, "Could not read what is selected on servers", failure)
                emptyList()
            }
            if (selectionRevision == revision) keepSelected(selected.onServersOnly(shown))
        }
    }

    private fun keepSelected(left: SelectionSpec.Explicit) {
        clearSelection()
        if (left.keys.isEmpty()) return
        mutableSelection.value = left
        mutableSelectionCount.value = left.keys.size.toLong()
        saveCreationState()
    }

    fun selectAllAlbum(album: AlbumSummary, filter: AlbumMediaFilter, sort: AlbumSort) {
        cancelStackSelection()
        val query = albumQuery(album.key, filter, sort)
        val selected = SelectionSpec.queryAll(query)
        selectionRevision++
        mutableSelection.value = selected
        explicitTargets.clear()
        mutableSelectionCount.value = 0
        saveCreationState()
        refreshSelectionCount()
    }

    fun selectAllTimeline() = selectAll(currentLibraryQuery())

    /** Selects every result of the current search, reading the pages the grid has not reached yet. */
    fun selectAllSearchHits() {
        cancelStackSelection()
        val revision = ++selectionRevision
        val generation = searchGeneration
        viewModelScope.launch {
            repeat(MaxSearchPagesToSelect) {
                val state = mutableSearch.value
                if (state.terminal || state.error || searchCursor == null || generation != searchGeneration) return@repeat
                loadMoreSearch()
                searchJob?.join()
            }
            // Another selection, a Clear or another search made meanwhile wins.
            if (revision != selectionRevision || generation != searchGeneration) return@launch
            val targets = mutableSearch.value.hits.map { MediaActionTarget(it.key, it.kind) }
            if (targets.isEmpty()) return@launch
            selectionRevision++
            explicitTargets.clear()
            targets.onThisDevice().forEach { explicitTargets[it.key] = it }
            mutableSelection.value = SelectionSpec.explicit(targets.map { it.key })
            mutableSelectionCount.value = targets.size.toLong()
            saveCreationState()
        }
    }

    /** The timeline query narrowed to one local day, so it covers the whole day, not just loaded pages. */
    private fun dayQuery(epochDay: Long): MediaQuery {
        val (from, to) = localDayRangeMillis(epochDay)
        return currentLibraryQuery().copy(fromTimelineMillisInclusive = from, toTimelineMillisExclusive = to)
    }

    /** Selects the items the local day [epochDay] has now, under the current filters. Later arrivals stay out. */
    fun selectDay(epochDay: Long) {
        viewModelScope.launch { selectDayNow(epochDay) }
    }

    /** Selects the day and shares it, cleaning the location first when [sanitized]. */
    fun shareDay(epochDay: Long, sanitized: Boolean) {
        viewModelScope.launch {
            // Only what is here can be shared from here.
            if (!selectDayNow(epochDay, servers = false)) return@launch
            if (sanitized) sanitizedSelectionShare() else shareSelectionOriginals()
        }
    }

    /**
     * An explicit selection, not a query: a day query also marked the photos of every other day on screen
     * and any photo taken afterwards. Returns false when nothing was selected.
     */
    private suspend fun selectDayNow(epochDay: Long, servers: Boolean = true): Boolean {
        cancelStackSelection()
        val revision = ++selectionRevision
        val targets = dayTargets(epochDay)
        val onServers = if (servers) serverKeys(dayQuery(epochDay)) else emptyList()
        // A newer selection or a Clear made while the day was being read wins.
        if (targets.isEmpty() && onServers.isEmpty() || revision != selectionRevision) return false
        selectionRevision++
        explicitTargets.clear()
        targets.forEach { explicitTargets[it.key] = it }
        mutableSelection.value = SelectionSpec.explicit(targets.map { it.key } + onServers)
        mutableSelectionCount.value = targets.size.toLong() + onServers.size
        saveCreationState()
        return true
    }

    /** The photos of servers in a list that shows them; none when Photos shows no collection. */
    private suspend fun serverKeys(query: MediaQuery): List<MediaKey> = withContext(Dispatchers.IO) {
        val items = runtime.value?.serverItems ?: return@withContext emptyList()
        if (items.belongIn(query) && serversShown.first()) items.keysOf(query) else emptyList()
    }

    /** The photos of the day that a memory accepts: no videos, nothing hidden from memories, up to its limit. */
    suspend fun memoryPhotosForDay(epochDay: Long): List<MediaKey> = withContext(Dispatchers.IO) {
        val active = runtime.value ?: return@withContext emptyList()
        com.librestatic.lightforge.core.data.ManualMomentRepository(active.database)
            .eligible(dayTargets(epochDay).filter { it.kind == MediaKind.Image }.map { it.key })
    }

    /** Every item of the local day [epochDay], paged from the selection source. */
    private suspend fun dayTargets(epochDay: Long): List<MediaActionTarget> = withContext(Dispatchers.IO) {
        val active = runtime.value ?: return@withContext emptyList()
        val query = dayQuery(epochDay)
        val resolved = mutableListOf<MediaActionTarget>()
        var after: MediaKey? = null
        while (true) {
            val page = active.selectionTargets.page(query, after, 500)
            if (page.isEmpty()) break
            resolved += page
            after = page.last().key
            if (page.size < 500) break
        }
        resolved
    }

    fun selectAllTrash() = selectAll(
        MediaQuery(trashedOnly = true, archiveMode = MediaQuery.ArchiveMode.Include),
    )

    fun selectAllArchive() = selectAll(
        MediaQuery(archiveMode = MediaQuery.ArchiveMode.Only),
    )

    private fun selectAll(query: MediaQuery) {
        cancelStackSelection()
        val servers = serversShown.replayCache.lastOrNull() == true && runtime.value?.serverItems?.belongIn(query) == true
        val selected = SelectionReducer.selectAll(query, servers)
        selectedOnServers.value = 0
        selectionRevision++
        mutableSelection.value = selected
        explicitTargets.clear()
        mutableSelectionCount.value = 0
        saveCreationState()
        refreshSelectionCount()
    }

    fun beginSelectionSystemAction(action: MediaAction) {
        when (val selected = mutableSelection.value) {
            is SelectionSpec.Explicit -> {
                val targets = explicitTargets.requestFor(selected) ?: return
                beginTargetsAction(targets, action, canWaitForUndo = true)
            }
            is SelectionSpec.QueryAll -> beginQueryAction(selected, action)
            is SelectionSpec.Everywhere -> beginQueryAction(selected.device, action)
        }
    }

    /**
     * Selection bar favorite: a hand-picked selection that is already entirely favorite is
     * unfavorited (so the action can be undone); anything else is favorited. Select-all
     * selections span the whole query and always favorite.
     */
    fun toggleSelectionFavorite() {
        val selected = mutableSelection.value
        if (selected is SelectionSpec.Everywhere) {
            val onlyServers = selectionPlaces.value.onDevice == 0
            val revision = selectionRevision
            viewModelScope.launch {
                val keys = selected.onServersOnly(serverKeys(selected.device.querySnapshot)).keys
                withContext(Dispatchers.IO) { runtime.value?.marks?.setServerFavorite(keys, true) }
                if (selectionRevision != revision) return@launch
                if (onlyServers) clearSelection() else beginSelectionSystemAction(MediaAction.Favorite(true))
            }
            return
        }
        if (selected !is SelectionSpec.Explicit) {
            beginSelectionSystemAction(MediaAction.Favorite(true))
            return
        }
        val keys = selected.keys.toList()
        val revision = selectionRevision
        viewModelScope.launch {
            val active = runtime.value
            val dao = active?.database?.libraryDao()
            val (onServers, onDevice) = keys.partition { it.isServer }
            val allFavorite = dao != null && keys.isNotEmpty() && withContext(Dispatchers.IO) {
                onDevice.all { dao.media(it.volumeName, it.mediaStoreId)?.isFavorite == true } &&
                    onServers.all { active.serverItems.isFavorite(it.mediaStoreId).first() }
            }
            if (selectionRevision != revision) return@launch
            if (active != null && onServers.isNotEmpty()) {
                withContext(Dispatchers.IO) { active.marks.setServerFavorite(onServers, !allFavorite) }
                if (selectionRevision != revision) return@launch
                if (onDevice.isEmpty()) {
                    clearSelection()
                    return@launch
                }
            }
            beginSelectionSystemAction(MediaAction.Favorite(!allFavorite))
        }
    }

    fun emptyTrash() = beginQueryAction(
        SelectionSpec.queryAll(
            MediaQuery(trashedOnly = true, archiveMode = MediaQuery.ArchiveMode.Include),
        ),
        MediaAction.Delete,
    )

    fun restoreAllTrash() = beginQueryAction(
        SelectionSpec.queryAll(
            MediaQuery(trashedOnly = true, archiveMode = MediaQuery.ArchiveMode.Include),
        ),
        MediaAction.Trash(false),
    )

    fun setMemoryCardHidden(highlight: GalleryHighlight, hidden: Boolean) {
        viewModelScope.launch {
            gallerySettingsRepository.setMemoryCardHidden(highlight.hideKey(ZoneId.systemDefault()), hidden)
        }
    }

    val hiddenMemoryCards get() = gallerySettingsRepository.hiddenMemoryCards

    /** Returns what was hidden, for Undo. */
    suspend fun showHiddenMemoryCards(): Set<String> = gallerySettingsRepository.clearHiddenMemoryCards()

    fun hideMemoryCards(entries: Set<String>) {
        viewModelScope.launch { gallerySettingsRepository.hideMemoryCards(entries) }
    }

    fun setShowMemories(shown: Boolean) =
        updateGallerySettings { it.copy(thumbnails = it.thumbnails.copy(showMemories = shown)) }

    /** For the shortcut and the widget, which open a memory also while the cards are off. */
    internal suspend fun onThisDayMemory(): GalleryHighlight? =
        runtime.filterNotNull().first().highlights.highlights(ZoneId.systemDefault()).first()
            .firstOrNull { it.kind == com.librestatic.lightforge.core.data.GalleryHighlightKind.YearsAgo }

    fun openHighlight(highlight: GalleryHighlight) {
        mutableSelectedHighlight.value = highlight
    }

    fun openHighlightMedia(media: TimelineMedia) {
        val query = mutableSelectedHighlight.value?.query ?: return
        openMedia(media, query)
    }

    fun openArchiveMedia(media: TimelineMedia) = openMedia(
        media,
        MediaQuery(archiveMode = MediaQuery.ArchiveMode.Only, grouping = MediaQuery.Grouping.None),
        servers = true,
    )

    fun openTrashMedia(media: TimelineMedia) = openMedia(
        media,
        MediaQuery(
            trashedOnly = true,
            archiveMode = MediaQuery.ArchiveMode.Include,
            grouping = MediaQuery.Grouping.None,
        ),
    )

    fun setSelectionArchived(archived: Boolean) {
        val selected = mutableSelection.value
        val count = mutableSelectionCount.value
        val revision = selectionRevision
        viewModelScope.launch {
            val active = runtime.value ?: return@launch
            withContext(Dispatchers.IO) {
                suspend fun archiveAll(all: SelectionSpec.QueryAll) {
                    var after: MediaKey? = null
                    while (true) {
                        val page = active.selectionTargets.page(all.querySnapshot, after, 500)
                        if (page.isEmpty()) break
                        // Select-all records deselected items only as exclusions.
                        val keys = page.map { it.key }.filterNot { it in all.exclusions }
                        if (keys.isNotEmpty()) active.archive.setArchived(keys, archived)
                        after = page.last().key
                        if (page.size < 500) break
                    }
                }
                when (selected) {
                    is SelectionSpec.Explicit -> active.marks.setArchived(selected.keys, archived)
                    is SelectionSpec.QueryAll -> archiveAll(selected)
                    is SelectionSpec.Everywhere -> {
                        active.marks.setArchived(selected.onServersOnly(serverKeys(selected.device.querySnapshot)).keys, archived)
                        archiveAll(selected.device)
                    }
                }
                active.activity.record(
                    if (archived) GalleryActivityType.Archived else GalleryActivityType.Unarchived,
                    count,
                )
            }
            // Selection state is main-thread only; keep a selection started while archiving ran.
            if (selectionRevision == revision) clearSelection()
            if (archived) refreshWidget()
        }
    }

    fun setMediaArchived(media: TimelineMedia, archived: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            runtime.value?.let { active ->
                active.marks.setArchived(listOf(media.key), archived)
                active.activity.record(
                    if (archived) GalleryActivityType.Archived else GalleryActivityType.Unarchived,
                    1,
                )
            }
            if (archived) withContext(Dispatchers.Main) { refreshWidget() }
        }
    }

    fun isArchived(media: TimelineMedia): Flow<Boolean> = runtime.filterNotNull()
        .flatMapLatest { it.marks.isArchived(media.key) }

    /** Android does not know the photos of servers: being a favourite is kept in the app, and the server is not told. */
    fun setServerMediaFavorite(media: TimelineMedia, favorite: Boolean) {
        if (!media.key.isServer) return
        viewModelScope.launch(Dispatchers.IO) {
            runtime.value?.marks?.setServerFavorite(listOf(media.key), favorite)
        }
    }

    /**
     * Live favorite flag of [media]. The viewer's [TimelineMedia] is a snapshot taken when it opened,
     * so after a favorite toggle only the database row reflects the new state.
     */
    fun isFavorite(media: TimelineMedia): Flow<Boolean> = runtime.filterNotNull()
        .flatMapLatest {
            if (media.key.isServer) it.serverItems.isFavorite(media.key.mediaStoreId)
            else it.database.libraryDao().observeIsFavorite(media.key.volumeName, media.key.mediaStoreId)
        }
        .map { it ?: media.isFavorite }

    private val mutableAlbumRename = MutableStateFlow<AlbumRenameState?>(null)
    val albumRename = mutableAlbumRename.asStateFlow()

    fun beginAlbumRename(album: AlbumSummary) {
        val key = album.key as? AlbumKey.Virtual ?: return
        if (mutableAlbumRename.value?.working == true) return
        mutableAlbumRename.value = AlbumRenameState(key.albumId, album.name.orEmpty())
    }

    fun updateAlbumRename(name: String) {
        val state = mutableAlbumRename.value?.takeUnless { it.working } ?: return
        mutableAlbumRename.value = state.copy(name = name, saveFailed = false)
    }

    fun dismissAlbumRename() {
        if (mutableAlbumRename.value?.working != true) mutableAlbumRename.value = null
    }

    fun confirmAlbumRename(name: String) {
        val state = mutableAlbumRename.value?.takeUnless { it.working } ?: return
        val normalized = name.trim().replace(Regex("\\s+"), " ")
        if (normalized.isEmpty() || normalized.length > com.librestatic.lightforge.core.data.GalleryAlbumRepository.MaxAlbumNameLength) return
        mutableAlbumRename.value = state.copy(name = name, working = true, saveFailed = false)
        viewModelScope.launch {
            try {
                val active = runtime.value
                val renamed = active != null && active.albums.renameVirtualAlbum(state.albumId, normalized)
                if (renamed) {
                    // Keep the route, paging request and selection intact; update only this title.
                    val selected = mutableSelectedAlbum.value
                    if (selected?.key == AlbumKey.Virtual(state.albumId)) {
                        mutableSelectedAlbum.value = selected.copy(name = normalized)
                    }
                    mutableAlbumRename.value = null
                } else {
                    mutableAlbumRename.value = state.copy(name = name, saveFailed = true)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableAlbumRename.value = state.copy(name = name, saveFailed = true)
            }
        }
    }

    private val mutableAlbumCoverWorking = MutableStateFlow(false)
    val albumCoverWorking = mutableAlbumCoverWorking.asStateFlow()
    private val mutableAlbumCoverFailed = MutableStateFlow(false)
    val albumCoverFailed = mutableAlbumCoverFailed.asStateFlow()
    private val mutableAlbumCoverRevision = MutableStateFlow(0)
    val albumCoverRevision = mutableAlbumCoverRevision.asStateFlow()

    fun setAlbumCover(album: AlbumSummary, media: TimelineMedia?) {
        val key = album.key as? AlbumKey.Virtual ?: return
        if (mutableAlbumCoverWorking.value) return
        mutableAlbumCoverWorking.value = true
        mutableAlbumCoverFailed.value = false
        viewModelScope.launch {
            try {
                val saved = runtime.value?.albums?.setVirtualAlbumCover(key.albumId, media?.key) == true
                mutableAlbumCoverFailed.value = !saved
                if (saved) mutableAlbumCoverRevision.value += 1
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableAlbumCoverFailed.value = true
            } finally {
                mutableAlbumCoverWorking.value = false
            }
        }
    }

    /** Reports whether the album was created; a duplicate or invalid name fails instead of crashing. */
    /** Creates an empty album and hands it back ready to open, or null when it could not be created. */
    fun createVirtualAlbum(name: String, onResult: (AlbumSummary?) -> Unit) {
        viewModelScope.launch {
            val created = try {
                runtime.value?.albums?.createVirtualAlbum(name)?.let { id ->
                    AlbumSummary(
                        key = AlbumKey.Virtual(id),
                        name = name.trim().replace(Regex("\\s+"), " "),
                        itemCount = 0,
                        latestSortMillis = null,
                        cover = null,
                        availability = com.librestatic.lightforge.core.model.AlbumAvailability.Available,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            onResult(created)
        }
    }

    private val mutableAlbumDelete = MutableStateFlow<AlbumDeleteState?>(null)
    val albumDelete = mutableAlbumDelete.asStateFlow()

    fun beginAlbumDelete(album: AlbumSummary) {
        val albumId = deletableVirtualAlbumId(album.key) ?: return
        if (mutableAlbumDelete.value?.working == true) return
        mutableAlbumDelete.value = AlbumDeleteState(albumId, album.name.orEmpty())
    }

    fun dismissAlbumDelete() {
        if (mutableAlbumDelete.value?.working != true) mutableAlbumDelete.value = null
    }

    fun confirmAlbumDelete() {
        val state = mutableAlbumDelete.value?.takeUnless { it.working } ?: return
        mutableAlbumDelete.value = state.copy(working = true, deleteFailed = false)
        viewModelScope.launch {
            try {
                val active = runtime.value
                val deleted = active != null && active.albums.deleteVirtualAlbum(state.albumId)
                if (deleted) {
                    mutableAlbumDelete.value = null
                    // Drop the surface the album owned; availableSurfaceRoute() returns to Collections.
                    if (mutableSelectedAlbum.value?.key == AlbumKey.Virtual(state.albumId)) {
                        mutableSelectedAlbum.value = null
                    }
                } else {
                    mutableAlbumDelete.value = state.copy(deleteFailed = true)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableAlbumDelete.value = state.copy(deleteFailed = true)
            }
        }
    }

    private val mutablePendingAlbumFolders = MutableStateFlow<List<FolderLocation>>(emptyList())

    /** Folders waiting for an album to be chosen; their items are added together with the selected files. */
    val pendingAlbumFolders = mutablePendingAlbumFolders.asStateFlow()

    fun beginAddFoldersToAlbum(folders: List<FolderLocation>) {
        mutablePendingAlbumFolders.value = folders
    }

    fun cancelAddFoldersToAlbum() {
        mutablePendingAlbumFolders.value = emptyList()
    }

    fun addSelectionToVirtualAlbum(albumId: Long) {
        require(albumId > 0)
        val selected = mutableSelection.value
        val folders = mutablePendingAlbumFolders.value
        mutablePendingAlbumFolders.value = emptyList()
        viewModelScope.launch(Dispatchers.IO) {
            val active = runtime.value ?: return@launch
            // Everything in a ticked folder and below it, archived items included: the folder was picked as a whole.
            for (folder in folders) {
                val volume = folder.volumeName ?: continue
                val path = folder.relativePath?.takeIf { it.isNotBlank() } ?: continue
                val query = MediaQuery(
                    scope = MediaQuery.Scope.Folder(volume, path, includeSubfolders = true),
                    archiveMode = MediaQuery.ArchiveMode.Include,
                )
                var after: MediaKey? = null
                while (true) {
                    val page = active.selectionTargets.page(query, after, 500)
                    if (page.isEmpty()) break
                    after = page.last().key
                    active.albums.addToVirtualAlbum(albumId, page.map(MediaActionTarget::key))
                    if (page.size < 500) break
                }
            }
            when (selected) {
                is SelectionSpec.Explicit -> selected.keys.keysOnThisDevice().chunked(500).forEach { chunk ->
                    active.albums.addToVirtualAlbum(albumId, chunk)
                }
                is SelectionSpec.QueryAll, is SelectionSpec.Everywhere ->
                    selectedKeys(selected).chunked(500).forEach { active.albums.addToVirtualAlbum(albumId, it) }
            }
            withContext(Dispatchers.Main) { clearDeviceSelection() }
        }
    }

    fun selectedPdfSources(): List<Uri> {
        val selected = mutableSelection.value as? SelectionSpec.Explicit ?: return emptyList()
        val targets = selected.keys.mapNotNull(explicitTargets::get)
        if (targets.size != selected.keys.size || targets.size !in 1..100 || targets.any { it.kind != MediaKind.Image }) return emptyList()
        return targets.map { it.uri() }
    }

    /** Shares the originals; the chooser opens through [sanitizedShare], like the location-free path. */
    fun shareSelectionOriginals() {
        viewModelScope.launch {
            val targets = selectionShareTargets() ?: return@launch
            shareOriginals(targets.map { ShareCandidate(it, mediaMime(it.kind)) })
        }
    }

    /** Shares the original of one viewer item, warning first when it is a RAW with a virtual crop. */
    fun shareOriginal(media: TimelineMedia) {
        viewModelScope.launch {
            shareOriginals(listOf(ShareCandidate(MediaActionTarget(media.key, media.kind), mediaMime(media.kind))))
        }
    }

    private val mutableVirtualCropPrompt = MutableStateFlow<VirtualCropSharePrompt?>(null)
    internal val virtualCropPrompt = mutableVirtualCropPrompt.asStateFlow()
    private var virtualCropJob: Job? = null

    private suspend fun shareOriginals(requested: List<ShareCandidate>) {
        val candidates = requested.filter { it.target.key.isOnDevice }
        if (candidates.isEmpty()) return
        val crops = virtualCropsToWarnAbout(candidates)
        if (crops.isEmpty()) emitOriginalShare(candidates)
        else mutableVirtualCropPrompt.value = VirtualCropSharePrompt(candidates, crops)
    }

    private suspend fun emitOriginalShare(candidates: List<ShareCandidate>) {
        mutableSanitizedShare.emit(
            ShareCoordinator(getApplication<Application>().contentResolver).original(candidates).intent,
        )
    }

    /** Empty when the warning is dismissed, or when no RAW among [candidates] has a meaningful virtual crop. */
    private suspend fun virtualCropsToWarnAbout(candidates: List<ShareCandidate>): List<VirtualCropShareItem> {
        if (DismissibleWarning.VirtualCropShare in gallerySettings.value.operations.dismissedWarnings) return emptyList()
        val database = runtime.value?.database ?: return emptyList()
        val resolver = getApplication<Application>().contentResolver
        return withContext(Dispatchers.IO) {
            val probes = candidates.filter { it.target.kind == MediaKind.Image }.mapNotNull { candidate ->
                val key = candidate.target.key
                database.libraryDao().media(key.volumeName, key.mediaStoreId)
                    ?.let { RawShareProbe(candidate.target, it.displayName, it.mimeType) }
            }
            virtualCropsAmong(probes) { DngCameraFramingReader.read(resolver, it.uri()) }
        }
    }

    /**
     * The answer to the virtual crop dialog. [cropped] shares a developed JPEG in place of each
     * affected RAW; otherwise the originals go out as before. Cancelling is [cancelVirtualCropShare].
     */
    internal fun confirmVirtualCropShare(cropped: Boolean, dontShowAgain: Boolean) {
        val prompt = mutableVirtualCropPrompt.value ?: return
        if (prompt.working) return
        if (dontShowAgain) dismissWarning(DismissibleWarning.VirtualCropShare)
        if (!cropped) {
            mutableVirtualCropPrompt.value = null
            viewModelScope.launch { emitOriginalShare(prompt.candidates) }
            return
        }
        mutableVirtualCropPrompt.value = prompt.copy(working = true)
        virtualCropJob = viewModelScope.launch {
            try {
                val exporter = CroppedRawJpegExporter(getApplication<Application>())
                val developed = HashMap<MediaKey, PreparedShareAsset>()
                for (crop in prompt.crops) developed[crop.target.key] = exporter.develop(crop.target.uri())
                val assets = assembleCroppedShare(prompt.candidates, developed) {
                    PreparedShareAsset(it.target.uri(), it.mimeType ?: mediaMime(it.target.kind))
                }
                mutableSanitizedShare.emit(
                    ShareCoordinator(getApplication<Application>().contentResolver)
                        .sanitized(assets, excludedPrivateCount = 0).intent,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                mutableShareError.emit(getApplication<Application>().croppedShareFailureMessage(failure))
            } finally {
                mutableVirtualCropPrompt.value = null
            }
        }
    }

    /** Stops showing [warning] until the user turns it back on in Settings. */
    fun dismissWarning(warning: DismissibleWarning) {
        updateGallerySettings {
            it.copy(operations = it.operations.copy(dismissedWarnings = it.operations.dismissedWarnings + warning))
        }
    }

    internal fun cancelVirtualCropShare() {
        virtualCropJob?.cancel()
        virtualCropJob = null
        mutableVirtualCropPrompt.value = null
    }

    /** Says what a drag out of the app left out, through the same Toast as a failed share. */
    internal fun reportDragOutNotice(message: String) {
        mutableShareError.tryEmit(message)
    }

    /**
     * What a drag out of the tile of [key] carries: the whole selection when the tile is selected (bounded like
     * a share), otherwise just that item. Null when the selection is over the share limit.
     */
    internal suspend fun dragOutTargets(key: MediaKey, kind: MediaKind, selected: Boolean): List<MediaActionTarget>? {
        val own = MediaActionTarget(key, kind).takeIf { key.isOnDevice } ?: return null
        if (!selected) return listOf(own)
        val targets = selectionShareTargets() ?: return null
        return if (targets.any { it.key == key }) targets else listOf(own)
    }

    /** Explicit keys, or a select-all query resolved page by page; null when empty or over the share limit. */
    private suspend fun selectionShareTargets(selected: SelectionSpec = mutableSelection.value): List<MediaActionTarget>? {
        val targets = when (selected) {
            is SelectionSpec.Everywhere -> return selectionShareTargets(selected.device)
            is SelectionSpec.Explicit -> selected.keys.mapNotNull(explicitTargets::get)
            is SelectionSpec.QueryAll -> withContext(Dispatchers.IO) {
                val active = runtime.value ?: return@withContext emptyList()
                val resolved = mutableListOf<MediaActionTarget>()
                var after: MediaKey? = null
                while (resolved.size <= SelectionShareLimit) {
                    val page = active.selectionTargets.page(selected.querySnapshot, after, 500)
                    if (page.isEmpty()) break
                    resolved += page.filterNot { it.key in selected.exclusions }
                    after = page.last().key
                    if (page.size < 500) break
                }
                resolved
            }
        }
        if (targets.size > SelectionShareLimit) {
            mutableShareError.emit(getApplication<Application>().getString(R.string.selection_share_limit))
            return null
        }
        return targets.ifEmpty { null }
    }

    fun canCreateCollage(template: CollageTemplate): Boolean {
        val selected = mutableSelection.value as? SelectionSpec.Explicit ?: return false
        val targets = selected.keys.mapNotNull(explicitTargets::get)
        return targets.size == template.slotCount && targets.all { it.kind == MediaKind.Image }
    }

    suspend fun createCollage(template: CollageTemplate): Uri = withContext(Dispatchers.IO) {
        val selected = mutableSelection.value as? SelectionSpec.Explicit
            ?: error("Collages require an explicit selection")
        val targets = selected.keys.mapNotNull(explicitTargets::get)
        require(targets.size == template.slotCount && targets.all { it.kind == MediaKind.Image }) {
            "Select exactly ${template.slotCount} photos"
        }
        val resolver = getApplication<Application>().contentResolver
        val decoder = NativeImageDecoder(resolver)
        val sources = mutableListOf<Bitmap>()
        val output = try {
            targets.forEach { target ->
                sources += decoder.screenPreview(target.uri(), targetWidth = 1_600, targetHeight = 1_600)
            }
            CollageTemplates.render(
                sources,
                CollageConfig(template, outputWidth = 2_048, outputHeight = 2_048, spacing = 12f),
            )
        } finally {
            sources.forEach(Bitmap::recycle)
        }
        val temp = java.io.File(getApplication<Application>().cacheDir, "collage-${System.nanoTime()}.jpg")
        try {
            temp.outputStream().buffered().use { stream ->
                check(output.compress(Bitmap.CompressFormat.JPEG, 94, stream)) { "Collage encoding failed" }
            }
            PendingMediaWriter(resolver).publishFile(
                temp,
                MediaWriteSpec(
                    MediaStore.VOLUME_EXTERNAL_PRIMARY,
                    MediaKind.Image,
                    "Lightforge-collage-${System.currentTimeMillis()}.jpg",
                    "image/jpeg",
                    "Pictures/Lightforge",
                ),
            ).uri
        } finally {
            output.recycle()
            temp.delete()
        }.also {
            withContext(Dispatchers.Main) { clearSelection() }
            refreshLibrary()
        }
    }

    fun motionKeyFrame(media: TimelineMedia) = runtime.filterNotNull().flatMapLatest {
        it.motionKeyFrames.observe(media.key)
    }.map { it?.takeIf { row -> row.generationModified == media.generationModified } }

    suspend fun setMotionKeyFrame(media: TimelineMedia, timeUs: Long, file: java.io.File, revision: String?): Boolean {
        val active = runtime.value ?: return false
        active.motionKeyFrames.set(media.key, media.generationModified, timeUs, file, revision)
        return true
    }

    suspend fun resetMotionKeyFrame(media: TimelineMedia, revision: String): Boolean =
        runtime.value?.motionKeyFrames?.reset(media.key, revision) ?: false

    private fun motionDisplayUri(active: GalleryRuntime, media: TimelineMedia): Uri =
        runCatching { active.motionKeyFrames.displayUri(media.key, media.generationModified) }.getOrNull() ?: media.uri()

    /** Closing the viewer invalidates pending reads; a late callback cannot resurrect its route. */
    fun clearViewerRecovery() {
        viewerRestoreEpoch.cancel()
        viewerSnapshotJob?.cancel()
        pendingRestoredViewer = null
        mutableViewerRestoreSnapshot.value = null
        mutableViewerSourceChecking.value = false
        mutableViewerRecovered.value = false
        saveCreationState()
    }

    private fun captureViewerRecovery(media: TimelineMedia) {
        val epoch = viewerRestoreEpoch.begin()
        viewerSnapshotJob?.cancel()
        pendingRestoredViewer = null
        mutableViewerRestoreSnapshot.value = null
        mutableViewerRecovered.value = false
        mutableViewerSourceChecking.value = true
        saveCreationState()
        val active = runtime.value
        val permission = access.value
        val query = viewerQuery
        if (active == null) { mutableViewerSourceChecking.value = false; return }
        viewerSnapshotJob = viewModelScope.launch {
            try {
                val snapshot = withContext(Dispatchers.IO) {
                    if (media.key.isServer) {
                        return@withContext active.serverItems.shown(media.key)?.toTimelineMedia()?.restoreSnapshot(query)
                    }
                    val row = active.database.libraryDao().media(media.key.volumeName, media.key.mediaStoreId)
                        ?: return@withContext null
                    val actual = com.librestatic.lightforge.core.mediastore.MediaStoreReader(getApplication<Application>().contentResolver)
                        .readOne(media.key) ?: return@withContext null
                    if (!row.isAccessible || row.generationModified != media.generationModified ||
                        row.generationModified != actual.generationModified || row.generationAdded != actual.generationAdded ||
                        actual.key != media.key || actual.kind != media.kind || row.mediaType != (if (media.kind == MediaKind.Image) 1 else 3) ||
                        row.isTrashed != media.isTrashed || actual.isTrashed != media.isTrashed) return@withContext null
                    ViewerRestoreSnapshot(media.key, media.kind, actual.generationModified, actual.generationAdded, actual.isTrashed, query)
                }
                if (!viewerRestoreEpoch.isCurrent(epoch) || runtime.value !== active || permission != access.value ||
                    mutableCurrentMedia.value?.let { it.key == media.key && it.generationModified == media.generationModified } != true) return@launch
                mutableViewerRestoreSnapshot.value = snapshot
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) {
                // Viewing can report its ordinary source error; never persist an unvalidated identity.
            } finally {
                if (viewerRestoreEpoch.isCurrent(epoch)) {
                    mutableViewerSourceChecking.value = false
                    saveCreationState()
                }
            }
        }
    }

    private suspend fun restorePendingViewer(active: GalleryRuntime) {
        val snapshot = pendingRestoredViewer ?: return
        val permission = access.value
        try {
            val media = withContext(Dispatchers.IO) {
                if (snapshot.key.isServer) {
                    return@withContext active.serverItems.shown(snapshot.key)?.toTimelineMedia()
                        ?.takeIf { it.restoreSnapshot(snapshot.query) == snapshot }
                }
                val row = active.database.libraryDao().media(snapshot.key.volumeName, snapshot.key.mediaStoreId)
                    ?: return@withContext null
                val actual = com.librestatic.lightforge.core.mediastore.MediaStoreReader(getApplication<Application>().contentResolver)
                    .readOne(snapshot.key) ?: return@withContext null
                if (!row.isAccessible || row.mediaType != (if (snapshot.kind == MediaKind.Image) 1 else 3) ||
                    row.generationModified != actual.generationModified || row.generationAdded != actual.generationAdded ||
                    row.isTrashed != actual.isTrashed ||
                    !snapshot.matchesSource(actual.key, actual.kind, actual.generationModified, actual.generationAdded, actual.isTrashed))
                    return@withContext null
                TimelineMedia(snapshot.key, snapshot.kind, actual.generationModified, row.timelineSortMillis,
                    row.width, row.height, row.durationMillis, row.dateExpiresSeconds?.times(1_000), row.isFavorite,
                    row.isTrashed, row.displayName, row.sizeBytes)
            }
            if (pendingRestoredViewer !== snapshot || runtime.value !== active || permission != access.value) return
            if (media != null) {
                viewerQuery = snapshot.query
                viewerHasServers = snapshot.key.isServer || snapshot.query == currentLibraryQuery() || snapshot.query.archiveMode == MediaQuery.ArchiveMode.Only
                mutableCurrentMedia.value = media
                mutableViewerRestoreSnapshot.value = snapshot
                mutableViewerRecovered.value = true
                renderViewerMedia(media, forceWindowReload = true)
            }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: Exception) {
            // Keep the source-bound unavailable route with Back, never substitute another item.
        } finally {
            if (pendingRestoredViewer === snapshot) {
                pendingRestoredViewer = null
                mutableViewerSourceChecking.value = false
                saveCreationState()
            }
        }
    }

    /** Whether the photos of servers are among the ones that the viewer goes through. */
    private var viewerHasServers = false

    /** With [servers] the list it was opened from has them too, when Photos shows any. */
    fun openMedia(media: TimelineMedia, sourceQuery: MediaQuery = MediaQuery(), servers: Boolean = false) {
        viewerQuery = sourceQuery
        viewerHasServers = servers
        selectViewerMedia(media, forceWindowReload = true)
    }

    fun openTimelineMedia(media: TimelineMedia) = openMedia(media, currentLibraryQuery(), servers = true)

    fun openAlbumMedia(
        media: TimelineMedia,
        album: AlbumSummary,
        filter: AlbumMediaFilter,
        sort: AlbumSort,
    ) = openMedia(media, albumQuery(album.key, filter, sort))

    /** Removes items that were trashed or deleted from the current search results. */
    private fun dropFromSearchHits(keys: Set<MediaKey>) {
        if (keys.isEmpty()) return
        val state = mutableSearch.value
        if (state.hits.none { it.key in keys }) return
        val left = state.hits.filterNot { it.key in keys }
        searchHitsBeforeTrash = left to state.hits
        mutableSearch.value = state.copy(hits = left)
    }

    /** Keys trashed from the viewer, hidden from its window until the library sync drops them. */
    private val viewerTrashedKeys = mutableSetOf<MediaKey>()

    /** Advances past [trashed] after a viewer trash, so neither the pager nor the filmstrip keeps it. */
    fun selectViewerMediaAfterTrash(neighbour: TimelineMedia, trashed: MediaKey) {
        viewerTrashedKeys += trashed
        dropFromSearchHits(setOf(trashed))
        mutableViewerState.value = mutableViewerState.value.let { viewer ->
            val items = viewer.items.filterNot { it.key == trashed }
            viewer.copy(
                items = items,
                currentIndex = viewer.currentIndex.coerceAtMost((items.size - 1).coerceAtLeast(0)),
                stacks = viewer.stacks.mapNotNull { it.without(setOf(trashed)) },
            )
        }
        selectViewerMedia(neighbour, forceWindowReload = true)
    }

    fun selectViewerMedia(media: TimelineMedia, forceWindowReload: Boolean = false) {
        mutableCurrentMedia.value = media
        captureViewerRecovery(media)
        renderViewerMedia(media, forceWindowReload)
    }

    /** Rendering a new cover does not open a closed viewer or replace process recovery ownership. */
    private fun renderViewerMedia(media: TimelineMedia, forceWindowReload: Boolean = false) {
        if (runtime.value == null) viewModelScope.launch {
            // Opened from the saved view before the library: it renders as soon as the library is there.
            runtime.filterNotNull().first()
            if (mutableCurrentMedia.value?.key == media.key) renderViewerMedia(media, forceWindowReload)
        }
        val previousViewer = mutableViewerState.value
        val existingIndex = previousViewer.items.indexOfFirst { it.key == media.key }
        val nearPreviousEdge = existingIndex in 0 until ViewerWindowRefreshThreshold && previousViewer.hasPrevious
        val nearNextEdge = existingIndex >= previousViewer.items.size - ViewerWindowRefreshThreshold && previousViewer.hasNext
        val reloadWindow = forceWindowReload || existingIndex < 0 || nearPreviousEdge || nearNextEdge
        mutableViewerState.value = if (existingIndex >= 0) {
            previousViewer.copy(currentIndex = existingIndex, isLoading = reloadWindow)
        } else {
            ViewerUiState(listOf(media), 0, isLoading = true)
        }
        mutableSelectedMomentId.value = null
        savedStateHandle[SelectedMomentStateKey] = null
        mutableCheapDetails.value = null
        mutableExifDetails.value = null
        mutableTechnicalDetails.value = null
        mutableDetectedText.value = null
        val adjacentPreview = mutableAdjacentPhotoStates.value[media.key]
        mutablePhotoState.value = adjacentPreview
        photoJob?.cancel()
        // The viewer brings the ones of servers by itself, by the rules of each network.
        if (media.kind == MediaKind.Image && !media.key.isServer) {
            val active = runtime.value ?: run {
                launchView.pictures.get(media.key)?.let { mutablePhotoState.value = PhotoLoadState.Thumbnail(it) }
                return
            }
            val cachedThumbnail = (adjacentPreview?.drawable as? BitmapDrawable)?.bitmap
                ?: active.thumbnails.bestCached(media.key, media.generationModified)
            // Shown from the first frame; waiting for the pipeline opened every photo on a black screen.
            if (adjacentPreview == null && cachedThumbnail != null) {
                mutablePhotoState.value = PhotoLoadState.Thumbnail(cachedThumbnail)
            }
            photoJob = viewModelScope.launch {
                PhotoViewerPipeline(active.decoder).load(
                    withContext(Dispatchers.IO) { motionDisplayUri(active, media) },
                    1_440,
                    3_120,
                    cachedThumbnail = cachedThumbnail,
                )
                    .collect { state ->
                        if (state !is PhotoLoadState.Thumbnail || adjacentPreview == null) {
                            mutablePhotoState.value = state
                        }
                    }
            }
        }
        preloadViewerNeighbors()
        if (reloadWindow) reloadViewerWindow(media)
    }

    /** Re-reads the items around [media] without touching the photo on screen. */
    private fun reloadViewerWindow(media: TimelineMedia) {
        viewerWindowJob?.cancel()
        viewerWindowJob = viewModelScope.launch {
            val active = runtime.value ?: return@launch
            val items: List<TimelineMedia>
            val hasPrevious: Boolean
            val hasNext: Boolean
            var stacks = emptyList<ViewerStack>()
            if (viewerQuery.scope is MediaQuery.Scope.Search) {
                var hits = mutableSearch.value.hits
                var anchorIndex = hits.indexOfFirst { it.key == media.key }
                if (anchorIndex >= hits.size - ViewerWindowRefreshThreshold && !mutableSearch.value.terminal) {
                    val cursor = searchCursor
                    if (cursor != null) runCatching { cursor.nextPage() }.onSuccess { page ->
                        // Another search started, or the grid added its own page, while this one was read.
                        if (searchCursor !== cursor) return@onSuccess
                        hits = (mutableSearch.value.hits + page.hits).distinctBy { "${it.key.volumeName}:${it.key.mediaStoreId}" }
                        mutableSearch.value = mutableSearch.value.copy(
                            hits = hits,
                            terminal = page.isTerminal,
                            loading = false,
                        )
                        anchorIndex = hits.indexOfFirst { it.key == media.key }
                    }
                }
                val from = (anchorIndex - ViewerWindowRadius).coerceAtLeast(0)
                val to = (anchorIndex + ViewerWindowRadius + 1).coerceAtMost(hits.size)
                items = if (anchorIndex < 0) listOf(media) else hits.subList(from, to).mapNotNull { hit ->
                    if (hit.key.isServer) active.serverItems.shown(hit.key.mediaStoreId)?.toTimelineMedia()
                    else active.database.libraryDao().media(hit.key.volumeName, hit.key.mediaStoreId)?.toTimelineMedia()
                }
                hasPrevious = anchorIndex > ViewerWindowRadius
                hasNext = anchorIndex >= 0 && (to < hits.size || !mutableSearch.value.terminal)
            } else {
                val servers = viewerHasServers && serversShown.first()
                val window = if (viewerQuery.foldsStacks) active.viewerMedia.stackedWindow(viewerQuery, media, ViewerWindowRadius, servers = servers)
                    else active.viewerMedia.window(viewerQuery, media, ViewerWindowRadius, servers = servers)
                items = window.items
                stacks = window.stacks
                hasPrevious = window.hasPrevious
                hasNext = window.hasNext
            }
            viewerTrashedKeys.retainAll { trashed -> items.any { it.key == trashed } }
            val hidden = pendingLibraryRemovals.value - media.key
            val visibleItems = items.filterNot { it.key in viewerTrashedKeys || it.key in hidden }.distinctBy { it.key }
            val currentIndex = visibleItems.indexOfFirst { it.key == media.key }.let { if (it < 0) 0 else it }
            mutableViewerState.value = ViewerUiState(
                items = visibleItems.ifEmpty { listOf(media) },
                currentIndex = currentIndex,
                hasPrevious = hasPrevious,
                hasNext = hasNext,
                isLoading = false,
                stacks = stacks.mapNotNull { it.without(viewerTrashedKeys + hidden) },
            )
            preloadViewerNeighbors()
        }
    }

    private fun preloadViewerNeighbors() {
        adjacentPhotoJob?.cancel()
        val active = runtime.value ?: run {
            mutableAdjacentPhotoStates.value = emptyMap()
            return
        }
        val viewer = mutableViewerState.value
        val policy = active.thumbnails.prefetchPolicy ?: run {
            mutableAdjacentPhotoStates.value = emptyMap()
            return
        }
        val planned = ViewerAdjacentPreloadPlanner.plan(
            items = viewer.items,
            currentIndex = viewer.currentIndex,
            maxSourcePixels = policy.maxSourcePixels,
            safeBudgetBytes = policy.safeBudgetBytes(),
            backgroundPreloadEnabled = policy.extraRows > 0,
        ).filterNot { it.key.isServer }
        val plannedKeys = planned.mapTo(mutableSetOf()) { it.key }
        mutableAdjacentPhotoStates.value = mutableAdjacentPhotoStates.value.filterKeys(plannedKeys::contains)
        if (planned.isEmpty()) return

        adjacentPhotoJob = viewModelScope.launch {
            val previews = coroutineScope {
                planned.map { neighbor ->
                    async(Dispatchers.IO) {
                        try {
                            val drawable = active.decoder.screenDrawable(
                                motionDisplayUri(active, neighbor),
                                ViewerAdjacentPreloadPlanner.PreviewWidthPx,
                                ViewerAdjacentPreloadPlanner.PreviewHeightPx,
                            )
                            neighbor.key to PhotoLoadState.Ready(
                                drawable = drawable,
                                isAnimated = drawable.isViewerAnimated(),
                                supportsDeepZoom = false,
                                deepZoomUnavailableReason = null,
                                thumbnailTransition = PhotoPreviewTransition.Immediate,
                            )
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Throwable) {
                            null
                        }
                    }
                }.awaitAll().filterNotNull()
            }.toMap()
            mutableAdjacentPhotoStates.value = previews
        }
    }

    fun openPhotoEditor(media: TimelineMedia) {
        if (media.kind != MediaKind.Image) return
        mutableCurrentMedia.value = media
        captureViewerRecovery(media)
        openPhotoEditor(EditorMediaSource(
            uriString = mediaUri(media).toString(), kind = media.kind, libraryMedia = media,
            displayName = media.displayName, width = media.width, height = media.height,
        ))
    }

    private fun openPhotoEditor(source: EditorMediaSource) {
        if (!photoCanBeEdited(source.displayName, source.mimeType, null)) return
        photoEditorJob?.cancel()
        photoAutoEnhancementJob?.cancel()
        photoAutoEnhancementGeneration++
        closeRawPreviewSession()
        stopPhotoGradeWork()
        val generation = ++photoEditorOpenGeneration
        mutablePhotoEditorOpening.value = true
        photoEditorJob = viewModelScope.launch {
            try {
            val active = runtime.value ?: run {
                refusePhotoEditor(generation, source.libraryMedia, IllegalStateException("the library is not open"))
                return@launch
            }
            source.libraryMedia?.let { photoRecipeDiscardJobs[it.key]?.join() }
            if (generation != photoEditorOpenGeneration) return@launch
            val libraryMedia = source.libraryMedia
            val entry = if (libraryMedia != null) withContext(Dispatchers.IO) {
                // One query, so no write transaction: opening never waits for whoever is writing the library.
                active.database.editRecipeDao()
                    .stored(EditRecipe.forSource(libraryMedia.key, libraryMedia.generationModified).recipeId)
            } else null
            val initial = entry?.recipe ?: if (libraryMedia != null)
                EditRecipe.forSource(libraryMedia.key, libraryMedia.generationModified)
            else EditRecipe.ephemeral(source.stableId.hashCode().toUInt().toString(16))
            val storedMedia = libraryMedia?.let { media -> withContext(Dispatchers.IO) {
                active.database.libraryDao().media(media.key.volumeName, media.key.mediaStoreId)
            } }
            val isRaw = isRawMimeOrName(storedMedia?.mimeType ?: source.mimeType, storedMedia?.displayName ?: source.displayName)
            val rawSettings = initial.operations.filterIsInstance<EditOperation.RawDevelop>()
                .lastOrNull()?.settings ?: RawDevelopmentSettings()
            val stagedRaw = if (isRaw) runCatching {
                RawDeveloper(
                    getApplication<Application>().contentResolver,
                    java.io.File(getApplication<Application>().cacheDir, "raw-scratch"),
                ).openPreviewSession(source.uri)
            }.getOrNull() else null
            rawPreviewSession = stagedRaw
            val customLooks = withContext(Dispatchers.IO) { loadCustomLooks() }
            val rawMetadata = stagedRaw?.let { runCatching { it.inspect() }.getOrNull() }
            mutablePhotoEditor.value = PhotoEditorSession(
                source = source,
                history = EditHistory.initial(initial),
                entryRecipe = entry?.recipe,
                entryRecipeUpdatedAtMillis = entry?.updatedAtMillis ?: 0,
                content = PhotoEditorContentState(
                    isRendering = true,
                    isAutoEnhancementAnalyzing = !isRaw,
                    isDirty = initial.operations.isNotEmpty(),
                    crop = selectedCrop(initial),
                    straightenDegrees = selectedStraighten(initial),
                    geometry = photoGeometryOperations(initial.operations),
                    isRaw = isRaw,
                    rawMetadata = rawMetadata,
                    rawSettings = rawSettings,
                    customLooks = customLooks,
                ).withColorGrade(initial),
            )
            startPhotoGradeWorker()
            renderPhotoEditorPreview(active, source, initial)
            // The photo could not be read and the editor was left.
            if (generation != photoEditorOpenGeneration) return@launch
            if (isRaw && stagedRaw != null) {
                startRawPreviewWorker(source, stagedRaw)
                mutablePhotoEditor.value?.content?.rawSettings?.takeIf { it != rawSettings }?.let {
                    enqueueRawPreview(it, initial, final = true)
                }
            }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) {
                refusePhotoEditor(generation, source.libraryMedia, failure)
            } finally {
                if (generation == photoEditorOpenGeneration) mutablePhotoEditorOpening.value = false
            }
        }
    }

    private fun photoPreviewFailed(session: PhotoEditorSession, failure: Throwable) {
        Log.w(EditorOpeningTag, "Photo could not be read", failure)
        val outcome = unreadablePhoto(
            hasPreview = session.content.preview != null,
            hasEdits = session.history.present.operations.isNotEmpty(),
        )
        if (outcome == UnreadablePhoto.Leave) {
            closePhotoEditor()
            editorRefusalChannel.trySend(
                EditorRefused(video = false, retry = session.source.libraryMedia?.takeIf { photoRetryCanHelp(failure) }),
            )
        } else {
            mutablePhotoEditor.value = session.copy(
                content = session.content.copy(
                    isRendering = false,
                    isAutoEnhancementAnalyzing = false,
                    statusMessage = if (outcome == UnreadablePhoto.KeepEdits) {
                        getApplication<Application>().getString(R.string.editor_photo_unreadable_kept)
                    } else {
                        photoEditorString(com.librestatic.lightforge.feature.photoeditor.R.string.photo_editor_preview_unavailable)
                    },
                ),
            )
        }
    }

    private fun refusePhotoEditor(generation: Long, listed: TimelineMedia?, failure: Exception) {
        Log.w(EditorOpeningTag, "Photo editor did not open", failure)
        // With the editor already on screen there is nothing to leave.
        if (generation != photoEditorOpenGeneration || mutablePhotoEditor.value != null) return
        mutablePhotoEditorOpening.value = false
        editorRefusalChannel.trySend(EditorRefused(video = false, retry = listed))
    }

    fun previewPhotoTone(tone: EditOperation.Tone) {
        val session = mutablePhotoEditor.value ?: return
        if (tone == session.content.tone) return
        mutablePhotoEditor.value = session.copy(
            content = session.content.copy(
                tone = tone,
                colorOperations = replacePhotoColorOperation(session.history.present.operations, tone),
                isDirty = true,
                statusMessage = null,
            ),
        )
    }

    fun commitPhotoTone() {
        val session = mutablePhotoEditor.value ?: return
        commitPhotoEdit(session.content.tone, renderRequired = false)
    }

    // ---- ADR-045 colour grade: live preview, looks, My filters, auto straighten, open with ----

    private fun resolvePhotoLook(id: String): PhotoLut? =
        if (id.startsWith("custom:")) photoCustomLookStore.lut(id) else PhotoLutBaker.bake(id)

    private fun loadCustomLooks(): List<PhotoCustomLook> =
        photoCustomLookStore.list().map { PhotoCustomLook(it.id, it.name) }

    private fun photoEditorString(id: Int, vararg args: Any): String =
        getApplication<Application>().getString(id, *args)

    private fun startPhotoGradeWorker() {
        photoGradeController?.close()
        photoGradeController = PhotoEditorGradeController(viewModelScope, photoRenderer, ::publishPhotoGrade)
            .also { it.start() }
    }

    private fun stopPhotoGradeWork() {
        photoGradeController?.close()
        photoGradeController = null
        photoLookThumbnailJob?.cancel()
        photoCustomLookJob?.cancel()
        photoAutoStraightenJob?.cancel()
    }

    /** Queues a grade of the displayed frame with the live adjust, colour mix and look. */
    private fun requestPhotoGrade(final: Boolean) {
        val session = mutablePhotoEditor.value ?: return
        val frame = photoGradeFrame(session.content) ?: return
        photoGradeController?.request(frame, liveOperationsOf(session), final)
    }

    private fun liveOperationsOf(session: PhotoEditorSession): List<EditOperation> =
        liveGradeOperations(
            session.history.present, session.content.adjust, session.content.colorMix, session.content.look,
        )

    /** The frame `gradedPreview` derives from: the erased preview while there is one. */
    private fun photoGradeFrame(content: PhotoEditorContentState): Bitmap? = content.erasePreview ?: content.preview

    /** Called on the main thread by the grade worker. */
    private fun publishPhotoGrade(publication: PhotoGradePublication) {
        val current = mutablePhotoEditor.value
        if (current == null || photoGradeFrame(current.content) !== publication.frame) {
            // The frame was replaced while grading; nothing displays this result.
            publication.graded?.recycle()
            return
        }
        val old = current.content.gradedPreview
        mutablePhotoEditor.value = current.copy(
            content = current.content.copy(
                gradedPreview = publication.graded,
                statusMessage = if (publication.missingLookId != null && current.content.statusMessage == null) {
                    photoEditorString(com.librestatic.lightforge.feature.photoeditor.R.string.photo_editor_look_missing)
                } else current.content.statusMessage,
            ),
        )
        if (old !== publication.graded) retirePhotoBitmap(old)
    }

    /**
     * Recycles [bitmap] after a delay and only when no session state still shows it: the stage may
     * draw a replaced bitmap for a frame or two before it recomposes.
     */
    private fun retirePhotoBitmap(bitmap: Bitmap?) {
        if (bitmap == null) return
        viewModelScope.launch {
            delay(1_000)
            if (!isPhotoBitmapDisplayed(bitmap) && !bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun isPhotoBitmapDisplayed(bitmap: Bitmap): Boolean {
        val content = mutablePhotoEditor.value?.content ?: return false
        return bitmap === content.preview || bitmap === content.originalPreview ||
            bitmap === content.cropSourcePreview || bitmap === content.gradedPreview ||
            bitmap === content.erasePreview || bitmap === content.subjectClipPreview ||
            content.lookThumbnails.values.any { it === bitmap }
    }

    private class InlineGrade(val graded: Bitmap?, val operations: List<EditOperation>, val missingLookId: String?)

    /**
     * Grades a freshly rendered [frame] with the live colour operations so the frame and its graded
     * copy are published together, without a flash of the ungraded photo.
     */
    private suspend fun gradeNewPhotoFrame(frame: Bitmap, recipe: EditRecipe): InlineGrade {
        val session = mutablePhotoEditor.value
        val operations = if (session != null) liveOperationsOf(session) else photoColorOperations(recipe)
        return try {
            val params = withContext(Dispatchers.Default) { photoRenderer.gradeParams(operations) }
            val graded = if (params.isIdentity) null else photoRenderer.grade(frame, params).takeUnless { it === frame }
            InlineGrade(graded, operations, params.missingLookId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            InlineGrade(null, operations, null)
        }
    }

    /** After publishing a graded frame: catch up when the sliders moved while it rendered. */
    private fun afterPhotoFramePublished(grade: InlineGrade, final: Boolean) {
        val session = mutablePhotoEditor.value ?: return
        if (grade.missingLookId != null && session.content.statusMessage == null) {
            mutablePhotoEditor.value = session.copy(content = session.content.copy(
                statusMessage = photoEditorString(com.librestatic.lightforge.feature.photoeditor.R.string.photo_editor_look_missing),
            ))
        }
        if (liveOperationsOf(session) != grade.operations) requestPhotoGrade(final = true)
        if (final) scheduleLookThumbnails()
    }

    fun previewPhotoAdjust(adjust: EditOperation.Adjust) {
        if (adjust == mutablePhotoEditor.value?.content?.adjust) return
        updateLiveGrade { it.copy(adjust = adjust) }
    }

    fun commitPhotoAdjust() {
        val session = mutablePhotoEditor.value ?: return
        val recipe = session.history.present
        val tone = recipe.operations.filterIsInstance<EditOperation.Tone>().lastOrNull()
        val untouchedLegacy = tone != null && recipe.operations.none { it is EditOperation.Adjust } &&
            session.content.adjust == legacyToneToAdjust(tone)
        commitPhotoGrade(session.content.adjust.takeUnless { untouchedLegacy })
        scheduleLookThumbnails()
    }

    fun previewPhotoColorMix(colorMix: EditOperation.ColorMix) {
        if (colorMix == mutablePhotoEditor.value?.content?.colorMix) return
        updateLiveGrade { it.copy(colorMix = colorMix) }
    }

    fun commitPhotoColorMix() {
        val session = mutablePhotoEditor.value ?: return
        commitPhotoGrade(session.content.colorMix)
        scheduleLookThumbnails()
    }

    /** A null [look] is "None"; the commit clears the Look or legacy Filter slot. */
    fun previewPhotoLook(look: EditOperation.Look?) {
        if (look == mutablePhotoEditor.value?.content?.look) return
        updateLiveGrade { it.copy(look = look) }
    }

    fun commitPhotoLook() {
        val session = mutablePhotoEditor.value ?: return
        val recipe = session.history.present
        val look = session.content.look
        val filter = recipe.operations.filterIsInstance<EditOperation.Filter>().lastOrNull()
        val untouchedLegacy = look != null && filter != null && recipe.operations.none { it is EditOperation.Look } &&
            look == legacyFilterToLook(filter)
        // Intensity 0 removes the look slot, which is how "None" is committed.
        commitPhotoGrade(if (untouchedLegacy) null else look ?: EditOperation.Look("builtin:natural", 0f))
    }

    private fun updateLiveGrade(transform: (PhotoEditorContentState) -> PhotoEditorContentState) {
        val session = mutablePhotoEditor.value ?: return
        mutablePhotoEditor.value = session.copy(
            content = transform(session.content).copy(isDirty = true, statusMessage = null),
        )
        requestPhotoGrade(final = false)
    }

    /** Commits a colour operation without a geometry render; a no-op commit still re-grades at full size. */
    private fun commitPhotoGrade(operation: EditOperation?) {
        val before = mutablePhotoEditor.value?.history
        if (operation != null) commitPhotoEdit(operation, renderRequired = false)
        if (mutablePhotoEditor.value?.history == before) requestPhotoGrade(final = true)
    }

    private fun scheduleLookThumbnails() {
        photoLookThumbnailJob?.cancel()
        photoLookThumbnailJob = viewModelScope.launch {
            delay(300)
            val session = mutablePhotoEditor.value ?: return@launch
            val frame = session.content.preview ?: return@launch
            val base = liveGradeOperations(
                session.history.present, session.content.adjust, session.content.colorMix, null,
            )
            val ids = PhotoLutBaker.ids + session.content.customLooks.map { it.id }
            val thumbnails = withContext(Dispatchers.Default) {
                val small = runCatching {
                    val scale = LOOK_THUMBNAIL_PX.toFloat() / maxOf(frame.width, frame.height)
                    if (scale >= 1f) frame.copy(Bitmap.Config.ARGB_8888, false)
                    else Bitmap.createScaledBitmap(
                        frame, (frame.width * scale).toInt().coerceAtLeast(1),
                        (frame.height * scale).toInt().coerceAtLeast(1), true,
                    )
                }.getOrNull() ?: return@withContext null
                try {
                    ids.mapNotNull { id ->
                        ensureActive()
                        val params = photoRenderer.gradeParams(base + EditOperation.Look(id, 1f))
                        val graded = try {
                            photoRenderer.grade(small, params)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Throwable) {
                            null
                        } ?: return@mapNotNull null
                        id to if (graded === small) small.copy(Bitmap.Config.ARGB_8888, false) else graded
                    }.toMap()
                } finally {
                    small.recycle()
                }
            } ?: return@launch
            val current = mutablePhotoEditor.value
            if (current == null || current.content.preview !== frame) {
                thumbnails.values.forEach { it.recycle() }
                return@launch
            }
            val old = current.content.lookThumbnails
            mutablePhotoEditor.value = current.copy(content = current.content.copy(lookThumbnails = thumbnails))
            old.values.forEach(::retirePhotoBitmap)
        }
    }

    /** "My filters": builds a look from the colour statistics of the photo at [reference] and applies it. */
    fun createCustomLook(reference: Uri) {
        if (mutablePhotoEditor.value == null) return
        photoCustomLookJob?.cancel()
        photoCustomLookJob = viewModelScope.launch {
            val created = try {
                withContext(Dispatchers.IO) {
                    val bitmap = decodePhotoReference(reference) ?: error("Reference photo cannot be decoded")
                    try {
                        val result = ColorTransferLutBuilder.build(bitmap)
                        photoCustomLookStore.create(
                            result.lut, result.stats,
                            photoCustomLookStore.nextDefaultName { photoEditorString(com.librestatic.lightforge.feature.photoeditor.R.string.photo_editor_look_default_name, it) },
                        )
                    } finally {
                        bitmap.recycle()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                mutablePhotoEditor.value = mutablePhotoEditor.value?.let {
                    it.copy(content = it.content.copy(statusMessage = photoEditorString(com.librestatic.lightforge.feature.photoeditor.R.string.photo_editor_look_create_failed)))
                }
                return@launch
            }
            val customLooks = withContext(Dispatchers.IO) { loadCustomLooks() }
            if (mutablePhotoEditor.value == null) return@launch
            updateLiveGrade { it.copy(customLooks = customLooks, look = EditOperation.Look(created.id, 1f)) }
            commitPhotoLook()
            scheduleLookThumbnails()
        }
    }

    fun renameCustomLook(id: String, name: String) {
        viewModelScope.launch {
            val customLooks = withContext(Dispatchers.IO) {
                photoCustomLookStore.rename(id, name)
                loadCustomLooks()
            }
            mutablePhotoEditor.value = mutablePhotoEditor.value?.let { it.copy(content = it.content.copy(customLooks = customLooks)) }
        }
    }

    fun deleteCustomLook(id: String) {
        viewModelScope.launch {
            val customLooks = withContext(Dispatchers.IO) {
                photoCustomLookStore.delete(id)
                loadCustomLooks()
            }
            val session = mutablePhotoEditor.value ?: return@launch
            mutablePhotoEditor.value = session.copy(content = session.content.copy(customLooks = customLooks))
            // A deleted filter that is still applied is removed from the recipe as one undoable edit.
            if (session.content.look?.id == id) {
                updateLiveGrade { it.copy(look = null) }
                commitPhotoLook()
            }
            scheduleLookThumbnails()
        }
    }

    /** Decodes [uri] to at most [REFERENCE_PHOTO_MAX_PX] on the long side. */
    private fun decodePhotoReference(uri: Uri): Bitmap? {
        val resolver = getApplication<Application>().contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= REFERENCE_PHOTO_MAX_PX) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    /** Detects a straighten angle on the rotated/flipped frame; the answer lands in `autoStraightenDegrees`. */
    fun requestAutoStraighten() {
        val session = mutablePhotoEditor.value ?: return
        val source = session.content.cropSourcePreview ?: session.content.originalPreview ?: session.content.preview ?: return
        mutablePhotoEditor.value = session.copy(content = session.content.copy(autoStraightenDegrees = null, statusMessage = null))
        photoAutoStraightenJob?.cancel()
        photoAutoStraightenJob = viewModelScope.launch {
            val angle = withContext(Dispatchers.Default) { runCatching { AutoStraighten.detect(source) }.getOrNull() }
            val current = mutablePhotoEditor.value ?: return@launch
            mutablePhotoEditor.value = current.copy(
                content = if (angle != null) current.content.copy(autoStraightenDegrees = angle)
                else current.content.copy(
                    statusMessage = photoEditorString(com.librestatic.lightforge.feature.photoeditor.R.string.photo_editor_straighten_none),
                ),
            )
        }
    }

    /** A chooser that hands the source photo to another editor app, or null for a non-content source. */
    fun photoOpenWithIntent(): Intent? {
        val session = mutablePhotoEditor.value ?: return null
        val uri = session.source.uri
        if (uri.scheme != "content") return null
        val edit = Intent(Intent.ACTION_EDIT)
            .setDataAndType(uri, session.source.mimeType ?: "image/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        edit.clipData = ClipData.newRawUri("", uri)
        return Intent.createChooser(edit, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun previewRawDevelopment(settings: RawDevelopmentSettings) {
        val session = mutablePhotoEditor.value ?: return
        if (!session.content.isRaw) return
        if (settings == session.content.rawSettings) return
        mutablePhotoEditor.value = session.copy(
            content = session.content.copy(
                rawSettings = settings,
                isRendering = true,
                isDirty = true,
                statusMessage = null,
            ),
        )
        enqueueRawPreview(settings, session.history.present, final = false)
    }

    fun commitRawDevelopment() {
        val session = mutablePhotoEditor.value ?: return
        if (!session.content.isRaw) return
        if (selectedRawSettings(session.history.present) == session.content.rawSettings) {
            enqueueRawPreview(session.content.rawSettings, session.history.present, final = true)
            return
        }
        val updated = session.history.applyRawDevelopment(session.content.rawSettings, session.content.rawMetadata)
        if (updated == session.history) return
        mutablePhotoEditor.value = session.copy(
            history = updated,
            content = session.content.copy(
                isRendering = true,
                isDirty = true,
                canUndo = updated.past.isNotEmpty(),
                canRedo = false,
                // The framing switch can remap the crop to keep the same content selected.
                crop = selectedCrop(updated.present),
                straightenDegrees = selectedStraighten(updated.present),
                geometry = photoGeometryOperations(updated.present.operations),
            ),
        )
        persistPhotoRecipe(updated.present)
        enqueueRawPreview(session.content.rawSettings, updated.present, final = true)
    }

    /** The crop tool shows the full sensor area (not the camera framing) while it is open on a RAW. */
    fun setPhotoCropToolActive(active: Boolean) {
        if (rawCropToolActive == active) return
        rawCropToolActive = active
        val session = mutablePhotoEditor.value ?: return
        if (!active || !session.content.isRaw || !session.content.rawSettings.cameraFraming) return
        if (session.content.rawMetadata?.hasMeaningfulCameraCrop != true) return
        enqueueRawPreview(session.content.rawSettings, session.history.present, final = true)
    }

    /**
     * Applies a crop drawn on the full sensor area that leaves the camera frame: develops the full
     * area and sets the crop and straighten angle as one undo step.
     */
    fun applyPhotoFullSensorCrop(
        crop: EditOperation.Crop?,
        straightenDegrees: Float,
        perspective: EditOperation.Perspective? = null,
    ) {
        val session = mutablePhotoEditor.value ?: return
        if (!session.content.isRaw) return
        val settings = session.content.rawSettings.copy(cameraFraming = false)
        val updated = session.history.applyFullSensorCrop(
            session.content.rawSettings, crop, EditOperation.Straighten(straightenDegrees), perspective,
        )
        if (updated == session.history) return
        mutablePhotoEditor.value = session.copy(
            history = updated,
            content = session.content.copy(
                rawSettings = settings,
                isRendering = true,
                isDirty = true,
                canUndo = updated.past.isNotEmpty(),
                canRedo = false,
                crop = selectedCrop(updated.present),
                straightenDegrees = selectedStraighten(updated.present),
                geometry = photoGeometryOperations(updated.present.operations),
                statusMessage = null,
            ),
        )
        persistPhotoRecipe(updated.present)
        enqueueRawPreview(settings, updated.present, final = true)
    }

    fun setRawOutputFormat(format: RawOutputFormat) {
        val session = mutablePhotoEditor.value ?: return
        mutablePhotoEditor.value = session.copy(content = session.content.copy(rawOutputFormat = format))
    }

    fun applyPhotoEdit(operation: EditOperation) {
        commitPhotoEdit(
            operation,
            renderRequired = operation !is EditOperation.Tone && operation !is EditOperation.Filter &&
                operation !is EditOperation.Adjust && operation !is EditOperation.ColorMix &&
                operation !is EditOperation.Look && operation !is EditOperation.Draw,
        )
    }

    /**
     * Applies an Automatic card. The card's legacy [tone] picks the matching ADR-045 suggestion; null
     * is "Original" and resets the adjustments. The look and colour mix stay, and the swap is one undo.
     */
    fun applyPhotoAutoSuggestion(tone: EditOperation.Tone?) {
        val session = mutablePhotoEditor.value ?: return
        if (session.content.isRaw) return
        val suggestions = session.content.autoEnhancementSuggestions
        val adjust = when {
            tone == null -> EditOperation.Adjust(emptyMap())
            suggestions == null -> return
            tone == suggestions.enhance -> suggestions.enhanceAdjust
            tone == suggestions.dynamic -> suggestions.dynamicAdjust
            else -> return
        }
        val present = session.history.present
        val updated = session.history.replaceColorGrade(
            adjust,
            present.operations.filterIsInstance<EditOperation.ColorMix>().lastOrNull(),
            present.operations.filterIsInstance<EditOperation.Look>().lastOrNull()
                ?: present.operations.filterIsInstance<EditOperation.Filter>().lastOrNull()
                    ?.let(::legacyFilterToLook),
        )
        if (updated == session.history) return
        mutablePhotoEditor.value = session.copy(
            history = updated,
            content = session.content.copy(
                isRendering = false,
                isDirty = updated.present.operations.isNotEmpty(),
                canUndo = updated.past.isNotEmpty(),
                canRedo = false,
                statusMessage = null,
            ).withColorGrade(updated.present),
        )
        persistPhotoRecipe(updated.present)
        requestPhotoGrade(final = true)
        scheduleLookThumbnails()
    }

    private fun commitPhotoEdit(operation: EditOperation, renderRequired: Boolean) {
        val session = mutablePhotoEditor.value ?: return
        val updated = session.history.apply(operation)
        if (updated == session.history) return
        if (renderRequired) retargetExperimentalPhotoEdits(updated.present)
        mutablePhotoEditor.value = (mutablePhotoEditor.value ?: session).copy(
            history = updated,
            content = (mutablePhotoEditor.value ?: session).content.copy(
                isRendering = renderRequired,
                isDirty = updated.present.operations.isNotEmpty() ||
                    mutablePhotoEditor.value?.eraseMarks?.isNotEmpty() == true,
                canUndo = updated.past.isNotEmpty(),
                canRedo = false,
                crop = selectedCrop(updated.present),
                straightenDegrees = selectedStraighten(updated.present),
                geometry = photoGeometryOperations(updated.present.operations),
                statusMessage = null,
            ).withColorGrade(updated.present),
        )
        persistPhotoRecipe(updated.present)
        if (!renderRequired && operation !is EditOperation.Draw) requestPhotoGrade(final = true)
        if (renderRequired && session.content.isRaw) {
            enqueueRawPreview(session.content.rawSettings, updated.present, final = true)
        } else if (renderRequired) {
            photoEditorJob?.cancel()
            photoEditorJob = viewModelScope.launch {
                val active = runtime.value ?: return@launch
                renderPhotoEditorPreview(active, session.source, updated.present)
            }
        }
    }

    private fun persistPhotoRecipe(recipe: EditRecipe) {
        if (recipe.source == null) return
        photoRecipeJob?.cancel()
        photoRecipeJob = viewModelScope.launch(Dispatchers.IO) {
            delay(80)
            runtime.value?.database?.editRecipeDao()?.replace(recipe, System.currentTimeMillis())
        }
    }

    fun undoPhotoEdit() = movePhotoHistory { it.undo() }
    fun redoPhotoEdit() = movePhotoHistory { it.redo() }

    private fun movePhotoHistory(transform: (EditHistory) -> EditHistory) {
        val session = mutablePhotoEditor.value ?: return
        val updated = transform(session.history)
        if (updated == session.history) return
        val renderRequired = photoBaseOperations(session.history.present) != photoBaseOperations(updated.present)
        val erase = session.eraseStepFor(updated)
        val eraseChanged = erase.marks != session.eraseMarks || erase.geometry != session.eraseGeometry
        if (eraseChanged) {
            // Undo or redo crossed an eraser step: the erased frame is redone from the clean preview below.
            photoExperimentalJob?.cancel()
            session.content.erasePreview?.recycle()
            retirePhotoBitmap(session.content.gradedPreview)
            mutablePhotoEditor.value = session.copy(
                eraseMarks = erase.marks,
                eraseGeometry = erase.geometry,
                content = session.content.copy(
                    erasePreview = null,
                    gradedPreview = null,
                    eraseMethod = null,
                    isExperimentalProcessing = false,
                ),
            )
        }
        if (renderRequired) retargetExperimentalPhotoEdits(updated.present)
        mutablePhotoEditor.value = (mutablePhotoEditor.value ?: session).copy(
            history = updated,
            content = (mutablePhotoEditor.value ?: session).content.copy(
                isRendering = renderRequired,
                isDirty = updated.present.operations.isNotEmpty() ||
                    mutablePhotoEditor.value?.eraseMarks?.isNotEmpty() == true,
                canUndo = updated.past.isNotEmpty(),
                canRedo = updated.future.isNotEmpty(),
                crop = selectedCrop(updated.present),
                straightenDegrees = selectedStraighten(updated.present),
                geometry = photoGeometryOperations(updated.present.operations),
                rawSettings = selectedRawSettings(updated.present),
                statusMessage = null,
            ).withColorGrade(updated.present),
        )
        persistPhotoRecipe(updated.present)
        if (!renderRequired) {
            requestPhotoGrade(final = true)
            scheduleLookThumbnails()
            // A render re-erases on its own once the preview is back; without one, erase now.
            if (eraseChanged) mutablePhotoEditor.value?.takeIf { it.eraseMarks.isNotEmpty() }?.let(::runObjectErase)
        }
        if (session.content.isRaw && renderRequired) {
            enqueueRawPreview(selectedRawSettings(updated.present), updated.present, final = true)
        } else if (renderRequired) {
            photoEditorJob?.cancel()
            photoEditorJob = viewModelScope.launch {
                val active = runtime.value ?: return@launch
                renderPhotoEditorPreview(active, session.source, updated.present)
            }
        }
    }

    fun savePhotoEditorCopy() {
        val session = mutablePhotoEditor.value ?: return
        if (session.content.isExporting || session.content.preview == null) return
        // Without access to photo locations the system hands over the photo with its location removed, and the copy
        // would lose it without a word.
        if (session.source.libraryMedia != null) locationAccessGate.run(::startPhotoEditorSave) else startPhotoEditorSave()
    }

    private val editedCopyPlacement by lazy {
        EditedCopyPlacement(getApplication<Application>().contentResolver, { runtime.value?.database }) { key ->
            runtime.value?.synchronizer?.applyRowHint(key)
        }
    }

    /** The one notice that a copy of [session] was saved without its location, or null when there is nothing to tell. */
    private suspend fun savedWithoutLocationNotice(session: PhotoEditorSession): String? {
        if (session.source.libraryMedia == null) return null
        val withheld = withContext(Dispatchers.IO) {
            com.librestatic.lightforge.core.mediastore.EditedCopyFacts
                .isLocationWithheld(getApplication<Application>().contentResolver, session.source.uri)
        }
        if (!withheld || !locationAccessGate.takeRefusalNotice()) return null
        return photoEditorString(com.librestatic.lightforge.feature.photoeditor.R.string.photo_editor_saved_without_location)
    }

    private fun startPhotoEditorSave() = startPhotoSave(clipSeed = null)

    /** One "Save copy", from the tap until the copy is in the library. It does not depend on the editor's screen. */
    private class PhotoSaveRun(
        val id: Long,
        /** Only what the save reads: the recipe, the source and the RAW settings. No bitmaps outlive the editor. */
        val session: PhotoEditorSession,
        val clipSeed: PhotoPoint?,
        val preview: Bitmap?,
        /** The photo is in the library, so the copy can be finished without the editor. */
        val media: TimelineMedia?,
        var inpainting: InpaintingSession?,
    ) {
        /** [media], or the library's photo another app asked to edit: with it the copy can be finished after a restart. */
        var kept: TimelineMedia? = media
        var inBackground = false
        /** The copy exists: the editor is about to open it, too late to leave. */
        var published = false
        var progress = EditorSaveProgress(EditorSaveStage.Preparing)
    }

    private fun startPhotoSave(clipSeed: PhotoPoint?) {
        val session = mutablePhotoEditor.value ?: return
        if (session.content.isExporting) return
        // An external edit answers the app that asked for it, so it has to end on screen.
        val media = session.source.libraryMedia?.takeIf { mutableExternalMedia.value == null }
        val run = PhotoSaveRun(
            id = nextPendingEditorSaveId.getAndIncrement(),
            session = session.copy(
                content = PhotoEditorContentState(
                    isRaw = session.content.isRaw,
                    rawSettings = session.content.rawSettings,
                    rawOutputFormat = session.content.rawOutputFormat,
                ),
            ),
            clipSeed = clipSeed,
            preview = (session.content.subjectClipPreview.takeIf { clipSeed != null } ?: session.content.gradedPreview
                ?: session.content.erasePreview ?: session.content.preview)?.let(::pendingSavePreview),
            media = media,
            // Handed over with the save: closing the editor must not close it halfway.
            inpainting = photoInpainting.also { photoInpainting = null },
        )
        photoEditorJob?.cancel()
        photoExperimentalJob?.cancel()
        photoSaveOnScreen = run
        mutablePhotoEditor.value = session.copy(
            content = session.content.copy(
                isExporting = true,
                saveProgress = run.progress,
                canSaveInBackground = media != null,
                isExperimentalProcessing = false,
                statusMessage = null,
            ),
        )
        if (media != null && gallerySettings.value.operations.saveEditsInBackground) continuePhotoSaveInBackground()
        runPhotoSaveToEnd(run)
    }

    /**
     * Closes the editor and leaves its save running: a placeholder tile in Photos shows the editor's last preview and
     * the progress until the real copy replaces it.
     */
    fun continuePhotoSaveInBackground() {
        val run = photoSaveOnScreen ?: return
        if (run.published || run.media == null) return
        photoSaveOnScreen = null
        run.inBackground = true
        showPendingEditorSave(run)
        // Back to where the person was, normally the viewer on the original.
        closePhotoEditor()
        mutableEditorCopyOpened.tryEmit(Unit)
    }

    private fun showPendingEditorSave(run: PhotoSaveRun) {
        val media = run.media ?: return
        mutablePendingEditorSaves.update { it + PendingEditorSave(run.id, media.key, run.preview?.asImageBitmap(), run.progress) }
    }

    /** Picks up the copies that were being made when the app was closed; see [PendingPhotoSaves]. */
    private suspend fun finishInterruptedPhotoSaves(active: GalleryRuntime) {
        val unfinished = pendingPhotoSaves.unfinished() ?: return
        pendingWork.sweep(setOf(PendingWorkKind.Photo), unfinished.mapTo(HashSet()) { PendingWorkKind.Photo.key(it.id) })
        photoSaveMaker.sweepHidden(unfinished.mapTo(HashSet()) { it.id }, before = processStartMillis())
        // One at a time: several at once could run the phone out of memory again.
        unfinished.forEach { if (!pendingWork.isStopped(PendingWorkKind.Photo.key(it.id))) finishPhotoSave(it, active) }
    }

    private suspend fun finishPhotoSave(saved: InterruptedPhotoSave, active: GalleryRuntime) {
        val key = PendingWorkKind.Photo.key(saved.id)
        val problem = withContext(Dispatchers.IO) { sourceProblem(getApplication(), saved.uri) }
        val order = saved.order
        if (problem != null || order == null) {
            photoSaveMaker.deleteHidden(saved.id)
            pendingWork.stop(StoppedWork(key, PendingWorkKind.Photo, problem ?: com.librestatic.lightforge.core.model.work.WorkFailure.Unknown))
            return
        }
        val media = withContext(Dispatchers.IO) {
            runCatching { active.database.libraryDao().media(saved.source.volumeName, saved.source.mediaStoreId)?.toTimelineMedia() }.getOrNull()
        }
        if (media == null) {
            // The photo is there but the library has not caught up with it. The next launch tries again.
            Log.i(EditorSaveLogTag, "Copy ${saved.id} waits: its original is not in the library yet")
            return
        }
        val run = PhotoSaveRun(
            id = saved.id,
            session = PhotoEditorSession(
                source = EditorMediaSource(
                    uriString = saved.uri.toString(), kind = media.kind, libraryMedia = media,
                    displayName = media.displayName, width = media.width, height = media.height,
                ),
                history = EditHistory.initial(order.recipe),
                content = PhotoEditorContentState(
                    isRaw = order.isRaw,
                    rawSettings = selectedRawSettings(order.recipe),
                    rawOutputFormat = order.rawFormat,
                ),
                eraseMarks = order.eraseMarks,
                eraseGeometry = order.eraseGeometry,
            ),
            clipSeed = order.clipSeed,
            preview = saved.preview,
            media = media,
            inpainting = null,
        )
        run.inBackground = true
        showPendingEditorSave(run)
        runPhotoSaveToEnd(run, resumed = saved).join()
    }

    /** Gives the queue back the videos that were being made when the app was closed, and clears what belongs to none. */
    private suspend fun goOnWithVideoExports() {
        quickVideoSaves.handOver(videoExportStore)
        val waiting = videoExportStore.jobs.value.filter {
            it.status != VideoExportJobStatus.Completed && it.status != VideoExportJobStatus.Cancelled
        }
        withContext(Dispatchers.IO) {
            val running = listOfNotNull(quickVideoSaveKey)
            pendingWork.sweep(setOf(PendingWorkKind.Video), waiting.mapTo(HashSet()) { PendingWorkKind.Video.key(it.id) } + running)
            sweepScratch(getApplication<Application>().cacheDir, processStartMillis())
        }
        videoExportMaker.sweepHidden(waiting)
        videoExportStore.reconcile()
    }

    internal fun retryStoppedWork(work: StoppedWork) {
        when (work.kind) {
            PendingWorkKind.Photo -> work.id.toLongOrNull()?.let(::retryPhotoSave)
            PendingWorkKind.Video -> {
                pendingWork.retry(work.key)
                videoExportStore.retry(work.id)
            }
            PendingWorkKind.Gif, PendingWorkKind.Collage, PendingWorkKind.MemoryVideo -> work.id.toLongOrNull()?.let(creationRuns::retry)
        }
    }

    internal fun discardStoppedWork(work: StoppedWork) {
        when (work.kind) {
            PendingWorkKind.Photo -> work.id.toLongOrNull()?.let(::discardPhotoSave)
            PendingWorkKind.Video -> {
                videoExportStore.forget(work.id)
                pendingWork.forget(work.key)
            }
            PendingWorkKind.Gif, PendingWorkKind.Collage, PendingWorkKind.MemoryVideo -> work.id.toLongOrNull()?.let(creationRuns::discard)
        }
    }

    /** Another try for a copy that could not be made. */
    internal fun retryPhotoSave(id: Long) {
        viewModelScope.launch {
            val saved = pendingPhotoSaves.unfinished()?.firstOrNull { it.id == id } ?: return@launch
            val active = runtime.value ?: return@launch
            pendingWork.retry(PendingWorkKind.Photo.key(id))
            finishPhotoSave(saved, active)
        }
    }

    internal fun discardPhotoSave(id: Long) {
        viewModelScope.launch {
            pendingPhotoSaves.remove(id)
            photoSaveMaker.deleteHidden(id)
            pendingWork.forget(PendingWorkKind.Photo.key(id))
        }
    }

    /**
     * Makes the copy of [run] and tells the person how it went, on the editor while it is on screen or on the
     * placeholder tile after it was left in the background. The job belongs to the ViewModel, not to the editor. If
     * the app is closed first, the note in [pendingPhotoSaves] and the finished parts in [pendingWork] stay, and the
     * next launch goes on from there.
     */
    private fun runPhotoSaveToEnd(run: PhotoSaveRun, resumed: InterruptedPhotoSave? = null): Job = viewModelScope.launch {
        val throttle = SaveProgressThrottle()
        val media = run.media
        val kept = media ?: withContext(Dispatchers.IO) { libraryPhotoOf(run.session.source.uri) }.also { run.kept = it }
        val key = PendingWorkKind.Photo.key(run.id)
        val report: (EditorSaveProgress) -> Unit = { progress ->
            if (throttle.accept(progress)) {
                run.progress = progress
                if (run.inBackground) updatePendingEditorSave(run.id) { it.copy(progress = progress) }
                else mutablePhotoEditor.update { current ->
                    current?.copy(content = current.content.copy(saveProgress = progress))
                }
            }
        }
        try {
            val job = photoSaveJob(run, resumed)
            val saved = if (kept == null) photoSaveMaker.make(job, null, report) else pendingWork.run(key) {
                if (resumed == null) pendingPhotoSaves.add(run.id, kept.key, job.uri, job.orderText, run.preview)
                // Another window of the app can have finished it while this one waited its turn.
                else if (!pendingPhotoSaves.contains(run.id)) return@run null
                photoSaveMaker.make(job, { pendingWork.partial(key, it) }, report).also {
                    run.published = true
                    // First of all: from here on, starting again would make a second copy.
                    withContext(kotlinx.coroutines.NonCancellable) {
                        pendingPhotoSaves.remove(run.id)
                        pendingWork.forget(key)
                    }
                }
            }
            if (saved == null) return@launch
            run.published = true
            if (run.inBackground && media != null) {
                finishBackgroundPhotoSave(run, media, saved.copy)
            } else {
                // The editor stays up, now saying "Adding it to your photos", until finishEditorCopy swaps it
                // for the viewer on the new copy in one step.
                finishEditorCopy(saved.copy, MediaKind.Image)
                savedWithoutLocationNotice(run.session)?.let { mutableEditorCopyNotice.emit(it) }
            }
            photoSaveNotices(saved.made).takeIf { it.isNotEmpty() }?.let { mutableEditorCopyNotice.emit(it.joinToString("\n")) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            Log.w(EditorSaveLogTag, "Saving the edited copy failed", failure)
            if (!run.published) photoSaveFailed(run, failure)
        } finally {
            if (photoSaveOnScreen === run) photoSaveOnScreen = null
            run.inpainting?.close()
            if (run.inBackground && !run.published) removePendingEditorSave(run.id)
        }
    }

    /**
     * The library's entry for a photo that another app sent here to be opened or edited. Null for what only that app
     * has: the permission to read it ends when this app is closed, so nobody could go on with its copy.
     */
    private suspend fun libraryPhotoOf(uri: Uri): TimelineMedia? = try {
        if (uri.authority != MediaStore.AUTHORITY) null else {
            val volume = getApplication<Application>().contentResolver
                .query(uri, arrayOf(MediaStore.MediaColumns.VOLUME_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
            volume?.let { runtime.value?.database?.libraryDao()?.media(it, ContentUris.parseId(uri))?.toTimelineMedia() }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (unreadable: Exception) {
        Log.i(EditorSaveLogTag, "The photo is not one of the library", unreadable)
        null
    }

    /** On screen the edit is still open, so a message is enough. In the background the copy waits for the person. */
    private suspend fun photoSaveFailed(run: PhotoSaveRun, failure: Throwable) {
        if (photoSaveOnScreen === run) photoSaveOnScreen = null
        val key = PendingWorkKind.Photo.key(run.id)
        if (run.inBackground) {
            photoSaveMaker.deleteHidden(run.id)
            pendingWork.stop(key, PendingWorkKind.Photo, failure)
            return
        }
        if (run.kept != null) {
            pendingPhotoSaves.remove(run.id)
            pendingWork.forget(key)
        }
        updatePhotoExportFailure(workFailureText(getApplication(), stoppedWork(key, PendingWorkKind.Photo, failure)))
    }

    private suspend fun photoSaveJob(run: PhotoSaveRun, resumed: InterruptedPhotoSave?): PhotoSaveJob {
        val session = run.session
        val order = resumed?.order ?: PhotoSaveOrder(
            recipe = session.history.present.let { recipe -> run.kept?.let { recipe.copy(source = it.key) } ?: recipe },
            isRaw = session.content.isRaw,
            rawFormat = session.content.rawOutputFormat,
            eraseMarks = session.eraseMarks,
            eraseGeometry = session.eraseGeometry,
            clipSeed = run.clipSeed,
        )
        val storedMime = withContext(Dispatchers.IO) {
            session.source.libraryMedia?.let { media ->
                runtime.value?.database?.libraryDao()?.media(media.key.volumeName, media.key.mediaStoreId)?.mimeType
            } ?: session.source.mimeType
        }
        return PhotoSaveJob(
            id = run.id, uri = session.source.uri, order = order,
            orderText = resumed?.orderText ?: PhotoSaveOrderCodec.encode(order),
            mimeType = imageExportMime(storedMime),
            pixels = session.source.width.toLong() * session.source.height,
            inpainting = run.inpainting,
        )
    }

    private fun photoSaveNotices(made: FinishedPhoto): List<String> = made.warnings.distinct().map { warning ->
        photoEditorString(
            when (warning) {
                PhotoExportWarning.FullResolutionPng ->
                    com.librestatic.lightforge.feature.photoeditor.R.string.photo_editor_warning_png
                PhotoExportWarning.HdrMetadataNotCopied ->
                    com.librestatic.lightforge.feature.photoeditor.R.string.photo_editor_warning_hdr_metadata
            },
        )
    } + listOfNotNull(made.missingLookId?.let {
        photoEditorString(com.librestatic.lightforge.feature.photoeditor.R.string.photo_editor_look_missing)
    })

    private suspend fun finishBackgroundPhotoSave(run: PhotoSaveRun, media: TimelineMedia, copy: PublishedCopy) {
        val copyKey = MediaKey(MediaStore.getVolumeName(copy.uri), ContentUris.parseId(copy.uri))
        val place = editedCopyPlacement.placeFor(copy.uri, media)
        updatePendingEditorSave(run.id) {
            it.copy(
                completedKey = copyKey,
                completedSortMillis = place,
                progress = EditorSaveProgress(EditorSaveStage.AddingToLibrary),
            )
        }
        try {
            // Before the refresh, which can take long: a copy left on today meanwhile would
            // count there, and stay there if the app is closed.
            val placed = place == null || editedCopyPlacement.move(copyKey, media, place)
            refreshLibrary()
            if (place != null && !placed) editedCopyPlacement.move(copyKey, media, place)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            Log.w(EditorSaveLogTag, "Refreshing the library after a background save failed", failure)
        }
        // The tile leaves in the same pass that the real row shows up; this only covers a row that
        // never reaches the grid (filtered out, far off screen). Counted from the end of the refresh,
        // which can take longer than this on a large library.
        viewModelScope.launch { delay(PendingEditorSaveFallbackMillis); removePendingEditorSave(run.id) }
        mutableEditorCopyNotice.emit(
            savedWithoutLocationNotice(run.session)
                ?: photoEditorString(com.librestatic.lightforge.feature.photoeditor.R.string.photo_editor_background_saved),
        )
    }

    private fun updatePendingEditorSave(id: Long, change: (PendingEditorSave) -> PendingEditorSave) {
        mutablePendingEditorSaves.update { saves -> saves.map { if (it.id == id) change(it) else it } }
    }

    private fun removePendingEditorSave(id: Long) {
        mutablePendingEditorSaves.update { saves -> saves.filterNot { it.id == id } }
    }

    /** A small copy of the editor's picture for the placeholder tile; never the editor's own bitmap, which it recycles. */
    private fun pendingSavePreview(source: Bitmap): Bitmap? = runCatching {
        if (source.isRecycled) return null
        val software = if (source.config == Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888, false) else source
        val scale = (PendingSavePreviewPx.toFloat() / maxOf(software.width, software.height)).coerceAtMost(1f)
        val scaled = Bitmap.createScaledBitmap(
            software,
            (software.width * scale).roundToInt().coerceAtLeast(1),
            (software.height * scale).roundToInt().coerceAtLeast(1),
            true,
        )
        if (scaled === source) source.copy(Bitmap.Config.ARGB_8888, false) else scaled.also {
            if (software !== source && software !== it) software.recycle()
        }
    }.getOrNull()

    /** Experimental object eraser: erases the preview copy only; Save copy re-applies the dabs at full size. */
    fun applyObjectErase(points: List<PhotoPoint>) {
        val session = mutablePhotoEditor.value ?: return
        if (session.content.preview == null) return
        if (points.isEmpty() || session.content.isRaw) return
        val geometry = photoGeometryOperations(session.history.present.operations)
        val updated = if (photoGeometryProjectable(geometry) && session.eraseGeometry == null) {
            session.copy(eraseMarks = session.eraseMarks + points.mapNotNull { projectToSource(it, geometry) })
        } else {
            session.copy(eraseMarks = session.eraseMarks + points, eraseGeometry = geometry)
        }
        runObjectErase(updated, record = true)
    }

    /** Opens the inpainting model while the user paints, so the first Apply does not wait for it. */
    fun prepareObjectEraser() {
        val editor = mutablePhotoEditor.value ?: return
        val session = photoInpaintingSession()
        if (!session.needsPreparing() || editor.content.isEraserPreparing) return
        // Apply stays disabled, with a notice, until the model is open.
        mutablePhotoEditor.value = editor.copy(content = editor.content.copy(isEraserPreparing = true))
        viewModelScope.launch {
            try {
                runCatching { session.prepare() }
            } finally {
                mutablePhotoEditor.value?.let { current ->
                    mutablePhotoEditor.value = current.copy(content = current.content.copy(isEraserPreparing = false))
                }
            }
        }
    }

    /**
     * Erases [session]'s marks from its current preview, e.g. after a geometry edit re-rendered it. With [record]
     * the new marks become an undoable step once the erase succeeds.
     */
    private fun runObjectErase(session: PhotoEditorSession, record: Boolean = false) {
        val preview = session.content.preview ?: return
        val marks = editedEraseMarks(session)
        // The new marks are stored only once the erase succeeds.
        val shown = mutablePhotoEditor.value ?: return
        mutablePhotoEditor.value = shown.copy(
            content = shown.content.copy(isExperimentalProcessing = true, statusMessage = null),
        )
        photoExperimentalJob?.cancel()
        photoExperimentalJob = viewModelScope.launch {
            val erased = try {
                photoInpaintingSession().erase(preview, eraseRegionsFor(marks, preview.width, preview.height))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            }
            val current = mutablePhotoEditor.value
            if (current == null || current.content.preview !== preview) {
                erased?.bitmap?.recycle()
                return@launch
            }
            if (erased == null) {
                mutablePhotoEditor.value = current.copy(
                    content = current.content.copy(
                        isExperimentalProcessing = false,
                        statusMessage = getApplication<Application>().getString(
                            com.librestatic.lightforge.feature.photoeditor.R.string.photo_editor_preview_unavailable,
                        ),
                    ),
                )
                return@launch
            }
            current.content.erasePreview?.recycle()
            retirePhotoBitmap(current.content.gradedPreview)
            val erasedSession = current.copy(
                eraseMarks = session.eraseMarks,
                eraseGeometry = session.eraseGeometry,
                content = current.content.copy(
                    erasePreview = erased.bitmap,
                    // The graded copy now derives from the erased frame, so it is regraded below.
                    gradedPreview = null,
                    eraseMethod = erased.method,
                    isExperimentalProcessing = false,
                    isDirty = true,
                ),
            )
            mutablePhotoEditor.value = if (record) erasedSession.withEraseCheckpoint() else erasedSession
            requestPhotoGrade(final = true)
        }
    }

    private fun photoInpaintingSession(): InpaintingSession =
        photoInpainting ?: InpaintingSession(getApplication()).also { photoInpainting = it }

    private fun releasePhotoInpainting() {
        photoInpainting?.close()
        photoInpainting = null
    }

    /** The session's eraser marks in the coordinates of its current edited image. */
    private fun editedEraseMarks(session: PhotoEditorSession): List<PhotoPoint> {
        session.eraseGeometry?.let { return session.eraseMarks }
        val geometry = photoGeometryOperations(session.history.present.operations)
        return session.eraseMarks.mapNotNull { projectToEdited(it, geometry) }
    }

    fun clearObjectErase() {
        val session = mutablePhotoEditor.value ?: return
        photoExperimentalJob?.cancel()
        session.content.erasePreview?.recycle()
        retirePhotoBitmap(session.content.gradedPreview)
        val cleared = session.copy(
            eraseMarks = emptyList(),
            eraseGeometry = null,
            content = session.content.copy(
                erasePreview = null,
                gradedPreview = null,
                eraseMethod = null,
                isExperimentalProcessing = false,
                isDirty = session.history.present.operations.isNotEmpty(),
            ),
        )
        // Clearing is undoable too, when there was something to clear.
        mutablePhotoEditor.value = if (session.eraseMarks.isNotEmpty()) cleared.withEraseCheckpoint() else cleared
        requestPhotoGrade(final = true)
    }

    /** Experimental subject clip: previews the cut-out of the displayed photo around [seed]. */
    fun previewSubjectClip(seed: PhotoPoint) {
        val session = mutablePhotoEditor.value ?: return
        val source = session.content.erasePreview ?: session.content.preview ?: return
        if (session.content.isRaw) return
        mutablePhotoEditor.value = session.copy(
            content = session.content.copy(subjectClipSeed = seed, isExperimentalProcessing = true, statusMessage = null),
        )
        photoExperimentalJob?.cancel()
        photoExperimentalJob = viewModelScope.launch {
            val clip = try {
                withContext(Dispatchers.Default) {
                    SubjectClipper().clipSubject(
                        source,
                        seedX = (seed.x * source.width).toInt(),
                        seedY = (seed.y * source.height).toInt(),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            }
            val current = mutablePhotoEditor.value
            if (current == null || current.content.subjectClipSeed != seed ||
                (current.content.erasePreview ?: current.content.preview) !== source
            ) {
                clip?.bitmap?.recycle()
                return@launch
            }
            current.content.subjectClipPreview?.recycle()
            val usable = clip?.takeUnless { it.isEmpty }
            if (clip != null && usable == null) clip.bitmap.recycle()
            mutablePhotoEditor.value = current.copy(
                content = current.content.copy(
                    subjectClipPreview = usable?.bitmap,
                    subjectClipMethod = clip?.method,
                    isExperimentalProcessing = false,
                    statusMessage = if (clip != null && usable == null) {
                        getApplication<Application>().getString(
                            com.librestatic.lightforge.feature.photoeditor.R.string.photo_editor_clip_no_subject,
                        )
                    } else null,
                ),
            )
        }
    }

    /** Saves the subject cut-out as a new PNG with transparency; the original is never modified. */
    fun saveSubjectClip() {
        val content = mutablePhotoEditor.value?.content ?: return
        val seed = content.subjectClipSeed ?: return
        if (content.isExporting || content.isRaw) return
        startPhotoSave(clipSeed = seed)
    }

    /**
     * Geometry changed to [recipe]: source-anchored eraser marks survive and are re-applied when
     * the new preview renders; marks drawn under a straighten (and the clip seed) are dropped.
     */
    private fun retargetExperimentalPhotoEdits(recipe: EditRecipe) {
        val session = mutablePhotoEditor.value ?: return
        val geometry = photoGeometryOperations(recipe.operations)
        val keep = session.eraseMarks.isNotEmpty() && (
            (session.eraseGeometry == null && photoGeometryProjectable(geometry)) || session.eraseGeometry == geometry
            )
        if (!keep) return dropExperimentalPhotoEdits()
        photoExperimentalJob?.cancel()
        session.content.erasePreview?.recycle()
        session.content.subjectClipPreview?.recycle()
        retirePhotoBitmap(session.content.gradedPreview)
        mutablePhotoEditor.value = session.copy(
            content = session.content.copy(
                erasePreview = null,
                gradedPreview = null,
                subjectClipPreview = null,
                subjectClipSeed = null,
                subjectClipMethod = null,
                isExperimentalProcessing = false,
            ),
        )
    }

    /** Geometry changed: eraser dabs and the clip seed no longer line up with the photo. */
    private fun dropExperimentalPhotoEdits() {
        val session = mutablePhotoEditor.value ?: return
        val hadErase = session.eraseMarks.isNotEmpty()
        if (!hadErase && session.content.subjectClipSeed == null && session.content.erasePreview == null) return
        photoExperimentalJob?.cancel()
        session.content.erasePreview?.recycle()
        session.content.subjectClipPreview?.recycle()
        retirePhotoBitmap(session.content.gradedPreview)
        mutablePhotoEditor.value = session.copy(
            eraseMarks = emptyList(),
            eraseGeometry = null,
            content = session.content.copy(
                erasePreview = null,
                gradedPreview = null,
                eraseMethod = null,
                subjectClipPreview = null,
                subjectClipSeed = null,
                subjectClipMethod = null,
                isExperimentalProcessing = false,
                statusMessage = if (hadErase) getApplication<Application>().getString(
                    com.librestatic.lightforge.feature.photoeditor.R.string.photo_editor_eraser_reset,
                ) else session.content.statusMessage,
            ),
        )
    }

    private fun recycleExperimentalPreviews(content: PhotoEditorContentState?) {
        content?.erasePreview?.recycle()
        content?.subjectClipPreview?.recycle()
    }

    private fun updatePhotoExportFailure(reason: String) {
        mutablePhotoEditor.value = mutablePhotoEditor.value?.copy(
            content = mutablePhotoEditor.value!!.content.copy(isExporting = false, saveProgress = null, statusMessage = reason),
        )
    }

    fun closePhotoEditor() {
        val session = mutablePhotoEditor.value
        photoEditorOpenGeneration++
        mutablePhotoEditorOpening.value = false
        photoEditorJob?.cancel()
        photoAutoEnhancementJob?.cancel()
        photoAutoEnhancementGeneration++
        stopPhotoGradeWork()
        val pendingRecipeWrite = photoRecipeJob
        photoRecipeJob = null
        pendingRecipeWrite?.cancel()
        closeRawPreviewSession()
        photoExperimentalJob?.cancel()
        releasePhotoInpainting()
        recycleExperimentalPreviews(session?.content)
        val discarded = session?.source?.libraryMedia
        if (discarded != null) {
            val previousDiscard = photoRecipeDiscardJobs[discarded.key]
            photoRecipeDiscardJobs[discarded.key] = viewModelScope.launch {
                previousDiscard?.join()
                pendingRecipeWrite?.join()
                restorePhotoRecipeEntry(session)
            }
        }
        session?.content?.preview?.recycle()
        session?.content?.originalPreview?.takeIf { it !== session.content.preview }?.recycle()
        session?.content?.cropSourcePreview?.takeIf {
            it !== session.content.preview && it !== session.content.originalPreview
        }?.recycle()
        mutablePhotoEditor.value = null
        // Deferred: the stage may still be drawing them for a frame after the session is gone.
        retirePhotoBitmap(session?.content?.gradedPreview)
        session?.content?.lookThumbnails?.values?.forEach(::retirePhotoBitmap)
        PhotoGraders.trim(getApplication())
    }

    private suspend fun restorePhotoRecipeEntry(session: PhotoEditorSession) {
        val media = session.source.libraryMedia ?: return
        val active = runtime.value ?: return
        withContext(Dispatchers.IO) {
            active.database.withTransaction {
                val row = active.database.libraryDao().media(media.key.volumeName, media.key.mediaStoreId)
                // A deleted/replaced source is not resurrected by editor cleanup.
                if (row == null || row.generationModified != media.generationModified) return@withTransaction
                val dao = active.database.editRecipeDao()
                val entry = session.entryRecipe
                if (entry == null) dao.deleteRecipe(session.history.present.recipeId)
                else if (dao.load(entry.recipeId) != entry) dao.replace(entry, session.entryRecipeUpdatedAtMillis)
            }
        }
    }

    private fun closeRawPreviewSession() {
        rawPreviewRequests?.close()
        rawPreviewRequests = null
        rawPreviewJob?.cancel()
        rawPreviewJob = null
        rawPreviewSession?.close()
        rawPreviewSession = null
        rawPreviewProfile = null
        rawOriginalFraming = null
        rawCropToolActive = false
        rawPreviewGeneration++
    }

    private fun startRawPreviewWorker(
        source: EditorMediaSource,
        stagedRaw: RawPreviewSession,
    ) {
        rawPreviewRequests?.close()
        rawPreviewJob?.cancel()
        rawPreviewProfile = RawPreviewPolicy.detect(getApplication())
        val requests = Channel<RawPreviewRequest>(Channel.CONFLATED)
        rawPreviewRequests = requests
        rawPreviewJob = viewModelScope.launch {
            // The conflated channel keeps only the newest request, so one render at a time is the
            // only throttle needed and results arrive in request order.
            for (request in requests) {
                var cropSource: Bitmap? = null
                var fullSensorSource = false
                var refreshedOriginal: Bitmap? = null
                val rendered = try {
                    // Before/after compare the same frame: a framing change re-develops the original.
                    if (request.final && request.settings.cameraFraming != rawOriginalFraming) {
                        refreshedOriginal = stagedRaw.renderPreview(
                            RawDevelopmentSettings(cameraFraming = request.settings.cameraFraming), 1_600,
                        )
                    }
                    val cropOperations = request.recipe.operations.filter {
                        it is EditOperation.Rotate || it is EditOperation.Flip
                    }
                    if (request.final && request.fullSensorCropSource) {
                        // Full area first: the native handle reopens on a framing change, so the
                        // framed develop below leaves the session on the framing the editor shows.
                        val full = stagedRaw.renderPreview(
                            request.settings.copy(cameraFraming = false), request.maxDimension,
                        )
                        cropSource = photoRenderer.renderDecoded(
                            full,
                            request.recipe.copy(operations = cropOperations),
                        )
                        if (cropSource !== full) full.recycle()
                        fullSensorSource = true
                    }
                    val developed = stagedRaw.renderPreview(
                        request.settings, request.maxDimension, request.approximate,
                    )
                    val cropInput = if (request.final && cropSource == null) {
                        developed.copy(Bitmap.Config.ARGB_8888, false)
                    } else null
                    if (cropInput != null) {
                        cropSource = photoRenderer.renderDecoded(
                            cropInput,
                            request.recipe.copy(operations = cropOperations),
                        )
                    }
                    photoRenderer.renderDecoded(
                        developed,
                        request.recipe.copy(
                            operations = photoBaseOperations(request.recipe)
                                .filterNot { it is EditOperation.RawDevelop },
                        ),
                    )
                } catch (cancelled: CancellationException) {
                    cropSource?.recycle()
                    refreshedOriginal?.recycle()
                    throw cancelled
                } catch (failure: Throwable) {
                    cropSource?.recycle()
                    refreshedOriginal?.recycle()
                    if (request.generation == rawPreviewGeneration) {
                        mutablePhotoEditor.value = mutablePhotoEditor.value?.let { current ->
                            current.copy(content = current.content.copy(
                                isRendering = false,
                                statusMessage = getApplication<Application>().getString(
                                    com.librestatic.lightforge.feature.photoeditor.R.string.photo_editor_preview_unavailable,
                                ),
                            ))
                        }
                    }
                    continue
                }
                val grade = gradeNewPhotoFrame(rendered, request.recipe)
                val current = mutablePhotoEditor.value
                if (current?.source?.stableId == source.stableId) {
                    retirePhotoBitmap(current.content.gradedPreview)
                    current.content.preview?.takeIf { old ->
                        old !== rendered && old !== current.content.originalPreview &&
                            old !== current.content.cropSourcePreview
                    }?.recycle()
                    if (cropSource != null) {
                        current.content.cropSourcePreview?.takeIf { old ->
                            old !== current.content.preview && old !== current.content.originalPreview &&
                                old !== cropSource
                        }?.recycle()
                    }
                    if (refreshedOriginal != null) {
                        current.content.originalPreview?.takeIf { old ->
                            old !== rendered && old !== cropSource && old !== refreshedOriginal
                        }?.recycle()
                        rawOriginalFraming = request.settings.cameraFraming
                    }
                    mutablePhotoEditor.value = current.copy(
                        content = current.content.copy(
                            preview = rendered,
                            originalPreview = refreshedOriginal ?: current.content.originalPreview,
                            gradedPreview = grade.graded,
                            cropSourcePreview = cropSource ?: current.content.cropSourcePreview,
                            cropSourceFullSensor = if (cropSource != null) {
                                fullSensorSource
                            } else {
                                current.content.cropSourceFullSensor
                            },
                            // A newer request is still pending while the user keeps dragging.
                            isRendering = request.generation != rawPreviewGeneration,
                            statusMessage = null,
                        ),
                    )
                    afterPhotoFramePublished(grade, final = request.final)
                } else {
                    grade.graded?.recycle()
                    rendered.recycle()
                    cropSource?.takeIf { it !== rendered }?.recycle()
                    refreshedOriginal?.recycle()
                }
            }
        }
    }

    private fun enqueueRawPreview(
        settings: RawDevelopmentSettings,
        recipe: EditRecipe,
        final: Boolean,
    ) {
        val profile = rawPreviewProfile ?: return
        val generation = ++rawPreviewGeneration
        rawPreviewRequests?.trySend(
            RawPreviewRequest(
                generation = generation,
                settings = settings,
                recipe = recipe,
                maxDimension = if (final) 1_600 else profile.maxDimension,
                approximate = !final,
                final = final,
                // A recorded perspective has its corners in the framed image, so it keeps the frame.
                fullSensorCropSource = final && rawCropToolActive && settings.cameraFraming &&
                    recipe.operations.none { it is EditOperation.Perspective } &&
                    mutablePhotoEditor.value?.content?.rawMetadata?.hasMeaningfulCameraCrop == true,
            ),
        )
    }

    private suspend fun renderPhotoEditorPreview(
        active: GalleryRuntime,
        source: EditorMediaSource,
        recipe: EditRecipe,
    ) {
        val currentBeforeRender = mutablePhotoEditor.value
        val baseRecipe = recipe.copy(operations = photoBaseOperations(recipe))
        val preview = try {
            if (currentBeforeRender?.content?.isRaw == true) {
                val developed = rawPreviewSession?.renderPreview(
                    currentBeforeRender.content.rawSettings,
                    1_600,
                ) ?: RawDeveloper(
                    getApplication<Application>().contentResolver,
                    java.io.File(getApplication<Application>().cacheDir, "raw-scratch"),
                ).renderPreview(source.uri, currentBeforeRender.content.rawSettings, 1_600)
                photoRenderer.renderDecoded(
                    developed,
                    baseRecipe.copy(operations = baseRecipe.operations.filterNot { it is EditOperation.RawDevelop }),
                )
            } else photoRenderer
                .renderPreview(source.uri, baseRecipe, 1_600)
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Throwable) {
            val current = mutablePhotoEditor.value
            if (current?.source?.stableId == source.stableId && current.history.present.revision == recipe.revision) {
                photoPreviewFailed(current, failure)
            }
            return
        }
        val originalPreview = if (currentBeforeRender?.content?.originalPreview == null) {
            runCatching {
                if (currentBeforeRender?.content?.isRaw == true) {
                    // Same frame as the edit, so before/after compare like with like.
                    val framing = currentBeforeRender.content.rawSettings.cameraFraming
                    val original = RawDevelopmentSettings(cameraFraming = framing)
                    (rawPreviewSession?.renderPreview(original, 1_600)
                        ?: RawDeveloper(
                            getApplication<Application>().contentResolver,
                            java.io.File(getApplication<Application>().cacheDir, "raw-scratch"),
                        ).renderPreview(source.uri, original, 1_600)).also { rawOriginalFraming = framing }
                } else {
                    photoRenderer.renderPreview(
                        source.uri,
                        recipe.copy(operations = emptyList(), revision = 0),
                        1_600,
                    )
                }
            }.getOrNull()
        } else currentBeforeRender.content.originalPreview
        val cropSourceRecipe = baseRecipe.copy(
            operations = recipe.operations.filter { it is EditOperation.Rotate || it is EditOperation.Flip },
        )
        val cropSourcePreview = runCatching {
            if (cropSourceRecipe.isIdentity) {
                originalPreview
            } else if (currentBeforeRender?.content?.isRaw == true) {
                val developed = rawPreviewSession?.renderPreview(
                    currentBeforeRender.content.rawSettings,
                    1_600,
                ) ?: RawDeveloper(
                    getApplication<Application>().contentResolver,
                    java.io.File(getApplication<Application>().cacheDir, "raw-scratch"),
                ).renderPreview(source.uri, currentBeforeRender.content.rawSettings, 1_600)
                photoRenderer.renderDecoded(
                    developed,
                    cropSourceRecipe,
                )
            } else photoRenderer.renderPreview(
                source.uri, cropSourceRecipe, 1_600,
            )
        }.getOrNull()
        val grade = gradeNewPhotoFrame(preview, recipe)
        val current = mutablePhotoEditor.value
        if (current?.history?.present?.revision == recipe.revision) {
            current.content.preview?.takeIf { it !== preview }?.recycle()
            current.content.cropSourcePreview?.takeIf {
                it !== preview && it !== originalPreview && it !== cropSourcePreview
            }?.recycle()
            retirePhotoBitmap(current.content.gradedPreview)
            mutablePhotoEditor.value = current.copy(
                content = current.content.copy(
                    preview = preview,
                    originalPreview = originalPreview,
                    cropSourcePreview = cropSourcePreview,
                    cropSourceFullSensor = false,
                    gradedPreview = grade.graded,
                    isRendering = false,
                ),
            )
            afterPhotoFramePublished(grade, final = true)
            if (!current.content.isRaw && current.content.autoEnhancementSuggestions == null) {
                startPhotoAutoEnhancementAnalysis(current.source.stableId, originalPreview ?: preview)
            }
            // Eraser marks kept across a geometry edit are re-applied to the new preview.
            mutablePhotoEditor.value?.takeIf { it.eraseMarks.isNotEmpty() && it.content.erasePreview == null }
                ?.let(::runObjectErase)
        } else {
            grade.graded?.recycle()
            preview.recycle()
            cropSourcePreview?.takeIf { it !== originalPreview && it !== preview }?.recycle()
            originalPreview?.takeIf {
                it !== currentBeforeRender?.content?.originalPreview && it !== preview
            }?.recycle()
        }
    }

    private fun startPhotoAutoEnhancementAnalysis(sourceId: String, source: Bitmap) {
        photoAutoEnhancementJob?.cancel()
        val generation = ++photoAutoEnhancementGeneration
        photoAutoEnhancementJob = viewModelScope.launch(Dispatchers.Default) {
            val suggestions = runCatching { PhotoAutoEnhancementAnalyzer.analyze(source) }.getOrNull()
            val current = mutablePhotoEditor.value
            if (generation != photoAutoEnhancementGeneration || current?.source?.stableId != sourceId) return@launch
            mutablePhotoEditor.value = current.copy(
                content = current.content.copy(
                    autoEnhancementSuggestions = suggestions,
                    isAutoEnhancementAnalyzing = false,
                ),
            )
        }
    }

    private fun VideoEditorSession.withVideoExportState(
        jobs: List<VideoExportJob>,
    ): VideoEditorSession {
        val job = if (recovered) jobs.firstOrNull { it.id == exportJobId && it.inputUri == source.uriString }
            else trackedVideoExport(jobs, exportJobId, source.uriString)
        if (job == null) return this
        val exportedRecipe = pendingExportRecipe
            ?.takeIf { exportJobId == null || exportJobId == job.id }
            ?: if (recovered) runCatching { VideoEditorRestoreSnapshot.decodeRecipeExact(job.encodedRecipe) }.getOrNull()
            else runCatching { VideoEditRecipeCodec.decode(job.encodedRecipe) }.getOrNull()
                ?.normalizedForEditor(content.durationMillis, content.isHevcMain10Available)
        val nextBaseline = if (job.status == VideoExportJobStatus.Completed) {
            exportedRecipe ?: baselineRecipe
        } else {
            baselineRecipe
        }
        val nextPending = exportedRecipe.takeIf { job.isActive }
        val statusMessage = when (job.status) {
            VideoExportJobStatus.Queued -> getApplication<Application>().getString(R.string.video_export_queued)
            // The app announces how the export ended on every screen, this one included: saying it here too showed
            // two notices at once.
            VideoExportJobStatus.Completed, VideoExportJobStatus.Failed, VideoExportJobStatus.Cancelled ->
                content.statusMessage.takeIf { !content.isExporting }
            VideoExportJobStatus.Running -> null
        }
        return copy(
            baselineRecipe = nextBaseline,
            pendingExportRecipe = nextPending,
            exportJobId = job.id,
            content = content.copy(
                isExporting = job.isActive,
                isDirty = recipe != (nextPending ?: nextBaseline),
                exportProgress = job.progressPermille / 1000f,
                exportPhase = job.phase,
                usedSoftwareCodec = job.usedSoftwareCodec,
                statusMessage = statusMessage,
            ),
        )
    }

    /** The picture already on screen, to keep it there while an editor gets ready. */
    internal fun editorOpeningPicture(): android.graphics.Bitmap? = mutableCurrentMedia.value?.let { media ->
        val onScreen = if (media.kind != MediaKind.Image) null else when (val state = mutablePhotoState.value) {
            is PhotoLoadState.Ready -> (state.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
            is PhotoLoadState.Thumbnail -> state.bitmap
            else -> null
        }
        onScreen ?: runtime.value?.thumbnails?.bestCached(media.key, media.generationModified)
    }

    fun openVideoEditor(media: TimelineMedia) {
        if (media.kind != MediaKind.Video) return
        mutableCurrentMedia.value = media
        captureViewerRecovery(media)
        openVideoEditor(EditorMediaSource(
            uriString = mediaUri(media).toString(), kind = media.kind, libraryMedia = media,
            displayName = media.displayName, width = media.width, height = media.height,
            durationMillis = media.durationMillis,
        ))
    }

    private fun openVideoEditor(opened: EditorMediaSource, restoring: VideoEditorDraftRestore? = null) {
        var source = opened
        val listed = opened.libraryMedia
        // A tap, in the library or from another app, gets the notice. A restored draft is kept, unless its file is gone.
        val notify = restoring == null
        var freshProof: ViewerRestoreSnapshot? = null
        val externalRestoring = restoring as? ExternalVideoEditorRestoreSnapshot
        val libraryRestoring = restoring as? VideoEditorRestoreSnapshot
        externalVideoAccessJob?.cancel()
        pendingRestoredExternalVideoEditor = null
        externalVideoEditorSnapshot = externalRestoring
        videoEditorJob?.cancel()
        videoAnnotationTrackingEpoch.cancel()
        videoAnnotationTrackingJob?.cancel()
        videoAnnotationUndo.clear()
        videoAnnotationRedo.clear()
        videoEditHistory.clear()
        val generation = ++videoEditorOpenGeneration
        val sessionId = restoring?.id ?: java.util.UUID.randomUUID().toString()
        pendingRestoredVideoEditor = null
        videoEditorSnapshot = libraryRestoring
        mutableVideoEditorSessionId.value = sessionId
        mutableVideoEditor.value = null
        saveCreationState()
        val pendingDiscard = listed?.let { videoRecipeDiscardJobs[it.key] }
        val sourceQuery = libraryRestoring?.source?.query ?: viewerQuery
        mutableVideoEditorOpening.value = true
        videoEditorJob = viewModelScope.launch {
            try {
                pendingDiscard?.join()
                if (generation != videoEditorOpenGeneration) return@launch
                val active = runtime.value ?: run {
                    if (notify) refuseVideoEditor(generation, listed, "the library is not open", canRetry = true)
                    return@launch
                }
                val permission = access.value
                if (notify && listed != null) {
                    // A fresh open uses the file as it is now, however far behind the list or the library are.
                    when (val decision = withContext(Dispatchers.IO) { videoAsItIsNow(listed) }) {
                        is VideoToEdit.Refused -> {
                            refuseVideoEditor(generation, listed, decision.reason, decision.canRetry, decision.noLength)
                            return@launch
                        }
                        is VideoToEdit.Ready -> {
                            if (generation != videoEditorOpenGeneration) return@launch
                            val media = decision.media
                            if (media != listed) {
                                mutableCurrentMedia.value = media
                                captureViewerRecovery(media)
                                source = source.copy(
                                    libraryMedia = media, durationMillis = media.durationMillis,
                                    width = media.width, height = media.height,
                                )
                            }
                            freshProof = ViewerRestoreSnapshot(
                                media.key, MediaKind.Video, media.generationModified, decision.generationAdded,
                                false, sourceQuery,
                            )
                        }
                    }
                }
                // Restoring after process death stays strict: the draft belongs to exactly that file.
                val recoverySource = freshProof ?: source.libraryMedia?.let { media -> withContext(Dispatchers.IO) {
                    val row = active.database.libraryDao().media(media.key.volumeName, media.key.mediaStoreId)
                        ?: return@withContext null
                    val actual = com.librestatic.lightforge.core.mediastore.MediaStoreReader(getApplication<Application>().contentResolver)
                        .readOne(media.key) ?: return@withContext null
                    if (!videoIsAsListed(
                            media, row.isAccessible, row.mediaType == 3, row.isTrashed, row.generationModified,
                            row.generationAdded, actual, videoDurationMillis(media, actual) ?: 0, source.durationMillis,
                        )
                    ) return@withContext null
                    ViewerRestoreSnapshot(media.key, MediaKind.Video, actual.generationModified, actual.generationAdded, false, sourceQuery)
                } }
                if (source.libraryMedia != null && recoverySource == null) {
                    if (listed != null && withContext(Dispatchers.IO) { isGone(listed.key) }) {
                        refuseVideoEditor(generation, null, "the draft's file is gone", canRetry = false)
                        return@launch
                    }
                    Log.w(EditorOpeningTag, "Video draft not restored: the file changed or is not in the library")
                    return@launch
                }
                if (libraryRestoring != null && (recoverySource != libraryRestoring.source || source.durationMillis != libraryRestoring.durationMillis)) {
                    Log.w(EditorOpeningTag, "Video draft not restored: the file is not the one it was made for")
                    return@launch
                }
                val externalProof = if (source.libraryMedia != null) null else externalRestoring?.source
                    ?: withContext(Dispatchers.IO) {
                        val fingerprint = externalVideoFingerprint {
                            requireNotNull(getApplication<Application>().contentResolver.openInputStream(source.uri))
                        }
                        ExternalVideoSourceSnapshot.validatedCopy(ExternalVideoSourceSnapshot(
                            source.uriString, source.mimeType ?: "video/*", source.displayName ?: source.uriString,
                            source.width, source.height, source.durationMillis, fingerprint.sizeBytes, fingerprint.sha256,
                        ))
                    }
                val storedEntity = if (restoring != null) null else source.libraryMedia?.let { media -> withContext(Dispatchers.IO) {
                    active.database.colorEditDao().videoRecipe(
                        media.key.volumeName, media.key.mediaStoreId, media.generationModified,
                    )
                } }
                val stored = storedEntity
                    ?.let { runCatching { VideoEditRecipeCodec.decode(it.encodedRecipe) }.getOrNull() }
                val inputUri = source.uriString
                val activeExport = if (restoring != null) videoExportStore.jobs.value.firstOrNull {
                    it.id == restoring.exportJobId && it.inputUri == inputUri
                } else activeVideoExportForInput(videoExportStore.jobs.value, inputUri)
                val exportedRecipe = activeExport?.let { job ->
                    runCatching { VideoEditRecipeCodec.decode(job.encodedRecipe) }.getOrNull()
                }
                val detection = if (restoring == null) LogProfileDetector(getApplication<Application>()).detect(source.uri)
                    else com.librestatic.lightforge.core.editing.video.LogProfileDetection(
                        VideoEditorRestoreSnapshot.decodeRecipeExact(restoring.recipe).colorGrade.inputProfile, 0f, "",
                    )
                val initialRecipe = VideoEditRecipe(
                    colorGrade = VideoColorGrade(
                        inputProfile = detection.profile,
                        profileWasAutoDetected = detection.confidence >= 0.8f,
                    ),
                )
                val supportsMain10 = VideoOutputCapabilities.supportsHevcMain10()
                val hdrCapabilities = VideoOutputCapabilities.hdr(getApplication<Application>())
                val loadedRecipe = restoring?.let { VideoEditorRestoreSnapshot.decodeRecipeExact(it.recipe) } ?: (preferredVideoEditorRecipe(
                    storedRecipe = stored,
                    storedUpdatedAtMillis = storedEntity?.updatedAtMillis,
                    activeExportRecipe = exportedRecipe,
                    activeExportCreatedAtMillis = activeExport?.createdAtMillis,
                ) ?: initialRecipe)
                    .normalizedForEditor(
                        source.durationMillis,
                        supportsMain10,
                        hdrCapabilities.hlg,
                        hdrCapabilities.hdr10,
                    )
                val pendingExportRecipe = if (restoring != null) restoring.pendingExportRecipe?.let(VideoEditorRestoreSnapshot::decodeRecipeExact)
                    else exportedRecipe?.normalizedForEditor(
                        source.durationMillis,
                        supportsMain10,
                        hdrCapabilities.hlg,
                        hdrCapabilities.hdr10,
                    )
                val lutRepository = lutRepository(active)
                val requestedCustomLutId = loadedRecipe.colorGrade.lut.customId
                val customLut = requestedCustomLutId?.let { customId ->
                    runCatching { lutRepository.load(customId) }.getOrNull()
                }
                val customLutUnavailable = requestedCustomLutId != null && customLut == null
                if (libraryRestoring != null) {
                    if (customLutUnavailable) return@launch
                    val musicAvailable = withContext(Dispatchers.IO) {
                        loadedRecipe.musicUri?.let { uri -> runCatching {
                            getApplication<Application>().contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
                        }.getOrDefault(false) } ?: true
                    }
                    if (!musicAvailable) return@launch
                }
                val recipe = if (customLutUnavailable && externalRestoring == null) {
                    loadedRecipe.copy(colorGrade = loadedRecipe.colorGrade.copy(lut = LutReference()))
                } else {
                    loadedRecipe
                }
                val baselineRecipe = restoring?.let { VideoEditorRestoreSnapshot.decodeRecipeExact(it.baselineRecipe) } ?: when {
                    activeExport != null -> initialRecipe
                    stored == null -> recipe
                    else -> VideoEditRecipe()
                }
                val session = VideoEditorSession(
                    id = sessionId,
                    recoverySource = recoverySource,
                    recovered = restoring != null,
                    externalRecoverySource = externalProof,
                    externalAccessBlocked = externalRestoring != null,
                    source = source,
                    baselineRecipe = baselineRecipe,
                    recipe = recipe,
                    pendingExportRecipe = pendingExportRecipe,
                    exportJobId = restoring?.exportJobId ?: activeExport?.id,
                    content = VideoEditorContentState(
                        currentMillis = restoring?.positionMillis ?: recipe.startMillis,
                        selectedAnnotationId = restoring?.selectedAnnotationId,
                        selectedSlowMotionSegmentId = restoring?.selectedSlowMotionSegmentId,
                        slowMotionMarkInMillis = restoring?.slowMotionMarkInMillis,
                        annotationTrackingCorrectionMillis = restoring?.annotationTrackingCorrectionMillis,
                        durationMillis = source.durationMillis,
                        trimStartMillis = recipe.startMillis,
                        trimEndMillis = recipe.endMillis ?: source.durationMillis,
                        speed = recipe.speed,
                        interpolateSlowMotion = recipe.interpolateSlowMotion,
                        originalAudioVolume = recipe.originalAudioVolume,
                        selectedMusicName = recipe.musicUri?.let { uri -> musicDisplayName(uri) ?: uri.lastPathSegment },
                        selectedMusicUri = recipe.musicUri,
                        musicVolume = recipe.musicVolume,
                        colorGrade = recipe.colorGrade,
                        customLuts = lutRepository.summaries(),
                        activeCustomLut = customLut,
                        outputQuality = recipe.outputQuality,
                        dynamicRange = recipe.dynamicRange,
                        geometry = recipe.geometry,
                        isHevcMain10Available = supportsMain10,
                        isHlgExportAvailable = hdrCapabilities.hlg,
                        isHdr10ExportAvailable = hdrCapabilities.hdr10,
                        slowMotionSegments = recipe.slowMotionSegments,
                        annotations = recipe.annotations,
                        output = recipe.output,
                        isDirty = recipe != (pendingExportRecipe ?: baselineRecipe),
                        statusMessage = if (customLutUnavailable) {
                            getApplication<Application>().getString(
                                com.librestatic.lightforge.feature.videoeditor.R.string.video_editor_lut_unavailable,
                            )
                        } else null,
                        logDetectionMessage = if (restoring == null && detection.confidence >= 0.8f) {
                            getApplication<Application>().getString(
                                com.librestatic.lightforge.feature.videoeditor.R.string.video_editor_detected_profile,
                                getApplication<Application>().getString(detection.profile.labelResource()),
                            )
                        } else null,
                    ),
                )
                if (generation == videoEditorOpenGeneration && runtime.value === active && permission == access.value) {
                    restoring?.undoAnnotations?.forEach { videoAnnotationUndo.addLast(VideoEditorRestoreSnapshot.decodeAnnotationsExact(it)) }
                    restoring?.redoAnnotations?.forEach { videoAnnotationRedo.addLast(VideoEditorRestoreSnapshot.decodeAnnotationsExact(it)) }
                    videoEditHistory.seedAnnotationOrder(videoAnnotationUndo.size, videoAnnotationRedo.size)
                    mutableVideoEditor.value = session.withVideoExportState(videoExportStore.jobs.value)
                    canUseExternalVideoSource(requireNotNull(mutableVideoEditor.value))
                    captureVideoEditorRecovery()
                    loadVideoOutputSource(sessionId, source.uri)
                } else if (notify && generation == videoEditorOpenGeneration) {
                    refuseVideoEditor(generation, listed, "the library or its access changed while opening", canRetry = true)
                }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) {
                Log.w(EditorOpeningTag, "Video editor did not open (restoring=${restoring != null})", failure)
                // Preserve a source-bound unavailable draft and Back; never substitute a default recipe.
                if (notify) refuseVideoEditor(generation, listed, failure.javaClass.simpleName, canRetry = true)
            } finally {
                if (generation == videoEditorOpenGeneration) {
                    mutableVideoEditorOpening.value = false
                }
            }
        }
    }

    /** The video whose length the last try could not get: trying once more is enough. */
    private var videoWithoutLength: MediaKey? = null

    /** Null when the file could not be read, 0 when it was and says no length. */
    private fun videoDurationMillis(
        media: TimelineMedia,
        actual: com.librestatic.lightforge.core.mediastore.MediaStoreRecord,
    ): Long? = actual.durationMillis.takeIf { it > 0 } ?: runCatching {
        // A recording can be listed before MediaStore knows how long it is; the file itself already says.
        val retriever = android.media.MediaMetadataRetriever()
        try {
            retriever.setDataSource(getApplication<Application>(), mediaUri(media))
            retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0
        } finally {
            retriever.release()
        }
    }.onFailure { Log.w(EditorOpeningTag, "Could not read the video's length", it) }.getOrNull()

    /** Whether the system no longer has this file. A read that fails says nothing, so it is not "gone". */
    private fun isGone(key: MediaKey): Boolean = runCatching {
        com.librestatic.lightforge.core.mediastore.MediaStoreReader(getApplication<Application>().contentResolver)
            .readOne(key) == null
    }.getOrDefault(false)

    private fun videoAsItIsNow(listed: TimelineMedia): VideoToEdit {
        val actual = com.librestatic.lightforge.core.mediastore.MediaStoreReader(getApplication<Application>().contentResolver)
            .readOne(listed.key)
        val decision = videoToEdit(
            listed,
            actual,
            actual?.let { videoDurationMillis(listed, it) },
            lengthFailedBefore = videoWithoutLength == listed.key,
        )
        videoWithoutLength = listed.key.takeIf { (decision as? VideoToEdit.Refused)?.noLength == true }
        return decision
    }

    private fun refuseVideoEditor(
        generation: Long,
        listed: TimelineMedia?,
        reason: String,
        canRetry: Boolean,
        noLength: Boolean = false,
    ) {
        if (generation != videoEditorOpenGeneration) return
        Log.w(EditorOpeningTag, "Video editor refused: $reason")
        videoEditorSnapshot = null
        mutableVideoEditorSessionId.value = null
        mutableVideoEditorOpening.value = false
        saveCreationState()
        editorRefusalChannel.trySend(EditorRefused(video = true, retry = listed?.takeIf { canRetry }, noLength = noLength))
    }

    fun setVideoTrim(startMillis: Long, endMillis: Long) {
        val session = mutableVideoEditor.value ?: return
        val duration = session.content.durationMillis.coerceAtLeast(1)
        val start = startMillis.coerceIn(0, duration - 1)
        val end = endMillis.coerceIn(start + 1, duration)
        if (start == session.recipe.startMillis &&
            end == (session.recipe.endMillis ?: duration)
        ) return
        videoAnnotationTrackingEpoch.cancel()
        videoAnnotationTrackingJob?.cancel()
        val recipe = session.recipe.withTrimRange(start, end).let { trimmed ->
            if (end == duration) trimmed.copy(endMillis = null) else trimmed
        }
        val adjustedSegments = recipe.slowMotionSegments
        val adjustedAnnotations = recipe.annotations
        mutableVideoEditor.value = session.copy(
            recipe = recipe,
            content = session.content.copy(
                currentMillis = session.content.currentMillis.takeIf { it in start until end } ?: start,
                isDirty = session.isDirty(recipe),
                trimStartMillis = start,
                trimEndMillis = end,
                slowMotionSegments = adjustedSegments,
                annotations = adjustedAnnotations,
                slowMotionMarkInMillis = session.content.slowMotionMarkInMillis
                    ?.takeIf { it in start until end },
                selectedAnnotationId = session.content.selectedAnnotationId
                    ?.takeIf { id -> adjustedAnnotations.any { it.id == id } },
                selectedSlowMotionSegmentId = session.content.selectedSlowMotionSegmentId
                    ?.takeIf { id -> adjustedSegments.any { it.id == id } },
                annotationTrackingProgress = null,
                annotationTrackingCorrectionMillis = session.content.annotationTrackingCorrectionMillis
                    ?.takeIf { it in start until end },
            ),
        )
        persistVideoRecipe(recipe)
    }

    fun setVideoSpeed(speed: Float) {
        val session = mutableVideoEditor.value ?: return
        val safeSpeed = speed.coerceIn(0.25f, 4f)
        val recipe = session.recipe.copy(speed = safeSpeed)
        mutableVideoEditor.value = session.copy(
            recipe = recipe,
            content = session.content.copy(speed = safeSpeed, isDirty = session.isDirty(recipe)),
        )
        persistVideoRecipe(recipe)
    }

    fun setVideoSlowMotionInterpolation(enabled: Boolean) {
        val session = mutableVideoEditor.value ?: return
        val recipe = session.recipe.copy(interpolateSlowMotion = enabled)
        mutableVideoEditor.value = session.copy(
            recipe = recipe,
            content = session.content.copy(interpolateSlowMotion = enabled, isDirty = session.isDirty(recipe)),
        )
        persistVideoRecipe(recipe)
    }

    fun markVideoSlowMotionIn(positionMillis: Long) {
        val session = mutableVideoEditor.value ?: return
        val position = positionMillis.coerceIn(
            session.content.trimStartMillis,
            (session.content.trimEndMillis - 1).coerceAtLeast(session.content.trimStartMillis),
        )
        mutableVideoEditor.value = session.copy(
            content = session.content.copy(slowMotionMarkInMillis = position, statusMessage = null),
        )
        captureVideoEditorRecovery()
    }

    fun markVideoSlowMotionOut(positionMillis: Long) {
        val session = mutableVideoEditor.value ?: return
        val start = session.content.slowMotionMarkInMillis ?: return
        val end = positionMillis.coerceAtMost(session.content.trimEndMillis)
        if (end <= start) {
            mutableVideoEditor.value = session.copy(content = session.content.copy(
                statusMessage = getApplication<Application>().getString(
                    com.librestatic.lightforge.feature.videoeditor.R.string.video_editor_slow_invalid_range,
                ),
            ))
            return
        }
        val candidate = SlowMotionSegment(startMillis = start, endMillis = end)
        if (session.recipe.slowMotionSegments.any { it.startMillis < end && start < it.endMillis }) {
            mutableVideoEditor.value = session.copy(content = session.content.copy(
                statusMessage = getApplication<Application>().getString(
                    com.librestatic.lightforge.feature.videoeditor.R.string.video_editor_slow_overlap,
                ),
            ))
            return
        }
        val segments = (session.recipe.slowMotionSegments + candidate).sortedBy(SlowMotionSegment::startMillis)
        val recipe = session.recipe.copy(slowMotionSegments = segments)
        mutableVideoEditor.value = session.copy(
            recipe = recipe,
            content = session.content.copy(
                isDirty = session.isDirty(recipe),
                slowMotionSegments = segments,
                selectedSlowMotionSegmentId = candidate.id,
                slowMotionMarkInMillis = null,
                statusMessage = null,
            ),
        )
        persistVideoRecipe(recipe)
    }

    fun selectVideoSlowMotionSegment(id: String) {
        val session = mutableVideoEditor.value ?: return
        if (session.recipe.slowMotionSegments.none { it.id == id }) return
        mutableVideoEditor.value = session.copy(
            content = session.content.copy(selectedSlowMotionSegmentId = id),
        )
        captureVideoEditorRecovery()
    }

    fun updateVideoSlowMotionSegment(segment: SlowMotionSegment) {
        val session = mutableVideoEditor.value ?: return
        val trimEnd = session.recipe.endMillis ?: session.content.durationMillis
        if (session.recipe.slowMotionSegments.none { it.id == segment.id } ||
            segment.startMillis < session.recipe.startMillis || segment.endMillis > trimEnd
        ) return
        val replacement = session.recipe.slowMotionSegments.map {
            if (it.id == segment.id) segment else it
        }.sortedBy(SlowMotionSegment::startMillis)
        if (replacement == session.recipe.slowMotionSegments ||
            replacement.zipWithNext().any { (left, right) -> left.endMillis > right.startMillis }
        ) return
        val recipe = session.recipe.copy(slowMotionSegments = replacement)
        mutableVideoEditor.value = session.copy(
            recipe = recipe,
            content = session.content.copy(slowMotionSegments = replacement, statusMessage = null, isDirty = session.isDirty(recipe)),
        )
        persistVideoRecipe(recipe)
    }

    fun deleteVideoSlowMotionSegment(id: String) {
        val session = mutableVideoEditor.value ?: return
        val segments = session.recipe.slowMotionSegments.filterNot { it.id == id }
        if (segments.size == session.recipe.slowMotionSegments.size) return
        val recipe = session.recipe.copy(slowMotionSegments = segments)
        mutableVideoEditor.value = session.copy(
            recipe = recipe,
            content = session.content.copy(
                slowMotionSegments = segments,
                isDirty = session.isDirty(recipe),
                selectedSlowMotionSegmentId = null,
                statusMessage = null,
            ),
        )
        persistVideoRecipe(recipe)
    }

    fun cancelVideoExport() {
        cancelVideoEditorExport()
    }

    fun cancelQuickSlowMotionSave() {
        slowMotionSaveJob?.cancel(QuickSaveCancelled())
    }

    fun saveQuickSlowMotionClip(media: TimelineMedia, startMillis: Long, endMillis: Long) {
        if (media.kind != MediaKind.Video) return
        saveQuickSlowMotionClip(mediaUri(media), media.durationMillis, startMillis, endMillis)
    }

    fun saveQuickSlowMotionClip(media: ExternalMedia, startMillis: Long, endMillis: Long) {
        if (media.kind != MediaKind.Video || !media.available) return
        saveQuickSlowMotionClip(media.uri, media.durationMillis, startMillis, endMillis)
    }

    /** Of a video of a server, from its complete file at [input]: making a clip takes longer than a connection may last. */
    fun saveServerSlowMotionClip(input: Uri, durationMillis: Long, startMillis: Long, endMillis: Long) =
        saveQuickSlowMotionClip(input, durationMillis, startMillis, endMillis)

    /** [durationMillis] may be 0 for external providers that do not report it; then only the start is clamped. */
    private fun saveQuickSlowMotionClip(input: Uri, durationMillis: Long, startMillis: Long, endMillis: Long) {
        val safeStart = if (durationMillis > 0L) {
            startMillis.coerceIn(0L, durationMillis - 1L)
        } else {
            startMillis.coerceAtLeast(0L)
        }
        val safeEnd = if (durationMillis > 0L) endMillis.coerceAtMost(durationMillis) else endMillis
        if (safeEnd <= safeStart || slowMotionSaveJob?.isActive == true) return
        slowMotionSaveJob = viewModelScope.launch {
            val segment = SlowMotionSegment(startMillis = safeStart, endMillis = safeEnd, speed = 0.25f)
            val clip = newVideoExportJob(
                input,
                VideoEditRecipe(startMillis = safeStart, endMillis = safeEnd, slowMotionSegments = listOf(segment)),
                VideoExportMaker.SlowMotionName,
            )
            val noteId = nextPendingEditorSaveId.getAndIncrement()
            val key = PendingWorkKind.Video.key(clip.id)
            quickVideoSaveKey = key
            mutableQuickSlowMotionSave.value = mutableQuickSlowMotionSave.value.copy(progress = 0f)
            suspend fun forget() = withContext(kotlinx.coroutines.NonCancellable) {
                quickVideoSaves.remove(noteId)
                pendingWork.forget(key)
            }
            try {
                quickVideoSaves.add(noteId, clip)
                pendingWork.run(key) {
                    videoExportMaker.make(clip, onProgress = { progress ->
                        progress.fraction?.let { fraction ->
                            mutableQuickSlowMotionSave.value = mutableQuickSlowMotionSave.value.copy(progress = fraction)
                        }
                    })
                    forget()
                }
                mutableQuickSlowMotionSave.value = QuickSlowMotionSaveState(
                    completionGeneration = mutableQuickSlowMotionSave.value.completionGeneration + 1,
                )
                refreshLibrary()
            } catch (cancelled: CancellationException) {
                mutableQuickSlowMotionSave.value = mutableQuickSlowMotionSave.value.copy(progress = null)
                // Closing the screen is not the person's wish: the next launch goes on with it.
                if (cancelled is QuickSaveCancelled) {
                    videoExportMaker.deleteHidden(clip)
                    forget()
                }
                throw cancelled
            } catch (failure: Throwable) {
                android.util.Log.e("LightforgeSlowMotion", "Quick slow-motion export failed", failure)
                mutableQuickSlowMotionSave.value = mutableQuickSlowMotionSave.value.copy(progress = null)
                // It waits with the other videos that could not be made.
                val stopped = stoppedWork(key, PendingWorkKind.Video, failure)
                videoExportStore.addFailed(clip, workFailureText(getApplication(), stopped))
                quickVideoSaves.remove(noteId)
                pendingWork.stop(stopped)
            } finally {
                quickVideoSaveKey = null
            }
        }
    }

    private class QuickSaveCancelled : CancellationException("The person cancelled the clip")

    fun setVideoOriginalVolume(volume: Float) {
        val session = mutableVideoEditor.value ?: return
        val safeVolume = volume.coerceIn(0f, 1f)
        val recipe = session.recipe.copy(originalAudioVolume = safeVolume)
        mutableVideoEditor.value = session.copy(
            recipe = recipe,
            content = session.content.copy(originalAudioVolume = safeVolume, isDirty = session.isDirty(recipe)),
        )
        persistVideoRecipe(recipe)
    }

    /** Human-readable file name of a picked track; document ids such as `audio:42` are not shown to the user. */
    private fun musicDisplayName(uri: Uri): String? = runCatching {
        getApplication<Application>().contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null }
    }.getOrNull()?.takeIf { it.isNotBlank() }

    fun setVideoMusic(uri: Uri, displayName: String) {
        val session = mutableVideoEditor.value ?: return
        val recipe = session.recipe.copy(musicUri = uri)
        mutableVideoEditor.value = session.copy(
            recipe = recipe,
            content = session.content.copy(
                selectedMusicName = musicDisplayName(uri) ?: displayName,
                selectedMusicUri = uri,
                isDirty = session.isDirty(recipe),
            ),
        )
        persistVideoRecipe(recipe)
    }

    fun removeVideoMusic() {
        val session = mutableVideoEditor.value ?: return
        val recipe = session.recipe.copy(musicUri = null)
        mutableVideoEditor.value = session.copy(
            recipe = recipe,
            content = session.content.copy(
                selectedMusicName = null,
                selectedMusicUri = null,
                isDirty = session.isDirty(recipe),
            ),
        )
        persistVideoRecipe(recipe)
    }

    fun setVideoMusicVolume(volume: Float) {
        val session = mutableVideoEditor.value ?: return
        val recipe = session.recipe.copy(musicVolume = volume.coerceIn(0f, 1f))
        mutableVideoEditor.value = session.copy(
            recipe = recipe,
            content = session.content.copy(
                musicVolume = recipe.musicVolume,
                isDirty = session.isDirty(recipe),
            ),
        )
        persistVideoRecipe(recipe)
    }

    fun setVideoColorGrade(grade: VideoColorGrade) {
        val session = mutableVideoEditor.value ?: return
        val recipe = session.recipe.copy(colorGrade = grade)
        val customId = grade.lut.customId
        // Slider drags land here many times per second. The parsed LUT only depends on its id, so
        // keep it instead of re-reading the file per tick: parallel parses ran the app out of
        // memory, and the preview could not grade while the LUT was missing.
        val keptLut = session.content.activeCustomLut
            ?.takeIf { customId != null && customId == session.recipe.colorGrade.lut.customId }
        mutableVideoEditor.value = session.copy(
            recipe = recipe,
            content = session.content.copy(
                colorGrade = grade,
                activeCustomLut = keptLut,
                statusMessage = null,
                isDirty = session.isDirty(recipe),
            ),
        )
        persistVideoRecipe(recipe)
        if (customId == null || keptLut != null) {
            videoLutLoadJob?.cancel()
            videoLutLoadJob = null
            return
        }
        if (videoLutLoadJob?.isActive == true && videoLutLoadId == customId) return
        videoLutLoadJob?.cancel()
        videoLutLoadId = customId
        videoLutLoadJob = viewModelScope.launch {
            val active = runtime.value ?: return@launch
            val lut = try {
                lutRepository(active).load(customId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            }
            val current = mutableVideoEditor.value
            if (current?.recipe?.colorGrade?.lut?.customId == customId) {
                if (lut != null) {
                    mutableVideoEditor.value = current.copy(
                        content = current.content.copy(activeCustomLut = lut),
                    )
                } else {
                    val safeGrade = current.recipe.colorGrade.copy(lut = LutReference())
                    val safeRecipe = current.recipe.copy(colorGrade = safeGrade)
                    mutableVideoEditor.value = current.copy(
                        recipe = safeRecipe,
                        content = current.content.copy(
                            colorGrade = safeGrade,
                            activeCustomLut = null,
                            customLuts = current.content.customLuts.filterNot { it.id == customId },
                            statusMessage = getApplication<Application>().getString(
                                com.librestatic.lightforge.feature.videoeditor.R.string.video_editor_lut_unavailable,
                            ),
                            isDirty = current.isDirty(safeRecipe),
                        ),
                    )
                    persistVideoRecipe(safeRecipe)
                }
            }
        }
    }

    fun setVideoOutputQuality(quality: VideoOutputQuality) {
        val session = mutableVideoEditor.value ?: return
        if (quality == VideoOutputQuality.HevcMain10 && !session.content.isHevcMain10Available) return
        val recipe = session.recipe.copy(
            outputQuality = quality,
            dynamicRange = if (quality == VideoOutputQuality.H264Compatible) {
                VideoDynamicRange.SdrRec709
            } else session.recipe.dynamicRange,
        )
        mutableVideoEditor.value = session.copy(
            recipe = recipe,
            content = session.content.copy(
                outputQuality = quality,
                dynamicRange = recipe.dynamicRange,
                isDirty = session.isDirty(recipe),
            ),
        )
        persistVideoRecipe(recipe)
    }

    fun setVideoDynamicRange(dynamicRange: VideoDynamicRange) {
        val session = mutableVideoEditor.value ?: return
        val supported = when (dynamicRange) {
            VideoDynamicRange.SdrRec709 -> true
            VideoDynamicRange.HdrHlg -> session.content.isHlgExportAvailable
            VideoDynamicRange.Hdr10Pq -> session.content.isHdr10ExportAvailable
        }
        if (!supported) return
        val outputQuality = if (dynamicRange == VideoDynamicRange.SdrRec709) {
            session.recipe.outputQuality
        } else VideoOutputQuality.HevcMain10
        val recipe = session.recipe.copy(dynamicRange = dynamicRange, outputQuality = outputQuality)
        mutableVideoEditor.value = session.copy(
            recipe = recipe,
            content = session.content.copy(
                dynamicRange = dynamicRange,
                outputQuality = outputQuality,
                isDirty = session.isDirty(recipe),
            ),
        )
        persistVideoRecipe(recipe)
    }

    /**
     * Probes the source and the device encoders for the Output tool once the editor is showing:
     * the summary, estimate and codec choice fill in when ready, without delaying the editor.
     */
    private fun loadVideoOutputSource(sessionId: String, uri: Uri) {
        viewModelScope.launch {
            val encoders = withContext(Dispatchers.Default) { VideoOutputCapabilities.encoders() }
            val info = VideoSourceInfoReader.read(getApplication(), uri)
            val session = mutableVideoEditor.value?.takeIf { it.id == sessionId } ?: return@launch
            mutableVideoEditor.value = session.copy(
                content = session.content.copy(
                    outputSource = info,
                    outputEncoders = encoders,
                    supportedOutputCodecs = com.librestatic.lightforge.core.editing.video.VideoOutputCodec.entries
                        .filter(encoders::supports).toSet(),
                ),
            )
        }
    }

    fun setVideoOutputSettings(settings: com.librestatic.lightforge.core.editing.video.VideoOutputSettings) {
        val session = mutableVideoEditor.value ?: return
        val codecs = session.content.supportedOutputCodecs
        if (codecs != null && settings.codec != com.librestatic.lightforge.core.editing.video.VideoOutputCodec.Auto &&
            settings.codec !in codecs
        ) return
        if (settings == session.recipe.output) return
        val recipe = session.recipe.copy(output = settings)
        mutableVideoEditor.value = session.copy(
            recipe = recipe,
            content = session.content.copy(output = settings, isDirty = session.isDirty(recipe)),
        )
        persistVideoRecipe(recipe)
    }

    fun setVideoGeometry(geometry: VideoGeometry) {
        val session = mutableVideoEditor.value ?: return
        val recipe = session.recipe.copy(geometry = geometry)
        mutableVideoEditor.value = session.copy(
            recipe = recipe,
            content = session.content.copy(
                geometry = geometry,
                isDirty = session.isDirty(recipe),
            ),
        )
        persistVideoRecipe(recipe)
    }

    fun addVideoAnnotation(layer: VideoAnnotationLayer) {
        val session = mutableVideoEditor.value ?: return
        if (layer.startMillis < session.recipe.startMillis ||
            layer.endMillis > (session.recipe.endMillis ?: session.content.durationMillis)
        ) return
        commitVideoAnnotations(session.recipe.annotations + layer, layer.id)
    }

    fun updateVideoAnnotation(layer: VideoAnnotationLayer) {
        val session = mutableVideoEditor.value ?: return
        if (session.recipe.annotations.none { it.id == layer.id } ||
            layer.startMillis < session.recipe.startMillis ||
            layer.endMillis > (session.recipe.endMillis ?: session.content.durationMillis)
        ) return
        commitVideoAnnotations(session.recipe.annotations.map { if (it.id == layer.id) layer else it }, layer.id, coalesceId = layer.id)
    }

    fun eraseVideoAnnotations(points: List<AnnotationPoint>, timeMillis: Long) {
        if (points.isEmpty()) return
        val session = mutableVideoEditor.value ?: return
        val updated = session.recipe.annotations.flatMap { layer ->
            if (timeMillis !in layer.startMillis until layer.endMillis) return@flatMap listOf(layer)
            if (layer.shape != AnnotationShape.Freehand) {
                val left = layer.points.minOf(AnnotationPoint::x) - AnnotationEraserRadius
                val right = layer.points.maxOf(AnnotationPoint::x) + AnnotationEraserRadius
                val top = layer.points.minOf(AnnotationPoint::y) - AnnotationEraserRadius
                val bottom = layer.points.maxOf(AnnotationPoint::y) + AnnotationEraserRadius
                if (points.any { it.x in left..right && it.y in top..bottom }) emptyList() else listOf(layer)
            } else {
                val groups = mutableListOf<MutableList<AnnotationPoint>>()
                layer.points.forEach { layerPoint ->
                    val erased = points.any { eraserPoint ->
                        val dx = layerPoint.x - eraserPoint.x
                        val dy = layerPoint.y - eraserPoint.y
                        dx * dx + dy * dy <= AnnotationEraserRadius * AnnotationEraserRadius
                    }
                    if (erased) {
                        if (groups.lastOrNull()?.isNotEmpty() == true) groups.add(mutableListOf())
                    } else {
                        if (groups.isEmpty()) groups.add(mutableListOf())
                        groups.last() += layerPoint
                    }
                }
                groups.filter { it.size >= 2 }.mapIndexed { index, segment ->
                    layer.copy(
                        id = if (index == 0) layer.id else java.util.UUID.randomUUID().toString(),
                        points = segment,
                    )
                }
            }
        }
        if (updated != session.recipe.annotations) commitVideoAnnotations(updated, null)
    }

    fun selectVideoAnnotation(id: String?) {
        val session = mutableVideoEditor.value ?: return
        if (id != null && session.recipe.annotations.none { it.id == id }) return
        mutableVideoEditor.value = session.copy(content = session.content.copy(selectedAnnotationId = id))
        captureVideoEditorRecovery()
    }

    fun deleteVideoAnnotation(id: String) {
        val session = mutableVideoEditor.value ?: return
        val updated = session.recipe.annotations.filterNot { it.id == id }
        if (updated.size == session.recipe.annotations.size) return
        commitVideoAnnotations(updated, null)
    }

    fun moveVideoAnnotation(id: String, delta: Int) {
        val session = mutableVideoEditor.value ?: return
        val index = session.recipe.annotations.indexOfFirst { it.id == id }
        if (index < 0) return
        val target = (index + delta).coerceIn(0, session.recipe.annotations.lastIndex)
        if (target == index) return
        val updated = session.recipe.annotations.toMutableList()
        val layer = updated.removeAt(index)
        updated.add(target, layer)
        commitVideoAnnotations(updated, id)
    }

    fun clearVideoAnnotations() {
        if (mutableVideoEditor.value?.recipe?.annotations.isNullOrEmpty()) return
        commitVideoAnnotations(emptyList(), null)
    }

    /** Undoes the newest edit of any kind; the name predates the global history and callers still bind to it. */
    fun undoVideoAnnotation() = undoVideoEdit()

    fun redoVideoAnnotation() = redoVideoEdit()

    fun undoVideoEdit() {
        val session = mutableVideoEditor.value ?: return
        when (val step = videoEditHistory.undo(VideoEditHistory.Snapshot(session.recipe, session.content))) {
            is VideoEditHistory.Step.Restore -> applyVideoHistorySnapshot(step.snapshot)
            VideoEditHistory.Step.Annotation -> {
                videoAnnotationCoalesce = null
                val previous = videoAnnotationUndo.removeLastOrNull() ?: return
                pushBounded(videoAnnotationRedo, session.recipe.annotations)
                applyVideoAnnotations(previous, null)
            }
            null -> Unit
        }
    }

    fun redoVideoEdit() {
        val session = mutableVideoEditor.value ?: return
        when (val step = videoEditHistory.redo(VideoEditHistory.Snapshot(session.recipe, session.content))) {
            is VideoEditHistory.Step.Restore -> applyVideoHistorySnapshot(step.snapshot)
            VideoEditHistory.Step.Annotation -> {
                videoAnnotationCoalesce = null
                val next = videoAnnotationRedo.removeLastOrNull() ?: return
                pushBounded(videoAnnotationUndo, session.recipe.annotations)
                applyVideoAnnotations(next, null)
            }
            null -> Unit
        }
    }

    private fun applyVideoHistorySnapshot(snapshot: VideoEditHistory.Snapshot) {
        val session = mutableVideoEditor.value ?: return
        videoAnnotationTrackingEpoch.cancel()
        videoAnnotationTrackingJob?.cancel()
        if (snapshot.recipe != session.recipe) videoHistoryApplying = snapshot.recipe
        val content = with(VideoEditHistory) { session.content.withRecipeFieldsFrom(snapshot.content) }
        mutableVideoEditor.value = session.copy(
            recipe = snapshot.recipe,
            content = content.copy(isDirty = session.isDirty(snapshot.recipe)),
        )
        persistVideoRecipe(snapshot.recipe)
    }

    /**
     * Turns a recipe change into a history step. Drawing edits are recorded where they are
     * committed (they keep their own layer stacks), so they are ignored here; changes we applied
     * ourselves through undo/redo are skipped.
     */
    private fun trackVideoHistory(old: VideoEditorSession?, new: VideoEditorSession?) {
        if (new == null) return
        if (old != null && old.id == new.id && old.recipe != new.recipe) {
            val applying = videoHistoryApplying
            if (applying != null && applying == new.recipe) {
                videoHistoryApplying = null
            } else if (old.recipe.copy(annotations = emptyList()) != new.recipe.copy(annotations = emptyList())) {
                videoAnnotationCoalesce = null
                videoEditHistory.recordRecipeChange(
                    VideoEditHistory.Snapshot(old.recipe, old.content),
                    VideoEditHistory.changeKey(old.recipe, new.recipe),
                    SystemClock.elapsedRealtime(),
                )
                videoAnnotationRedo.clear()
            }
        }
        val canUndo = videoEditHistory.canUndo
        val canRedo = videoEditHistory.canRedo
        if (new.content.canUndo != canUndo || new.content.canRedo != canRedo) {
            mutableVideoEditor.value = new.copy(content = new.content.copy(canUndo = canUndo, canRedo = canRedo))
        }
    }

    fun addVideoAnnotationKeyframe(id: String, timeMillis: Long) {
        val session = mutableVideoEditor.value ?: return
        val layer = session.recipe.annotations.firstOrNull { it.id == id } ?: return
        val safeTime = timeMillis.coerceIn(layer.startMillis, layer.endMillis)
        val current = layer.transformAt(safeTime)
        val keyframes = (layer.keyframes.filterNot { it.timeMillis == safeTime } +
            VideoAnnotationKeyframe(safeTime, current)).sortedBy(VideoAnnotationKeyframe::timeMillis)
        updateVideoAnnotation(layer.copy(
            trackingMode = VideoAnnotationTrackingMode.Keyframes,
            keyframes = keyframes,
        ))
    }

    fun startVideoAnnotationTracking(id: String, seedTimeMillis: Long) =
        startVideoAnnotationTracking(id, seedTimeMillis, onTrackingProgress = {})

    /** Observer runs on the tracker IO thread, after real frame processing; it never supplies results. */
    internal fun startVideoAnnotationTracking(
        id: String,
        seedTimeMillis: Long,
        onTrackingProgress: (Float) -> Unit,
    ) {
        val session = mutableVideoEditor.value ?: return
        if (!canUseExternalVideoSource(session)) return
        val layer = session.recipe.annotations.firstOrNull { it.id == id } ?: return
        videoAnnotationTrackingEpoch.cancel()
        videoAnnotationTrackingJob?.cancel()
        mutableVideoEditor.value = session.copy(content = session.content.copy(
            annotationTrackingProgress = 0f,
            annotationTrackingCorrectionMillis = null,
            statusMessage = null,
        ))
        captureVideoEditorRecovery()
        val request = videoAnnotationTrackingEpoch.begin()
        fun isCurrent() = videoAnnotationTrackingEpoch.isCurrent(request) && mutableVideoEditor.value?.id == session.id
        fun canApplyTrackingResult(): Boolean {
            // A descriptor opened before READ revocation may still decode successfully. Recheck
            // ownership first, then current access immediately before any recipe/history mutation.
            if (!isCurrent()) return false
            val current = mutableVideoEditor.value ?: return false
            return canUseExternalVideoSource(current)
        }
        videoAnnotationTrackingJob = viewModelScope.launch {
            try {
                val trackedLayer = layer.copy(trackingMode = VideoAnnotationTrackingMode.Automatic)
                when (val result = VideoAnnotationTracker(getApplication<Application>()).track(
                    session.source.uri,
                    trackedLayer,
                    seedTimeMillis.coerceIn(layer.startMillis, layer.endMillis - 1),
                    onProgress = { progress ->
                        viewModelScope.launch {
                            if (isCurrent() && videoAnnotationTrackingJob?.isActive == true) mutableVideoEditor.value = mutableVideoEditor.value?.let { current ->
                                current.copy(content = current.content.copy(annotationTrackingProgress = progress))
                            }
                        }
                        onTrackingProgress(progress)
                    },
                )) {
                    is VideoAnnotationTrackingResult.Complete -> {
                        if (!canApplyTrackingResult()) return@launch
                        updateVideoAnnotation(trackedLayer.copy(keyframes = result.keyframes))
                        mutableVideoEditor.value = mutableVideoEditor.value?.let { current ->
                            current.copy(content = current.content.copy(annotationTrackingProgress = null))
                        }
                    }
                    is VideoAnnotationTrackingResult.NeedsCorrection -> {
                        if (!canApplyTrackingResult()) return@launch
                        updateVideoAnnotation(trackedLayer.copy(keyframes = result.completedKeyframes))
                        mutableVideoEditor.value = mutableVideoEditor.value?.let { current ->
                            current.copy(content = current.content.copy(
                                annotationTrackingProgress = null,
                                currentMillis = clampVideoPosition(result.timeMillis, current.content.trimStartMillis, current.content.trimEndMillis),
                                annotationTrackingCorrectionMillis = clampVideoPosition(result.timeMillis, current.content.trimStartMillis, current.content.trimEndMillis),
                                statusMessage = getApplication<Application>().getString(
                                    com.librestatic.lightforge.feature.videoeditor.R.string.video_editor_tracking_needs_correction,
                                ),
                            ))
                        }
                    }
                }
                captureVideoEditorRecovery()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                if (!canApplyTrackingResult()) return@launch
                mutableVideoEditor.value = mutableVideoEditor.value?.let { current ->
                    current.copy(content = current.content.copy(
                        annotationTrackingProgress = null,
                        statusMessage = getApplication<Application>().getString(
                            com.librestatic.lightforge.feature.videoeditor.R.string.video_editor_tracking_failed,
                        ),
                    ))
                }
            }
        }
    }

    fun cancelVideoAnnotationTracking() {
        videoAnnotationTrackingEpoch.cancel()
        videoAnnotationTrackingJob?.cancel()
        mutableVideoEditor.value = mutableVideoEditor.value?.let { session ->
            session.copy(content = session.content.copy(annotationTrackingProgress = null))
        }
    }

    private fun commitVideoAnnotations(
        updated: List<VideoAnnotationLayer>,
        selectedId: String?,
        coalesceId: String? = null,
    ) {
        val session = mutableVideoEditor.value ?: return
        if (updated == session.recipe.annotations) return
        val now = SystemClock.elapsedRealtime()
        val previous = videoAnnotationCoalesce
        val coalesce = coalesceId != null && previous != null && previous.first == coalesceId &&
            now - previous.second <= VIDEO_ANNOTATION_COALESCE_MILLIS && videoAnnotationUndo.isNotEmpty()
        videoAnnotationCoalesce = coalesceId?.let { it to now }
        if (!coalesce) {
            pushBounded(videoAnnotationUndo, session.recipe.annotations)
            videoAnnotationRedo.clear()
            videoEditHistory.recordAnnotationChange()
        }
        applyVideoAnnotations(updated, selectedId)
    }

    private fun applyVideoAnnotations(updated: List<VideoAnnotationLayer>, selectedId: String?) {
        val session = mutableVideoEditor.value ?: return
        val trimEnd = session.recipe.endMillis ?: session.content.durationMillis
        if (updated.any { it.startMillis < session.recipe.startMillis || it.endMillis > trimEnd }) return
        val recipe = session.recipe.copy(annotations = updated)
        mutableVideoEditor.value = session.copy(
            recipe = recipe,
            content = session.content.copy(
                annotations = updated,
                selectedAnnotationId = selectedId,
                isDirty = session.isDirty(recipe),
            ),
        )
        persistVideoRecipe(recipe)
    }

    private fun pushBounded(
        stack: ArrayDeque<List<VideoAnnotationLayer>>,
        value: List<VideoAnnotationLayer>,
    ) {
        if (stack.size == 100) stack.removeFirst()
        stack.addLast(value)
    }

    fun importVideoLut(uri: Uri, displayName: String) {
        viewModelScope.launch {
            val active = runtime.value ?: return@launch
            try {
                val repository = lutRepository(active)
                val id = repository.import(uri, displayName)
                val summaries = repository.summaries()
                mutableVideoEditor.value = mutableVideoEditor.value?.let { session ->
                    session.copy(content = session.content.copy(
                        customLuts = summaries,
                        statusMessage = getApplication<Application>().getString(
                            com.librestatic.lightforge.feature.videoeditor.R.string.video_editor_lut_imported,
                        ),
                    ))
                }
                val session = mutableVideoEditor.value ?: return@launch
                setVideoColorGrade(session.recipe.colorGrade.copy(lut = com.librestatic.lightforge.core.editing.video.LutReference(customId = id)))
            } catch (failure: Throwable) {
                mutableVideoEditor.value = mutableVideoEditor.value?.let { session ->
                    session.copy(content = session.content.copy(statusMessage = failure.message ?:
                        getApplication<Application>().getString(
                            com.librestatic.lightforge.feature.videoeditor.R.string.video_editor_lut_import_failed,
                        )))
                }
            }
        }
    }

    private fun captureVideoEditorRecovery() {
        val session = mutableVideoEditor.value ?: return
        if (session.id != mutableVideoEditorSessionId.value) return
        val source = session.recoverySource
        externalVideoEditorSnapshot = session.externalRecoverySource?.let { externalSource -> runCatching {
            ExternalVideoEditorRestoreSnapshot.validatedCopy(ExternalVideoEditorRestoreSnapshot(
                id = session.id, source = externalSource, durationMillis = session.content.durationMillis,
                recipe = VideoEditorRestoreSnapshot.encodeRecipeExact(session.recipe),
                baselineRecipe = VideoEditorRestoreSnapshot.encodeRecipeExact(session.baselineRecipe),
                positionMillis = clampVideoPosition(session.content.currentMillis, session.content.trimStartMillis, session.content.trimEndMillis),
                pendingExportRecipe = session.pendingExportRecipe?.let(VideoEditorRestoreSnapshot::encodeRecipeExact),
                exportJobId = session.exportJobId, selectedAnnotationId = session.content.selectedAnnotationId,
                selectedSlowMotionSegmentId = session.content.selectedSlowMotionSegmentId,
                slowMotionMarkInMillis = session.content.slowMotionMarkInMillis,
                annotationTrackingCorrectionMillis = session.content.annotationTrackingCorrectionMillis,
                undoAnnotations = videoAnnotationUndo.map(VideoEditorRestoreSnapshot::encodeAnnotationsExact),
                redoAnnotations = videoAnnotationRedo.map(VideoEditorRestoreSnapshot::encodeAnnotationsExact),
            ))
        }.getOrNull() }
        videoEditorSnapshot = if (source == null) null else runCatching {
            VideoEditorRestoreSnapshot.validatedCopy(VideoEditorRestoreSnapshot(
                id = session.id, source = source, durationMillis = session.content.durationMillis,
                recipe = VideoEditorRestoreSnapshot.encodeRecipeExact(session.recipe),
                baselineRecipe = VideoEditorRestoreSnapshot.encodeRecipeExact(session.baselineRecipe),
                positionMillis = clampVideoPosition(session.content.currentMillis, session.content.trimStartMillis, session.content.trimEndMillis),
                pendingExportRecipe = session.pendingExportRecipe?.let(VideoEditorRestoreSnapshot::encodeRecipeExact),
                exportJobId = session.exportJobId,
                selectedAnnotationId = session.content.selectedAnnotationId,
                selectedSlowMotionSegmentId = session.content.selectedSlowMotionSegmentId,
                slowMotionMarkInMillis = session.content.slowMotionMarkInMillis,
                annotationTrackingCorrectionMillis = session.content.annotationTrackingCorrectionMillis,
                undoAnnotations = videoAnnotationUndo.map(VideoEditorRestoreSnapshot::encodeAnnotationsExact),
                redoAnnotations = videoAnnotationRedo.map(VideoEditorRestoreSnapshot::encodeAnnotationsExact),
            ))
        }.getOrNull()
        saveCreationState()
    }

    /** The UI may checkpoint while an old controller is disposing. It cannot mutate another session. */
    fun checkpointVideoPosition(sessionId: String, positionMillis: Long) {
        if (mutableVideoEditor.value?.id != sessionId || mutableVideoEditorSessionId.value != sessionId) return
        seekVideo(positionMillis)
    }

    private fun restorePendingExternalVideoEditor() {
        val snapshot = pendingRestoredExternalVideoEditor ?: return
        val source = snapshot.source
        // Construct review state without opening the revoked original. Retry checks bytes before playback.
        openVideoEditor(EditorMediaSource(source.uriString, MediaKind.Video,
            mimeType = source.mimeType, displayName = source.displayName, width = source.width,
            height = source.height, durationMillis = source.durationMillis), restoring = snapshot)
    }

    private fun ExternalVideoSourceSnapshot.toExternalMedia() = ExternalMedia(
        uri = Uri.parse(uriString), mimeType = mimeType, kind = MediaKind.Video, editMode = true,
        available = false, displayName = displayName, sizeBytes = sizeBytes,
        width = width, height = height, durationMillis = durationMillis, metadataReady = true,
    )

    private fun restorePendingVideoEditor(active: GalleryRuntime) {
        val snapshot = pendingRestoredVideoEditor ?: return
        val media = mutableCurrentMedia.value
        if (runtime.value !== active || media == null || mutableViewerRestoreSnapshot.value != snapshot.source ||
            media.key != snapshot.source.key || media.kind != MediaKind.Video) {
            pendingRestoredVideoEditor = null
            mutableVideoEditorOpening.value = false
            saveCreationState()
            // A draft whose file is gone can never come back: leave it and say so instead of holding an empty page.
            if (runtime.value === active) {
                val generation = videoEditorOpenGeneration
                viewModelScope.launch {
                    if (withContext(Dispatchers.IO) { isGone(snapshot.source.key) }) {
                        refuseVideoEditor(generation, null, "the draft's file is gone", canRetry = false)
                    }
                }
            }
            return
        }
        openVideoEditor(EditorMediaSource(
            uriString = mediaUri(media).toString(), kind = media.kind, libraryMedia = media,
            displayName = media.displayName, width = media.width, height = media.height,
            durationMillis = media.durationMillis,
        ), restoring = snapshot)
    }

    private fun persistVideoRecipe(recipe: VideoEditRecipe) {
        captureVideoEditorRecovery()
        val session = mutableVideoEditor.value ?: return
        val media = session.source.libraryMedia ?: return
        videoRecipeJob?.cancel()
        videoRecipeJob = viewModelScope.launch {
            delay(100)
            val active = runtime.value ?: return@launch
            withContext(Dispatchers.IO) {
                active.database.colorEditDao().saveVideoRecipe(
                    VideoEditRecipeEntity(
                        media.key.volumeName,
                        media.key.mediaStoreId,
                        media.generationModified,
                        VideoEditRecipeCodec.encode(recipe),
                        System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    private fun lutRepository(active: GalleryRuntime) = LutRepository(
        getApplication<Application>().contentResolver,
        active.database.colorEditDao(),
        java.io.File(getApplication<Application>().filesDir, "luts"),
    )

    fun seekVideo(positionMillis: Long): Long {
        val session = mutableVideoEditor.value ?: return positionMillis
        val position = clampVideoPosition(
            positionMillis,
            session.content.trimStartMillis,
            session.content.trimEndMillis,
        )
        mutableVideoEditor.value = session.copy(content = session.content.copy(currentMillis = position, annotationTrackingCorrectionMillis = null))
        captureVideoEditorRecovery()
        return position
    }

    fun saveVideoEditorCopy() {
        val session = mutableVideoEditor.value ?: return
        if (session.content.isExporting || !canUseExternalVideoSource(session)) return
        val job = videoExportStore.enqueue(session.source.uri, session.recipe)
        mutableVideoEditor.value = session.copy(
            pendingExportRecipe = session.recipe,
            exportJobId = job.id,
            content = session.content.copy(
                isExporting = true,
                isDirty = false,
                exportProgress = 0f,
                exportPhase = job.phase,
                usedSoftwareCodec = false,
                statusMessage = getApplication<Application>().getString(R.string.video_export_queued),
            ))
        captureVideoEditorRecovery()
    }

    fun cancelVideoEditorExport() {
        val session = mutableVideoEditor.value ?: return
        val jobs = videoExportStore.jobs.value
        val tracked = session.exportJobId
            ?.let { id -> jobs.firstOrNull { it.id == id && it.isActive } }
        val active = tracked ?: activeVideoExportForInput(jobs, session.source.uri.toString())
        active?.let(videoExportStore::cancel)
    }

    fun cancelVideoExportJob(jobId: String) {
        videoExportStore.jobs.value
            .firstOrNull { it.id == jobId && it.isActive }
            ?.let(videoExportStore::cancel)
    }

    fun setUserHardwareWorkload(workload: UserHardwareWorkload?) {
        if (workload == userHardwareWorkload) return
        userHardwareLease?.let(UserHardwareWorkloadGate::release)
        userHardwareLease = null
        userHardwareWorkload = workload
        if (workload != null) {
            val lease = UserHardwareWorkloadGate.acquire(workload)
            userHardwareLease = lease
            if (lease.activatedGate) {
                mlScheduler.suspendForUserWork()
                SemanticAnalysisPriority.suspendForUserWork(getApplication())
            }
        } else if (!UserHardwareWorkloadGate.isActive()) {
            mlScheduler.resumeAfterUserWork()
            SemanticAnalysisPriority.resumeAfterUserWork(getApplication())
        }
    }

    fun closeVideoEditor() {
        externalVideoAccessJob?.cancel()
        pendingRestoredExternalVideoEditor = null
        externalVideoEditorSnapshot = null
        val session = mutableVideoEditor.value
        pendingRestoredVideoEditor = null
        videoEditorSnapshot = null
        mutableVideoEditorSessionId.value = null
        saveCreationState()
        videoEditorOpenGeneration++
        mutableVideoEditorOpening.value = false
        videoEditorJob?.cancel()
        val pendingRecipeWrite = videoRecipeJob
        videoRecipeJob = null
        pendingRecipeWrite?.cancel()
        videoAnnotationTrackingEpoch.cancel()
        videoAnnotationTrackingJob?.cancel()
        videoAnnotationUndo.clear()
        videoAnnotationRedo.clear()
        videoEditHistory.clear()
        val libraryMedia = session?.source?.libraryMedia
        if (libraryMedia != null) {
            val previousDiscard = videoRecipeDiscardJobs[libraryMedia.key]
            videoRecipeDiscardJobs[libraryMedia.key] = viewModelScope.launch {
                previousDiscard?.join()
                pendingRecipeWrite?.join()
                val active = runtime.value ?: return@launch
                withContext(Dispatchers.IO) {
                    active.database.colorEditDao().deleteVideoRecipes(
                        libraryMedia.key.volumeName,
                        libraryMedia.key.mediaStoreId,
                    )
                }
            }
        }
        mutableVideoEditor.value = null
    }

    /**
     * Ends a foreground save. The editor stays on screen, blocked and showing progress, until the library has
     * refreshed and the new copy is resolved; only then is it closed and the viewer opened on the copy in one step,
     * so there is no flash of the old screen and no late jump.
     */
    private suspend fun finishEditorCopy(copy: PublishedCopy, kind: MediaKind) {
        val photoSession = mutablePhotoEditor.value
        val videoSession = mutableVideoEditor.value
        val active = runtime.value
        val pendingPhotoRecipe = photoRecipeJob
        photoRecipeJob = null
        pendingPhotoRecipe?.cancel()
        pendingPhotoRecipe?.join()
        photoRecipeDiscardJobs.values.toList().joinAll()
        if (photoSession != null) restorePhotoRecipeEntry(photoSession)
        withContext(Dispatchers.IO) {
            videoSession?.source?.libraryMedia?.let { media -> active?.database?.colorEditDao()
                ?.deleteVideoRecipes(media.key.volumeName, media.key.mediaStoreId) }
        }
        photoExperimentalJob?.cancel()
        releasePhotoInpainting()
        val source = photoSession?.source?.libraryMedia?.takeIf { mutableExternalMedia.value?.editMode != true }
        val place = source?.let { editedCopyPlacement.placeFor(copy.uri, it) }
        val copyKey = MediaKey(MediaStore.getVolumeName(copy.uri), ContentUris.parseId(copy.uri))
        // Read while the library catches up, so the viewer opens on the copy and not on a loading screen.
        val picture = if (kind == MediaKind.Image && mutableExternalMedia.value?.editMode != true && active != null) {
            viewModelScope.async { readyViewerPhoto(active, copy.uri) }
        } else null
        val placed = source == null || place == null || editedCopyPlacement.move(copyKey, source, place)
        refreshLibrary()
        if (source != null && place != null && !placed) editedCopyPlacement.move(copyKey, source, place)
        val external = mutableExternalMedia.value
        val published = if (external?.editMode == true) null else publishedTimelineMedia(copy.uri, kind)
        val media = if (place != null) published?.copy(timelineSortMillis = place) else published
        val ready = picture?.await()
        if (media != null && active != null) {
            // The strip under the photo asks for this one.
            try { active.thumbnails.load(ThumbnailRequest(media.key, media.generationModified, 320, 320)) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { }
            if (ready != null) mutableAdjacentPhotoStates.update { it + (media.key to ready) }
        }
        releaseFinishedEditor(photoSession)
        saveCreationState()
        if (external != null) {
            if (external.editMode) {
                mutableExternalSaved.emit(copy.uri)
                return
            }
            mutableExternalMedia.value = null
            mutableExternalPhotoState.value = null
        }
        if (media != null) openMedia(media)
        mutableEditorCopyOpened.emit(Unit)
    }

    /** The photo as the viewer shows it, or null when it cannot be read; the viewer then says so itself. */
    private suspend fun readyViewerPhoto(active: GalleryRuntime, uri: Uri): PhotoLoadState.Ready? =
        PhotoViewerPipeline(active.decoder).load(uri, 1_440, 3_120).filterIsInstance<PhotoLoadState.Ready>().firstOrNull()

    /** Drops the editor state and frees its pictures, after the screen no longer needs them. */
    private fun releaseFinishedEditor(photoSession: PhotoEditorSession?) {
        mutablePhotoEditor.value = null
        mutableVideoEditor.value = null
        photoSession?.content?.preview?.recycle()
        photoSession?.content?.originalPreview
            ?.takeIf { it !== photoSession.content.preview }
            ?.recycle()
        photoSession?.content?.cropSourcePreview
            ?.takeIf { it !== photoSession.content.preview && it !== photoSession.content.originalPreview }
            ?.recycle()
        recycleExperimentalPreviews(photoSession?.content)
        externalVideoAccessJob?.cancel()
        pendingRestoredExternalVideoEditor = null
        externalVideoEditorSnapshot = null
        pendingRestoredVideoEditor = null
        videoEditorSnapshot = null
        mutableVideoEditorSessionId.value = null
    }

    private suspend fun publishedTimelineMedia(uri: Uri, kind: MediaKind): TimelineMedia? =
        withContext(Dispatchers.IO) {
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.GENERATION_MODIFIED,
                MediaStore.MediaColumns.DATE_TAKEN,
                MediaStore.MediaColumns.DATE_ADDED,
                MediaStore.MediaColumns.WIDTH,
                MediaStore.MediaColumns.HEIGHT,
                MediaStore.MediaColumns.DURATION,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED,
            )
            getApplication<Application>().contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@withContext null
                val dateAddedSeconds = cursor.getLong(3)
                TimelineMedia(
                    key = MediaKey(MediaStore.getVolumeName(uri), cursor.getLong(0)),
                    kind = kind,
                    generationModified = cursor.getLong(1),
                    timelineSortMillis = cursor.getLong(2).takeIf { it > 0 }
                        ?: com.librestatic.lightforge.core.database.undatedPlaceMillis(dateAddedSeconds, cursor.getLong(9)),
                    width = cursor.getInt(4),
                    height = cursor.getInt(5),
                    durationMillis = cursor.getLong(6),
                    displayName = cursor.getString(7),
                    sizeBytes = cursor.getLong(8),
                    dateModifiedSeconds = cursor.getLong(9),
                )
            }
        }

    private fun selectedFilter(recipe: EditRecipe): String =
        recipe.operations.asReversed().filterIsInstance<EditOperation.Filter>().firstOrNull()?.name ?: "none"

    private fun selectedTone(recipe: EditRecipe): EditOperation.Tone =
        recipe.operations.asReversed().filterIsInstance<EditOperation.Tone>().firstOrNull()
            ?: EditOperation.Tone()

    private fun selectedRawSettings(recipe: EditRecipe): RawDevelopmentSettings =
        recipe.operations.asReversed().filterIsInstance<EditOperation.RawDevelop>()
            .firstOrNull()?.settings ?: RawDevelopmentSettings()

    private fun photoColorOperations(recipe: EditRecipe): List<EditOperation> =
        recipe.operations.filter(::isPhotoColorOperation)

    private fun photoBaseOperations(recipe: EditRecipe): List<EditOperation> =
        // Draw layers are painted by the editor over the graded preview, so the base render leaves them out.
        recipe.operations.filterNot { isPhotoColorOperation(it) || it is EditOperation.Draw }

    private fun replacePhotoColorOperation(
        operations: List<EditOperation>,
        tone: EditOperation.Tone,
    ): List<EditOperation> {
        val replacement = tone.takeUnless { it == EditOperation.Tone() }
        val result = operations.toMutableList()
        val index = result.indexOfFirst { it is EditOperation.Tone }
        when {
            index >= 0 && replacement != null -> result[index] = replacement
            index >= 0 -> result.removeAt(index)
            replacement != null -> result += replacement
        }
        return result.filter { it is EditOperation.Tone || it is EditOperation.Filter }
    }

    private fun selectedCrop(recipe: EditRecipe): EditOperation.Crop? =
        recipe.operations.filterIsInstance<EditOperation.Crop>().firstOrNull()

    private fun selectedStraighten(recipe: EditRecipe): Float =
        recipe.operations.filterIsInstance<EditOperation.Straighten>().firstOrNull()?.degrees ?: 0f

    private fun imageExportMime(sourceMime: String?): String = when (sourceMime?.lowercase()) {
        "image/png", "image/webp" -> sourceMime.lowercase()
        else -> "image/jpeg"
    }

    fun loadDetails() {
        val media = mutableCurrentMedia.value?.takeUnless { it.key.isServer } ?: return
        val active = runtime.value ?: return
        detailsJob?.cancel()
        detailsJob = viewModelScope.launch {
            // A swipe clears the details and starts a new load; a slow read for the previous item
            // must not land on the new one.
            fun stillCurrent() = mutableCurrentMedia.value?.key == media.key
            val cheap = active.metadata.cheapDetails(media.key)
            if (!stillCurrent()) return@launch
            mutableCheapDetails.value = cheap
            val exif = active.metadata.exifDetails(
                media.key,
                permissions.access.value.unredactedLocation,
            )
            if (!stillCurrent()) return@launch
            mutableExifDetails.value = exif
            val technical = active.metadata.technicalDetails(
                media.key,
                permissions.access.value.unredactedLocation,
            )
            if (!stillCurrent()) return@launch
            mutableTechnicalDetails.value = technical
            val text = DetectedContentRepository(active.database)
                .ocr(media.key)
                ?.rawText
                ?.takeIf(String::isNotBlank)
            if (!stillCurrent()) return@launch
            mutableDetectedText.value = text
        }
    }

    /** Of a file that is not in the library; null before the library is open. [video] is closed here. */
    suspend fun fileDetails(address: Uri, mimeType: String?, video: android.media.MediaDataSource?): com.librestatic.lightforge.core.data.FileDetails? =
        runtime.value?.metadata?.fileDetails(address, mimeType, video)

    fun sanitizedShare(media: TimelineMedia) {
        viewModelScope.launch {
            try {
                val candidate = ShareCandidate(
                    MediaActionTarget(media.key, media.kind),
                    mediaMime(media.kind),
                )
                val asset = LocalShareSanitizer(getApplication<Application>()).prepare(candidate)
                mutableSanitizedShare.emit(
                    ShareCoordinator(getApplication<Application>().contentResolver)
                        .sanitized(listOf(asset), excludedPrivateCount = 0).intent,
                )
            } catch (failure: Throwable) {
                mutableShareError.emit(getApplication<Application>().getString(R.string.share_sanitized_failed))
            }
        }
    }

    /** Share of the current selection as location-free copies (the "share without location" setting). */
    fun sanitizedSelectionShare() {
        viewModelScope.launch {
            val targets = selectionShareTargets() ?: return@launch
            try {
                val sanitizer = LocalShareSanitizer(getApplication<Application>())
                val assets = targets.map { sanitizer.prepare(ShareCandidate(it, mediaMime(it.kind))) }
                mutableSanitizedShare.emit(
                    ShareCoordinator(getApplication<Application>().contentResolver)
                        .sanitized(assets, excludedPrivateCount = 0).intent,
                )
            } catch (failure: Throwable) {
                mutableShareError.emit(getApplication<Application>().getString(R.string.share_sanitized_failed))
            }
        }
    }

    fun beginSystemAction(media: TimelineMedia, action: MediaAction) {
        beginTargetsAction(
            listOf(MediaActionTarget(media.key, media.kind)), action,
            canWaitForUndo = viewerQuery.scope.hidesTrashedAtOnce(),
        )
    }

    fun beginSystemAction(media: List<TimelineMedia>, action: MediaAction) {
        val targets = media
            .distinctBy(TimelineMedia::key)
            .map { MediaActionTarget(it.key, it.kind) }
        beginTargetsAction(targets, action)
    }

    fun requestRename(media: TimelineMedia, displayName: String) {
        val safeName = ScopedMediaOperations.validateDisplayName(displayName)
        viewModelScope.launch {
            // A name that another file has is said at once, before the person is asked to allow the change.
            val free =
                runCatching {
                    withContext(Dispatchers.IO) {
                        ScopedMediaOperations.requireFreeName(
                            getApplication<Application>().contentResolver, MediaActionTarget(media.key, media.kind), safeName,
                        )
                    }
                }
            val failure = free.exceptionOrNull()
            if (failure is java.nio.file.FileAlreadyExistsException) {
                mutableShareError.emit(getApplication<Application>().getString(writeFailureMessage(failure)))
                return@launch
            }
            // A sibling rename needs no confirmation; anything it refuses continues with the write request.
            if (advancedStatus.status.value.active && advancedOperations.renameSibling(media.key, safeName)) {
                mutableCurrentMedia.update { current ->
                    if (current?.key == media.key) current.copy(displayName = safeName) else current
                }
            } else {
                requestRenameWrite(media, safeName)
            }
        }
    }

    private fun requestRenameWrite(media: TimelineMedia, safeName: String) {
        pendingWriteMutation = PendingWriteMutation.Rename(media.key, media.kind, safeName)
        savedStateHandle[WriteMutationStateKey] = pendingWriteMutation
        beginSystemAction(media, MediaAction.Write)
    }

    /** Batch "Edit date and time" (selection bar and viewer); the logic and state live in [DateEditController]. */
    internal val dateEdit = DateEditController(
        scope = viewModelScope,
        store = RoomDateEditStore({ runtime.value?.database }, { runtime.value?.synchronizer }),
        files = ResolverDateEditFiles(getApplication<Application>().contentResolver, getApplication<Application>().cacheDir),
        journal = FileDateEditJournal(
            com.librestatic.lightforge.core.mediastore.DateEditJournal(java.io.File(getApplication<Application>().filesDir, "date-edit")),
        ),
        consent = object : DateEditConsent {
            override fun requestWrite(targets: List<MediaActionTarget>) { beginTargetsAction(targets, MediaAction.Write) }
            override fun abandon() = abandonSystemAction()
        },
        zone = { java.time.ZoneId.systemDefault() },
        clock = System::currentTimeMillis,
        newId = { java.util.UUID.randomUUID().toString() },
        persist = { savedStateHandle[DateEditStateKey] = it },
        restored = savedStateHandle[DateEditStateKey],
        onApplied = ::showRepairedDateInViewer,
        onBatchStarted = ::clearSelection,
    ).also { it.discardIfOrphaned(consentActive = mutableSystemAction.value != null) }

    /** Batch "Edit location" (selection bar and viewer); the logic and state live in [GeoEditController]. */
    internal val geoEdit = GeoEditController(
        scope = viewModelScope,
        store = RoomGeoEditStore(
            database = { runtime.value?.database },
            synchronizer = { runtime.value?.synchronizer },
            recentPlaces = RecentPlacesPreferences(getApplication<Application>().getSharedPreferences("geo_edit", android.content.Context.MODE_PRIVATE)),
            locationAllowed = { access.value.unredactedLocation },
            resolve = { lat, lon ->
                momentTitleGazetteer.reverseGeocode(lat, lon)?.let { found ->
                    val names = placeWording.value.names
                    com.librestatic.lightforge.core.search.ResolvedPlace(names.city(found.city), names.country(found.city), found.city.lat, found.city.lon, found.distanceKm)
                }
            },
        ),
        files = ResolverGeoEditFiles(getApplication<Application>().contentResolver, getApplication<Application>().cacheDir),
        journal = FileGeoEditJournal(
            com.librestatic.lightforge.core.mediastore.GeoEditJournal(java.io.File(getApplication<Application>().filesDir, "geo-edit")),
        ),
        consent = object : GeoEditConsent {
            override fun requestWrite(targets: List<MediaActionTarget>) { beginTargetsAction(targets, MediaAction.Write) }
            override fun abandon() = abandonSystemAction()
        },
        clock = System::currentTimeMillis,
        newId = { java.util.UUID.randomUUID().toString() },
        persist = { savedStateHandle[GeoEditStateKey] = it },
        restored = savedStateHandle[GeoEditStateKey],
        onBatchStarted = ::clearSelection,
    ).also { it.discardIfOrphaned(consentActive = mutableSystemAction.value != null) }

    /** The whole selection, including select-all selections that span the query. */
    private suspend fun selectionActionTargets(selected: SelectionSpec = mutableSelection.value): List<MediaActionTarget> {
        return when (selected) {
            is SelectionSpec.Everywhere -> selectionActionTargets(selected.device)
            is SelectionSpec.Explicit -> selected.keys.mapNotNull(explicitTargets::get)
            is SelectionSpec.QueryAll -> {
                val source = runtime.value?.selectionTargets
                val all = ArrayList<MediaActionTarget>()
                var after: MediaKey? = null
                while (source != null) {
                    val page = source.page(selected.querySnapshot, after, 500)
                    if (page.isEmpty()) break
                    after = page.last().key
                    page.filterNotTo(all) { it.key in selected.exclusions }
                }
                all
            }
        }
    }

    /** Batch "Tags and rating" (selection bar) and the Details panel's tag, rating and description edits. */
    internal val annotations = AnnotationsController(
        scope = viewModelScope,
        store = RoomAnnotationsStore({ runtime.value?.database }, runtime.map { it?.database }.distinctUntilChanged()),
        selectionKeys = { selectionActionTargets().map { it.key } },
        onBatchApplied = ::clearSelection,
        onWriteToFiles = { keys ->
            // The file is rewritten from a read that redacts GPS unless the media-location permission is held.
            if (!metadataEditBlocked()) locationAccessGate.run { if (!metadataEditBlocked()) xmpWrite.request(keys) }
        },
    )

    /** "Write tags and rating to the file (XMP)" for JPEGs; consent, journal and undo like the date edit. */
    internal val xmpWrite = XmpWriteController(
        scope = viewModelScope,
        store = RoomXmpWriteStore({ runtime.value?.database }, { runtime.value?.synchronizer }),
        files = ResolverXmpWriteFiles(getApplication<Application>().contentResolver, getApplication<Application>().cacheDir),
        journal = FileXmpJournal(
            com.librestatic.lightforge.core.mediastore.XmpEditJournal(java.io.File(getApplication<Application>().filesDir, "xmp-edit")),
        ),
        consent = object : DateEditConsent {
            override fun requestWrite(targets: List<MediaActionTarget>) { beginTargetsAction(targets, MediaAction.Write) }
            override fun abandon() = abandonSystemAction()
        },
        clock = System::currentTimeMillis,
        newId = { java.util.UUID.randomUUID().toString() },
        busy = { dateEdit.handlesWrite || geoEdit.handlesWrite || batchRename.handlesWrite },
    )

    /** The batch (date, location, rename or XMP) that owns the next approved write consent, if exactly one does. */
    private fun writeConsentOwner(): WriteConsentOwner? {
        return pickWriteConsentOwner(
            blocked = pendingWriteMutation != null || pendingPathMove != null,
            owners = listOf<WriteConsentOwner>(dateEdit, geoEdit, batchRename, xmpWrite),
        ) { it.handlesWrite }
    }

    /** Batch rename with a pattern (selection bar and viewer); the logic and state live in [BatchRenameController]. */
    internal val batchRename = BatchRenameController(
        journal = BatchRenameJournal(java.io.File(application.noBackupFilesDir, "batch-rename-journal.txt")),
        scope = viewModelScope,
        resolver = { getApplication<Application>().contentResolver },
        advanced = { advancedStorage.takeIf { advancedStatus.status.value.active } },
        existingNames = folderNameReader(
            resolver = { getApplication<Application>().contentResolver },
            pathOf = { volume, path, name -> advancedStorage.absolutePathOf(volume, path, name) },
            indexed = { volume, path -> runtime.value?.database?.libraryDao()?.displayNamesInFolder(volume, path).orEmpty() },
        )::takenNames,
        loadSources = { keys ->
            val dao = runtime.value?.database?.libraryDao()
            keys.mapNotNull { key ->
                val row = dao?.media(key.volumeName, key.mediaStoreId) ?: return@mapNotNull null
                val path = row.relativePath ?: return@mapNotNull null
                BatchRenameSource(
                    key = key,
                    kind = if (row.mediaType == 3) MediaKind.Video else MediaKind.Image,
                    volumeName = row.volumeName,
                    relativePath = path,
                    displayName = row.displayName ?: return@mapNotNull null,
                    dateMillis = row.timelineSortMillis,
                    albumName = row.bucketDisplayName ?: path.trimEnd('/').substringAfterLast('/').takeIf { it.isNotEmpty() },
                )
            }
        },
        applyHint = { key -> runtime.value?.synchronizer?.applyRowHint(key) },
        currentName = { target ->
            runCatching {
                getApplication<Application>().contentResolver.query(
                    target.mediaUri(), arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null,
                )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            }.getOrNull()
        },
    )

    init {
        // A batch the app stopped in the middle of is offered for restore or undo once the library is up.
        viewModelScope.launch {
            runtime.filterNotNull().first()
            if (metadataEditBlocked() || pendingWriteMutation != null || pendingPathMove != null) return@launch
            // A consent restored after process death belongs to that dead batch: nothing would apply it.
            if (mutableSystemAction.value != null && batchRename.hasPending()) abandonSystemAction()
            batchRename.checkInterrupted()
        }
    }

    /** Opens the batch rename sheet for the selection, or for [only] (the viewer's open item). */
    fun openBatchRename(only: MediaKey? = null) {
        viewModelScope.launch {
            if (metadataEditBlocked()) return@launch
            val keys = only?.let { listOf(it).keysOnThisDevice() } ?: selectedKeys()
            if (keys.isNotEmpty()) batchRename.open(keys)
        }
    }

    fun applyBatchRename(undo: Boolean = false) = runBatchRename { if (undo) batchRename.beginUndo() else batchRename.begin() }

    /** Answers the interrupted-batch offer: restore the parked files, and with [undoRenamed] undo the rest. */
    fun resolveBatchRecovery(undoRenamed: Boolean) = runBatchRename { batchRename.beginRecovery(undoRenamed) }

    private fun runBatchRename(begin: suspend () -> Long?) {
        viewModelScope.launch {
            // One write flow at a time: another batch, a path move or a system request owns the consent.
            if (metadataEditBlocked() || pendingWriteMutation != null ||
                pendingPathMove != null || systemActionBlocksNewWrite(mutableSystemAction.value)
            ) {
                mutableSettingsNotice.tryEmit(getApplication<Application>().getString(R.string.batch_rename_busy))
                return@launch
            }
            val id = begin() ?: return@launch
            if (batchRename.advancedActive) batchRename.applyAdvanced()
            else beginTargetsAction(batchRename.beginScopedConsent(), MediaAction.Write)
            if (id != 0L) clearDeviceSelection()
        }
    }
    /** Asks for ACCESS_MEDIA_LOCATION (once) before a file-rewriting edit; shown by [LocationAccessLauncher]. */
    internal val locationAccessGate = LocationAccessGate {
        getApplication<Application>().checkSelfPermission(android.Manifest.permission.ACCESS_MEDIA_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    /** One write flow at a time: another batch edit or rename owns the consent. */
    private fun metadataEditBlocked() = dateEdit.handlesWrite || geoEdit.handlesWrite || batchRename.handlesWrite || xmpWrite.handlesWrite

    /** Opens the date sheet for [targets] (selection bar and viewer). */
    fun openDateEdit(requested: List<MediaActionTarget>) {
        val targets = requested.onThisDevice()
        if (metadataEditBlocked() || (targets.isEmpty() && requested.isNotEmpty())) return
        locationAccessGate.run { if (!metadataEditBlocked()) dateEdit.open(targets) }
    }

    /** Opens the location picker for [targets] (selection bar and viewer). */
    fun openGeoEdit(requested: List<MediaActionTarget>) {
        val targets = requested.onThisDevice()
        if (metadataEditBlocked() || (targets.isEmpty() && requested.isNotEmpty())) return
        locationAccessGate.run { if (!metadataEditBlocked()) geoEdit.open(targets) }
    }

    /** Opens the date sheet for the whole selection. */
    fun editSelectionDates() {
        viewModelScope.launch { openDateEdit(selectionActionTargets()) }
    }

    /** Opens the location picker for the whole selection. */
    fun editSelectionLocations() {
        viewModelScope.launch { openGeoEdit(selectionActionTargets()) }
    }



    /** Drops the system consent flow (and the cursors that would stage its next chunks). */
    private fun abandonSystemAction() {
        currentSystemCoordinator = null
        mutableSystemAction.value = null
        savedStateHandle[ActionStateKey] = null
        favoriteImportCursor = null
        savedStateHandle[FavoriteImportStateKey] = null
        bulkCursor = null
        savedStateHandle[BulkStateKey] = null
    }

    internal val verifiedMove = VerifiedMoveController(getApplication<Application>(), viewModelScope)

    /**
     * A verified move retires the original outside the MediaStore action coordinator, so nothing
     * else hints the row away. Without this the timeline - and the viewer pager reading it - keeps
     * counting a file that is no longer on disk.
     */
    init {
        // Photos of a stack moved to the trash together leave the viewer as soon as the move is approved.
        viewModelScope.launch {
            pendingLibraryRemovals.collect { hidden ->
                if (hidden.isNotEmpty()) launch(Dispatchers.IO) { folderViews.drop(hidden) }
                if (hidden.isNotEmpty() && viewerQuery.foldsStacks) mutableViewerState.update { it.withoutHidden(hidden) }
            }
        }
        // A folder that stops being shown, hidden by this app or another, or emptied, keeps nothing.
        viewModelScope.launch {
            runtime.filterNotNull()
                .flatMapLatest { it.database.libraryDao().physicalAlbumOptions() }
                .map { rows -> rows.mapTo(HashSet()) { it.volumeName to it.bucketId } }
                .distinctUntilChanged()
                .collect { folders -> withContext(Dispatchers.IO) { folderViews.retainFolders(folders) } }
        }
        // The same when what is to be hidden changes.
        viewModelScope.launch {
            gallerySettingsRepository.settings
                .map { Triple(it.library, it.operations.advancedShowHidden, it.operations.showEvenIfHidden) }
                .distinctUntilChanged()
                .drop(1)
                .collect { withContext(Dispatchers.IO) { folderViews.clear() } }
        }
        viewModelScope.launch {
            verifiedMove.state
                .map { retiredMoveRow(it.entry) }
                .distinctUntilChanged()
                .filterNotNull()
                .collect { key ->
                    forgetSaved(setOf(key))
                    runtime.value?.synchronizer?.applyRowHint(key)
                    refreshWidget()
                }
        }
    }

    private var widgetRefresh: Job? = null

    /**
     * The home-screen widget keeps its bitmap until its 30-minute tick, so tell it when a photo
     * leaves the library. Coalesced: a bulk action or a burst of archives is one update.
     */
    private fun refreshWidget() {
        widgetRefresh?.cancel()
        widgetRefresh = viewModelScope.launch {
            delay(WidgetRefreshDebounceMillis)
            com.librestatic.lightforge.feature.widget.GalleryWidgetProvider.triggerUpdate(getApplication())
        }
    }

    internal val pendingTreeOperation: PendingTreeOperation?
        get() = savedStateHandle["pending_tree_operation_v1"]

    internal fun prepareTreeOperation(media: TimelineMedia, move: Boolean): Boolean {
        if (pendingTreeOperation != null) return false
        if (move && (verifiedMove.state.value.busy || verifiedMove.state.value.entry != null || verifiedMove.state.value.copyDraft != null || verifiedMove.state.value.unreadable)) return false
        savedStateHandle["pending_tree_operation_v1"] = PendingTreeOperation(
            MediaActionTarget(media.key, media.kind),
            media.displayName ?: "Lightforge-${media.key.mediaStoreId}.${if (media.kind == MediaKind.Video) "mp4" else "jpg"}",
            mediaMime(media.kind),
            media.dateModifiedSeconds.takeIf { gallerySettings.value.operations.keepLastModifiedWhenPossible }?.times(1_000L),
            move,
        )
        return true
    }

    internal fun clearTreeOperation() { savedStateHandle["pending_tree_operation_v1"] = null }

    // ---- Advanced storage (ADR-046): destination picker, move/copy/rename by path ----

    private suspend fun transferSources(keys: List<MediaKey>): List<TransferSource> = withContext(Dispatchers.IO) {
        val dao = runtime.value?.database?.libraryDao() ?: return@withContext emptyList()
        keys.mapNotNull { key ->
            val row = dao.media(key.volumeName, key.mediaStoreId) ?: return@mapNotNull null
            TransferSource(
                key = key,
                kind = if (row.mediaType == 3) MediaKind.Video else MediaKind.Image,
                volumeName = row.volumeName,
                relativePath = row.relativePath ?: return@mapNotNull null,
                displayName = row.displayName ?: return@mapNotNull null,
            )
        }
    }

    private val advancedOperations = AdvancedFileOperations(
        advanced = advancedStorage,
        isActive = { advancedStatus.status.value.active },
        deleteEmptyFolders = { advancedStatus.status.value.deleteEmptyFolders },
        sources = ::transferSources,
        applyHint = { key -> runtime.value?.synchronizer?.applyRowHint(key) },
        reconcile = { volume, prefix -> runtime.value?.synchronizer?.reconcileFolder(volume, prefix) },
        refresh = { refreshLibrary() },
        retirement = OriginalRetirement { originals ->
            beginTargetsAction(originals.map { MediaActionTarget(it.key, it.kind) }, MediaAction.Delete)
        },
        folderBuckets = { volume, prefix -> folderBuckets(volume, prefix) },
        folderRelocated = { oldVolume, oldPrefix, newVolume, newPrefix, before ->
            folderRelocated(oldVolume, oldPrefix, newVolume, newPrefix, before)
        },
        verifyIdentity = { sources ->
            withContext(Dispatchers.IO) { getApplication<Application>().contentResolver.keysStillAtRememberedPath(sources) }
        },
        verifyCopy = { source, target ->
            withContext(Dispatchers.IO) { getApplication<Application>().contentResolver.copyMatchesItem(source, target) }
        },
        carryState = { from, toVolume, toPath -> carryTransferState(from, toVolume, toPath) },
        journal = FileTransferJournal(java.io.File(application.noBackupFilesDir, "advanced-transfer-journal.txt")),
    )

    init {
        // A move whose process died between the verified copy and the delete is finished once the mode is on.
        viewModelScope.launch {
            advancedStatus.status.map { it.active }.distinctUntilChanged().collect { active ->
                if (active) {
                    runtime.filterNotNull().first()
                    withContext(Dispatchers.IO) { advancedOperations.recoverInterrupted() }
                    // Folders the user included are scanned again, so files added since are indexed.
                    gallerySettings.value.operations.scannedFolders.forEach { advancedStorage.scanFolderTree(it) }
                }
            }
        }
    }

    /** Gives the copy at [toPath] the favourite, virtual albums, archive entry, tags and annotation of the original [from]. */
    private suspend fun carryTransferState(from: MediaKey, toVolume: String, toPath: String) = withContext(Dispatchers.IO) {
        val active = runtime.value ?: return@withContext
        val resolver = getApplication<Application>().contentResolver
        val dao = active.database.libraryDao()
        val newId = resolver.idOfPath(toVolume, toPath) ?: return@withContext
        val newKey = MediaKey(toVolume, newId)
        active.synchronizer.applyRowHint(newKey)
        if (dao.media(from.volumeName, from.mediaStoreId)?.isFavorite == true) {
            val uri = android.content.ContentUris.withAppendedId(android.provider.MediaStore.Files.getContentUri(toVolume), newId)
            val marked = runCatching {
                resolver.update(uri, android.content.ContentValues().apply { put(android.provider.MediaStore.MediaColumns.IS_FAVORITE, 1) }, null, null)
            }.getOrDefault(0)
            if (marked > 0) active.synchronizer.applyRowHint(newKey)
        }
        val now = System.currentTimeMillis()
        val albums = dao.virtualAlbumIdsOf(from.volumeName, from.mediaStoreId)
        if (albums.isNotEmpty()) {
            dao.addVirtualAlbumMedia(albums.map { VirtualAlbumMediaEntity(it, toVolume, newId, now) })
        }
        if (dao.observeArchived(from.volumeName, from.mediaStoreId).first()) {
            dao.upsertArchived(ArchivedMediaEntity(toVolume, newId, now))
        }
        active.database.annotationDao().copyAnnotations(from, newKey)
    }

    private val folderPickerPrefs = application.getSharedPreferences("folder_picker", Context.MODE_PRIVATE)
    private val mutableFolderPick = MutableStateFlow<FolderPickRequest?>(null)

    /** What the destination picker is open for; null when it is closed. */
    internal val folderPickRequest = mutableFolderPick.asStateFlow()
    private val mutableLastDestination = MutableStateFlow(
        FolderLocation(
            folderPickerPrefs.getString("volume", null),
            folderPickerPrefs.getString("path", null),
        ),
    )

    /** Where the previous move or copy went; the picker opens there. */
    internal val lastPickedDestination = mutableLastDestination.asStateFlow()
    private val mutableTransferProgress = MutableStateFlow<TransferProgress?>(null)
    internal val transferProgress = mutableTransferProgress.asStateFlow()
    private val advancedEventChannel = Channel<AdvancedOpEvent>(Channel.BUFFERED)

    /** Finished advanced operations, one message each; modelled on [treeOperationOutcomes]. */
    internal val advancedEvents = advancedEventChannel.receiveAsFlow()

    /** Opens the picker for the current selection; with a select-all query the keys are resolved page by page. */
    fun beginSelectionFolderTransfer(move: Boolean) {
        viewModelScope.launch {
            val keys = selectedKeys()
            if (keys.isNotEmpty()) {
                mutableFolderPick.value = FolderPickRequest.Items(if (move) PickPurpose.Move else PickPurpose.Copy, keys)
            }
        }
    }

    /** Hides the ticked files by name (advanced mode only); they stay on the device and can be shown again. */
    fun hideSelectionByName() {
        if (!advancedStatus.status.value.active) return
        viewModelScope.launch {
            val keys = selectedKeys()
            if (keys.isEmpty()) return@launch
            val (done, failed) = advancedOperations.hideByName(keys)
            if (done > 0) clearDeviceSelection()
            advancedEventChannel.send(AdvancedOpEvent.Hidden(done, failed))
        }
    }

    /** Whether All files access is on, which unlocks hiding files by name. */
    val advancedActive: kotlinx.coroutines.flow.StateFlow<Boolean> =
        advancedStatus.status.map { it.active }.distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.Eagerly, advancedStatus.status.value.active)

    fun beginItemFolderTransfer(media: TimelineMedia, move: Boolean) {
        mutableFolderPick.value = FolderPickRequest.Items(if (move) PickPurpose.Move else PickPurpose.Copy, listOf(media.key))
    }

    /**
     * Opens the picker to move or copy the ticked folders together with the ticked files (plan 7.8). With
     * no files and one folder this is the folder's own move or copy; the files are the current selection.
     */
    fun beginMixedTransfer(folders: List<FolderLocation>, move: Boolean) {
        if (folders.isEmpty() || !advancedStatus.status.value.active) return
        viewModelScope.launch {
            val keys = selectedKeys()
            mutableFolderPick.value = when {
                keys.isEmpty() && folders.size == 1 ->
                    if (move) FolderPickRequest.Folder(folders.single()) else FolderPickRequest.Folder(folders.single(), copy = true)
                else -> FolderPickRequest.Mixed(folders, keys, copy = !move)
            }
        }
    }

    /** The keys of the ticked files; with a select-all query they are resolved page by page. */
    private suspend fun selectedKeys(selected: SelectionSpec = mutableSelection.value): List<MediaKey> = when (selected) {
        is SelectionSpec.Everywhere -> selectedKeys(selected.device)
        is SelectionSpec.Explicit -> selected.keys.keysOnThisDevice()
        is SelectionSpec.QueryAll -> withContext(Dispatchers.IO) {
            val active = runtime.value ?: return@withContext emptyList()
            val resolved = mutableListOf<MediaKey>()
            var after: MediaKey? = null
            while (true) {
                val page = active.selectionTargets.page(selected.querySnapshot, after, 500)
                if (page.isEmpty()) break
                resolved += page.filterNot { it.key in selected.exclusions }.map { it.key }
                after = page.last().key
                if (page.size < 500) break
            }
            resolved
        }
    }

    fun beginFolderMovePick(source: FolderLocation) {
        if (!advancedStatus.status.value.active) return
        mutableFolderPick.value = FolderPickRequest.Folder(source)
    }

    fun beginFolderCopyPick(source: FolderLocation) {
        if (!advancedStatus.status.value.active) return
        mutableFolderPick.value = FolderPickRequest.Folder(source, copy = true)
    }

    /** Selects every file of the folder shown in the explorer (and below it when [includeSubfolders]). */
    fun selectAllFolderMedia(volumeName: String, relativePath: String, includeSubfolders: Boolean) =
        selectAll(MediaQuery(scope = MediaQuery.Scope.Folder(volumeName, relativePath, includeSubfolders)))

    fun cancelFolderPick() { mutableFolderPick.value = null }

    fun completeFolderPick(destination: FolderLocation) {
        val request = mutableFolderPick.value ?: return
        val volume = destination.volumeName ?: return
        mutableFolderPick.value = null
        mutableLastDestination.value = destination
        folderPickerPrefs.edit().putString("volume", volume).putString("path", destination.relativePath).apply()
        runPick(request, destination)
    }

    /**
     * Mode off, destination outside the library: the user chose a folder with the system picker. The items are
     * copied into it, each verified; a move then asks the system to delete exactly the originals that arrived.
     */
    fun completeTreePick(tree: Uri) {
        val request = mutableFolderPick.value as? FolderPickRequest.Items ?: return
        if (advancedStatus.status.value.active) return
        mutableFolderPick.value = null
        val purpose = if (request.purpose == PickPurpose.Copy) TransferPurpose.Copy else TransferPurpose.Move
        viewModelScope.launch {
            val sources = transferSources(request.keys)
            val resolver = getApplication<Application>().contentResolver
            val copied = ArrayList<TransferSource>()
            mutableTransferProgress.value = TransferProgress(purpose, 0, sources.size)
            try {
                sources.forEachIndexed { index, source ->
                    mutableTransferProgress.value = TransferProgress(purpose, index, sources.size)
                    val done = try {
                        ScopedMediaOperations.copyToTreeVerified(
                            resolver, MediaActionTarget(source.key, source.kind), tree, source.displayName, mediaMime(source.kind),
                        )
                        true
                    } catch (cancelled: CancellationException) { throw cancelled
                    } catch (_: Exception) { false }
                    if (done) copied += source
                }
            } finally {
                mutableTransferProgress.value = null
            }
            if (purpose == TransferPurpose.Move && copied.isNotEmpty()) {
                beginTargetsAction(copied.map { MediaActionTarget(it.key, it.kind) }, MediaAction.Delete)
            }
            val result = treeTransferResult(purpose, request.keys.size, copied, request.keys.size - copied.size)
            if (result.succeeded > 0 || result.awaitingDelete.isNotEmpty()) clearDeviceSelection()
            advancedEventChannel.send(AdvancedOpEvent.Transfer(result))
        }
    }

    /**
     * Drag and drop in the explorer (plan 7.11): moves what was dragged into the folder it was dropped on, with
     * the rules and the result message of the destination picker. The ticked files come along when the drag
     * says so. The last picked destination is left alone, since no picker was involved.
     */
    fun dropOnFolder(payload: ExplorerDragPayload, destination: FolderLocation) {
        if (destination.volumeName == null || payload.isEmpty) return
        viewModelScope.launch {
            val keys = (payload.files.keysOnThisDevice() + if (payload.withSelectedFiles) selectedKeys() else emptyList()).distinct()
            val request = when {
                payload.folders.isEmpty() -> keys.takeIf { it.isNotEmpty() }?.let { FolderPickRequest.Items(PickPurpose.Move, it) }
                payload.folders.size == 1 && keys.isEmpty() -> FolderPickRequest.Folder(payload.folders.single())
                else -> FolderPickRequest.Mixed(payload.folders, keys, copy = false)
            } ?: return@launch
            runPick(request, destination)
        }
    }

    private fun runPick(request: FolderPickRequest, destination: FolderLocation) {
        val volume = destination.volumeName ?: return
        val target = FolderTarget(volume, destination.relativePath?.takeIf { it.isNotBlank() })
        viewModelScope.launch {
            when (request) {
                is FolderPickRequest.Items -> {
                    val purpose = if (request.purpose == PickPurpose.Copy) TransferPurpose.Copy else TransferPurpose.Move
                    if (!advancedStatus.status.value.active) {
                        transferThroughMediaStore(purpose, request.keys, target)
                        return@launch
                    }
                    transferItemsAdvanced(purpose, request.keys, target)
                }
                is FolderPickRequest.Folder -> {
                    val sourceVolume = request.source.volumeName ?: return@launch
                    val source = FolderTarget(sourceVolume, request.source.relativePath)
                    val outcome = if (request.copy) advancedOperations.copyFolder(source, target) else advancedOperations.moveFolder(source, target)
                    advancedEventChannel.send(
                        AdvancedOpEvent.Folder(outcome.result.toFolderMessage(if (request.copy) FolderOp.Copy else FolderOp.Move)),
                    )
                }
                is FolderPickRequest.Mixed -> {
                    if (!advancedStatus.status.value.active) return@launch
                    if (request.keys.isNotEmpty()) {
                        val purpose = if (request.copy) TransferPurpose.Copy else TransferPurpose.Move
                        transferItemsAdvanced(purpose, request.keys, target)
                    }
                    val op = if (request.copy) FolderOp.Copy else FolderOp.Move
                    var first: AdvancedResult = AdvancedResult.Done
                    for (location in request.folders) {
                        val volume = location.volumeName ?: continue
                        val source = FolderTarget(volume, location.relativePath)
                        val result = (if (request.copy) advancedOperations.copyFolder(source, target) else advancedOperations.moveFolder(source, target)).result
                        if (first == AdvancedResult.Done && result != AdvancedResult.Done) first = result
                    }
                    // One message sums the batch up: the first folder that failed, or Done.
                    advancedEventChannel.send(AdvancedOpEvent.Folder(first.toFolderMessage(op)))
                }
            }
        }
    }

    private suspend fun transferItemsAdvanced(purpose: TransferPurpose, keys: List<MediaKey>, target: FolderTarget) {
        mutableTransferProgress.value = TransferProgress(purpose, 0, keys.size)
        val result = try {
            advancedOperations.transfer(purpose, keys, target) { done, total ->
                mutableTransferProgress.value = TransferProgress(purpose, done, total)
            }
        } finally {
            mutableTransferProgress.value = null
        }
        if (result.succeeded > 0) clearDeviceSelection()
        advancedEventChannel.send(AdvancedOpEvent.Transfer(result))
    }

    private val mediaStoreTransfer by lazy {
        MediaStorePathTransfer(ResolverMediaStoreGateway(getApplication<Application>().contentResolver))
    }

    /** A same-volume move waiting for the system's write approval; saved so a process death keeps it. */
    private data class PendingPathMove(
        val volumeName: String, val relativePath: String, val total: Int, val skipped: Int,
        val refused: MediaKind? = null,
    ) : java.io.Serializable

    private var pendingPathMove: PendingPathMove? = savedStateHandle[PathMoveStateKey]
    private var pathMoveMoved = 0
    private var pathMoveFailed = 0

    /**
     * Mode off: moves and copies still go through the in-app picker. A move inside one volume updates the
     * rows' folder (after the system's write approval, so favourites and albums stay); anything else is
     * copied and its originals are deleted with the system's own confirmation.
     */
    private suspend fun transferThroughMediaStore(purpose: TransferPurpose, keys: List<MediaKey>, target: FolderTarget) {
        val sources = transferSources(keys)
        val path = mediaStoreTransfer.destinationPath(target)
        if (sources.isEmpty() || path == null) {
            advancedEventChannel.send(AdvancedOpEvent.Transfer(TransferResult(purpose, keys.size, failed = keys.size)))
            return
        }
        if (purpose == TransferPurpose.Move && mediaStoreTransfer.movesInPlace(sources, target)) {
            val staying = sources.filter { it.relativePath.trim('/') == path.trim('/') }
            val moving = sources - staying.toSet()
            if (moving.isEmpty()) {
                advancedEventChannel.send(AdvancedOpEvent.Transfer(TransferResult(purpose, sources.size, skipped = staying.size)))
                return
            }
            pathMoveMoved = 0
            pathMoveFailed = 0
            val pending = PendingPathMove(
                target.volumeName, path, sources.size, staying.size, refusedKind(path, moving.map { it.kind }),
            )
            pendingPathMove = pending
            savedStateHandle[PathMoveStateKey] = pending
            beginTargetsAction(moving.map { MediaActionTarget(it.key, it.kind) }, MediaAction.Write)
            return
        }
        mutableTransferProgress.value = TransferProgress(purpose, 0, sources.size)
        val (result, copied) = try {
            mediaStoreTransfer.copy(purpose, sources, target) { done, total ->
                mutableTransferProgress.value = TransferProgress(purpose, done, total)
            }
        } finally {
            mutableTransferProgress.value = null
        }
        if (copied.isNotEmpty()) {
            runtime.value?.synchronizer?.reconcileFolder(target.volumeName, path)
            refreshLibrary()
        }
        if (purpose == TransferPurpose.Move && copied.isNotEmpty()) {
            beginTargetsAction(copied.map { MediaActionTarget(it.key, it.kind) }, MediaAction.Delete)
        }
        if (result.succeeded > 0 || result.awaitingDelete.isNotEmpty()) clearDeviceSelection()
        advancedEventChannel.send(
            AdvancedOpEvent.Transfer(
                if (result.failed > 0) result.copy(refused = refusedKind(path, sources.map { it.kind })) else result,
            ),
        )
    }

    /** The write approval for a same-volume move arrived: point the approved rows at the destination folder. */
    private suspend fun applyPathMove(approved: List<MediaActionTarget>) {
        val pending = pendingPathMove ?: return
        val outcome = withContext(Dispatchers.IO) {
            val sources = approved.map { TransferSource(it.key, it.kind, it.key.volumeName, "", "") }
            mediaStoreTransfer.move(sources, FolderTarget(pending.volumeName, pending.relativePath))
        }
        pathMoveMoved += outcome.moved
        pathMoveFailed += outcome.failed
    }

    private suspend fun finishPathMove() {
        val pending = pendingPathMove ?: return
        pendingPathMove = null
        savedStateHandle[PathMoveStateKey] = null
        val result = TransferResult(
            TransferPurpose.Move, pending.total, moved = pathMoveMoved, skipped = pending.skipped,
            failed = pending.total - pending.skipped - pathMoveMoved,
            refused = pending.refused.takeIf { pathMoveMoved < pending.total - pending.skipped },
        )
        if (pathMoveMoved > 0) {
            runtime.value?.synchronizer?.reconcileFolder(pending.volumeName, pending.relativePath)
            refreshLibrary()
            clearDeviceSelection()
        }
        advancedEventChannel.send(AdvancedOpEvent.Transfer(result))
    }

    private val mutableFolderRename = MutableStateFlow<FolderRenameDraft?>(null)
    internal val folderRename = mutableFolderRename.asStateFlow()

    /** Starts renaming the device folder behind a physical album; the bucket is mapped to its path through one of its items. */
    fun beginFolderRename(album: AlbumSummary) {
        val key = album.key as? AlbumKey.Physical ?: return
        if (!advancedStatus.status.value.active) return
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) {
                runtime.value?.database?.libraryDao()
                    ?.firstPhysicalAlbumPage(key.volumeName, key.bucketId, 0, 1)?.firstOrNull()?.relativePath
            }?.takeIf { it.isNotBlank() } ?: return@launch
            mutableFolderRename.value = FolderRenameDraft(
                FolderTarget(key.volumeName, path),
                path.trim('/').substringAfterLast('/'),
            )
        }
    }

    fun dismissFolderRename() { mutableFolderRename.value = null }

    fun confirmFolderRename(newName: String) {
        val draft = mutableFolderRename.value ?: return
        mutableFolderRename.value = null
        viewModelScope.launch {
            val outcome = advancedOperations.renameFolder(draft.target, newName)
            // The album was identified by the old folder; once renamed it has to be opened again.
            advancedEventChannel.send(
                AdvancedOpEvent.Folder(outcome.result.toFolderMessage(FolderOp.Rename), leaveAlbum = outcome.result == AdvancedResult.Done),
            )
        }
    }

    internal enum class TreeOperationOutcome { Copied, MoveCopied, Failed }

    // Buffered so an outcome finished during a configuration change still reaches the new UI.
    private val treeOperationOutcomeChannel = Channel<TreeOperationOutcome>(Channel.BUFFERED)
    internal val treeOperationOutcomes = treeOperationOutcomeChannel.receiveAsFlow()

    /** Runs in viewModelScope so rotating the device does not cancel a large copy. */
    internal fun startTreeOperation(input: PendingTreeOperation, treeUri: Uri) {
        viewModelScope.launch {
            val outcome = copyMediaToTree(input, treeUri).fold(
                onSuccess = { if (input.move) TreeOperationOutcome.MoveCopied else TreeOperationOutcome.Copied },
                onFailure = { TreeOperationOutcome.Failed },
            )
            treeOperationOutcomeChannel.send(outcome)
        }
    }

    private suspend fun copyMediaToTree(input: PendingTreeOperation, treeUri: Uri): Result<Uri> = try {
        val result = if (input.move) verifiedMove.copy(input, treeUri) else ScopedMediaOperations.copyToTree(
            getApplication<Application>().contentResolver, input.target, treeUri, input.name, input.mime, input.lastModifiedMillis,
        )
        Result.success(result)
    } catch (cancelled: CancellationException) { throw cancelled
    } catch (failure: Exception) { Result.failure(failure) }

    fun openMoment(momentId: String) {
        mutableSelectedMomentId.value = momentId
        savedStateHandle[SelectedMomentStateKey] = momentId
    }

    suspend fun saveMoment() {
        selectedMoment.value?.let { runtime.value?.moments?.save(it.momentId) }
    }

    fun deleteSelectedMoment() {
        val moment = selectedMoment.value ?: return
        val active = runtime.value ?: return
        viewModelScope.launch {
            // Automatic stories need a durable dismissal so later imports do not recreate
            // the same deleted suggestion. User/manual memories keep true deletion semantics.
            val removed = if (moment.origin == "AUTO") active.moments.dismiss(moment.momentId)
                else active.moments.delete(moment.momentId)
            if (removed && mutableSelectedMomentId.value == moment.momentId) {
                mutableSelectedMomentId.value = null
                savedStateHandle[SelectedMomentStateKey] = null
            }
        }
    }

    val momentMembers = combine(runtime, mutableSelectedMomentId) { current, id -> current to id }
        .flatMapLatest { (current, id) ->
            if (current == null || id == null) flowOf(emptyList<MomentMemberUi>())
            else current.moments.observeMembers(id).map { rows ->
                rows.map { row -> MomentMemberUi(row.member,
                    MediaKey(row.media.volumeName, row.media.mediaStoreId), row.media.generationModified,
                    displayName = row.media.displayName, isFavorite = row.media.isFavorite) }
            }.onStart { emit(emptyList()) }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /**
     * [canWaitForUndo]: the lists behind a move to trash hide the items at once, so the index may
     * wait until the undo window ends. Returns false when the action did not start.
     */
    private fun beginTargetsAction(
        requested: List<MediaActionTarget>,
        action: MediaAction,
        canWaitForUndo: Boolean = false,
    ): Boolean {
        val targets = requested.onThisDevice()
        if (targets.isEmpty() && requested.isNotEmpty()) return false
        // One system request at a time: a second one would overwrite the first request's id in the
        // UI and its result would be lost. The duplicate tap is ignored, not queued.
        if (action is MediaAction.Trash && systemRequestInFlight(currentSystemCoordinator?.snapshot?.value)) return false
        if (action.removes()) forgetSaved(targets.mapTo(HashSet()) { it.key })
        trashCanWaitForUndo = canWaitForUndo && targets.size <= MediaActionReducer.MaxChunkSize
        trashSplitsStack = if (trashCanWaitForUndo && action == MediaAction.Trash(true)) {
            val keys = targets.mapTo(HashSet()) { it.key }
            viewModelScope.async {
                try {
                    photoStackRepository.value?.leavesPartOfAStack(keys) == true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.w(LibraryLogTag, "Could not check the stacks of a move to trash", failure)
                    true
                }
            }
        } else null
        if (targets.size > MediaActionReducer.MaxChunkSize) {
            // Hand-picked selections can outgrow one system request; stage them in bounded chunks.
            viewModelScope.launch { beginChunkedTargetsAction(targets, action) }
            return true
        }
        val sizedInitial = MediaActionReducer.start(action, targets.size.toLong())
        val coordinator = coordinator(sizedInitial)
        currentSystemCoordinator = coordinator
        mutableActionLaunches.tryEmit(coordinator.stageChunk(targets))
        return true
    }

    /**
     * [inFlightRequestId] is the request the UI launched and still expects a result for; that
     * dialog is still up (or its result is being handled), so it must not be launched twice.
     */
    fun resumePendingSystemAction(inFlightRequestId: Long?) {
        val coordinator = restoredSystemCoordinator() ?: return
        when (val phase = coordinator.snapshot.value.phase) {
            is com.librestatic.lightforge.core.mediastore.MediaActionPhase.AwaitingSystem -> {
                if (phase.requestId == inFlightRequestId || phase.requestId == handledSystemRequestId) return
                runCatching { coordinator.recreateCurrentRequest() }
                    .getOrNull()?.let(mutableActionLaunches::tryEmit)
            }
            com.librestatic.lightforge.core.mediastore.MediaActionPhase.ReadyForChunk -> {
                viewModelScope.launch {
                    when {
                        bulkCursor != null -> stageNextBulkChunk()
                        favoriteImportCursor != null -> stageNextFavoriteImportChunk()
                    }
                }
            }
            else -> Unit
        }
    }

    /** A denied confirmation belongs to the surface that asked for it; leaving drops its retry. */
    fun dismissCancelledSystemAction() {
        if (mutableSystemAction.value?.phase !is com.librestatic.lightforge.core.mediastore.MediaActionPhase.Cancelled) return
        if (pendingPathMove != null) viewModelScope.launch { finishPathMove() }
        trashUndo.onActionFinished()
        currentSystemCoordinator = null
        mutableSystemAction.value = null
        savedStateHandle[ActionStateKey] = null
    }

    fun retrySystemAction() {
        currentSystemCoordinator?.let { coordinator ->
            runCatching { coordinator.retryCurrent() }.getOrNull()?.let(mutableActionLaunches::tryEmit)
        }
    }

    /** Keeps a live coordinator; after process death rebuilds it from the saved snapshot. */
    private fun restoredSystemCoordinator(): MediaStoreActionCoordinator? = currentSystemCoordinator
        ?: mutableSystemAction.value?.let(::coordinator)?.also { currentSystemCoordinator = it }

    fun onSystemActionResult(requestId: Long, approved: Boolean) {
        // A result can arrive before resumePendingSystemAction() runs (it is delivered when the
        // launcher registers), so it must not depend on resume having rebuilt the coordinator.
        val coordinator = restoredSystemCoordinator() ?: return
        handledSystemRequestId = requestId
        viewModelScope.launch {
            val approvedTargets = (coordinator.snapshot.value.phase as?
                com.librestatic.lightforge.core.mediastore.MediaActionPhase.AwaitingSystem)?.targets.orEmpty()
            val approvedAction = coordinator.snapshot.value.progress.action
            val removedKeys = approvedTargets.mapTo(HashSet()) { it.key }
            // Also here: the app can have been started again between the question and the answer.
            if (approved && approvedAction.removes()) forgetSaved(removedKeys)
            else if (approvedAction.removes() || approvedAction == MediaAction.Trash(false)) allowSaved(removedKeys)
            // Before anything suspends, so a sync running right now does not record the trash either.
            val held = approved && approvedAction == MediaAction.Trash(true) && trashCanWaitForUndo &&
                bulkCursor == null && favoriteImportCursor == null &&
                // Known by now unless the system answered at once. The index has to pick the stack's new photo.
                trashSplitsStack?.await() != true
            if (held) holdTrash(removedKeys)
            // An undo that was allowed is read below with the other changes; a refused one leaves the items in the trash.
            val undone = if (approvedAction == MediaAction.Trash(false)) {
                if (approved) releaseHeldTrash(removedKeys) else { settleHeldTrash(removedKeys); emptySet() }
            } else emptySet()
            // Read before the rows change, so the parents are known once the files are gone.
            val emptiedParents = if (approved && ((approvedAction is MediaAction.Trash && approvedAction.enabled) || approvedAction == MediaAction.Delete)) {
                advancedOperations.parentsOf(removedKeys.toList())
            } else {
                emptyList()
            }
            val removals = if (approved) pendingRemovalsFor(approvedAction) else emptyList()
            if (removals.isNotEmpty() && removedKeys.isNotEmpty()) {
                removals.forEach { pending -> pending.update { it + removedKeys } }
                if (pendingLibraryRemovals in removals) dropFromSearchHits(removedKeys)
                // A single request is the whole action; chunked ones keep the selection that drives them.
                if (bulkCursor == null && favoriteImportCursor == null) clearDeviceSelection()
            }
            val snapshot = coordinator.onSystemResult(requestId, approved)
            val writeOwner = if (approvedAction == MediaAction.Write) writeConsentOwner() else null
            if (writeOwner != null) {
                // A batch file write (date, location, rename, XMP): handle the approved chunk; a denial or a cancel ends the batch.
                val keepGoing = if (approved) writeOwner.onChunkApproved(approvedTargets) else { writeOwner.onConsentDenied(); false }
                if (!keepGoing) { abandonSystemAction(); return@launch }
            } else if (approved && approvedAction == MediaAction.Write) {
                if (pendingPathMove != null) applyPathMove(approvedTargets) else applyPendingWriteMutation(approvedTargets.singleOrNull())
            }
            // The row hints run beside the undo offer: the system already approved, so the snackbar
            // must not wait for the database. An undo tapped meanwhile joins this job first.
            // A held move to trash has none: the index hears about it when the undo window ends.
            val rowHints = if (approved && !held) viewModelScope.launch {
                runtime.value?.synchronizer?.applyRowHints(approvedTargets.map { it.key })
                if (undone.isNotEmpty()) heldTrashJournal.remove(undone)
                // An item the index had already recorded as trashed is back only now.
                if (approvedAction == MediaAction.Trash(false)) showUndoneTrashInViewer()
            } else null
            if (approved && approvedAction == MediaAction.Trash(true)) {
                trashHintsJob = rowHints
                // Folder clean-up waits for the undo window; the controller runs it afterwards.
                trashUndo.onChunkApproved(approvedAction, approvedTargets, emptiedParents)
                if (snapshot?.phase == com.librestatic.lightforge.core.mediastore.MediaActionPhase.Complete) trashUndo.onActionFinished()
                // No undo on offer, so nothing would end the wait later.
                if (held && trashUndo.offer.value?.targets?.any { it.key in removedKeys } != true) settleHeldTrash(removedKeys)
            }
            rowHints?.join()
            if (!(approved && approvedAction == MediaAction.Trash(true)) && emptiedParents.isNotEmpty()) {
                advancedOperations.deleteEmptyParents(emptiedParents)
            }
            // Held items stay hidden until settleHeldTrash; an undo shows them again.
            if (removals.isNotEmpty() && removedKeys.isNotEmpty() && !held) releasePendingRemovals(removals, removedKeys)
            if (snapshot?.phase == com.librestatic.lightforge.core.mediastore.MediaActionPhase.ReadyForChunk) {
                when {
                    bulkCursor != null -> stageNextBulkChunk()
                    favoriteImportCursor != null -> stageNextFavoriteImportChunk()
                }
                // Nothing left to stage: the batch has seen every chunk the system will grant.
                if (approvedAction == MediaAction.Write && bulkCursor == null && favoriteImportCursor == null) {
                    if (writeOwner != null) {
                        writeOwner.onActionComplete()
                        // The batch is over: its leftover consent state must not block the next write.
                        abandonSystemAction()
                    } else writeConsentOwner()?.onActionComplete()
                }
            } else if (snapshot?.phase == com.librestatic.lightforge.core.mediastore.MediaActionPhase.Complete) {
                if (approvedAction == MediaAction.Write) writeConsentOwner()?.onActionComplete()
                if (approvedAction == MediaAction.Write) finishPathMove()
                trashUndo.onActionFinished()
                val completedProgress = snapshot.progress
                runtime.value?.activity?.let { activity ->
                    when (val action = completedProgress.action) {
                        is MediaAction.Trash -> activity.record(
                            if (action.enabled) GalleryActivityType.Trashed else GalleryActivityType.Restored,
                            completedProgress.totalSelected,
                        )
                        MediaAction.Delete -> activity.record(
                            GalleryActivityType.Deleted,
                            completedProgress.totalSelected,
                        )
                        else -> Unit
                    }
                }
                val action = completedProgress.action
                if ((action is MediaAction.Trash && action.enabled) || action == MediaAction.Delete) refreshWidget()
                // The heart was set on both sides, so it is done with all of them.
                if (action is MediaAction.Favorite) clearSelection() else clearDeviceSelection()
                bulkCursor = null
                savedStateHandle[BulkStateKey] = null
                favoriteImportCursor = null
                savedStateHandle[FavoriteImportStateKey] = null
            }
        }
    }

    /** The grids an approved action takes its targets out of: trash leaves the library, restore leaves the trash. */
    private fun MediaAction.removes(): Boolean = this == MediaAction.Delete || this == MediaAction.Trash(true)

    private fun pendingRemovalsFor(action: MediaAction): List<MutableStateFlow<Set<MediaKey>>> = when (action) {
        is MediaAction.Trash -> listOf(if (action.enabled) pendingLibraryRemovals else pendingTrashRemovals)
        MediaAction.Delete -> listOf(pendingLibraryRemovals, pendingTrashRemovals)
        else -> emptyList()
    }

    /**
     * The row hints have written the real outcome by now; the pagers reload it shortly after, so
     * the keys are released once that reload has landed. Items the system did not remove come
     * back then, and a later restore is not hidden by a stale entry.
     */
    private fun releasePendingRemovals(removals: List<MutableStateFlow<Set<MediaKey>>>, keys: Set<MediaKey>) {
        viewModelScope.launch {
            delay(PendingRemovalReleaseDelayMillis)
            removals.forEach { pending -> pending.update { it - keys } }
        }
    }

    private suspend fun applyPendingWriteMutation(authorizedTarget: MediaActionTarget?) {
        val mutation = pendingWriteMutation ?: return
        pendingWriteMutation = null
        savedStateHandle[WriteMutationStateKey] = null
        if (authorizedTarget == null || authorizedTarget.key != mutation.key || authorizedTarget.kind != mutation.kind) {
            mutableShareError.emit(getApplication<Application>().getString(R.string.media_change_mismatch))
            return
        }
        runCatching {
            withContext(Dispatchers.IO) {
                val resolver = getApplication<Application>().contentResolver
                when (mutation) {
                    is PendingWriteMutation.Rename -> {
                        // Another file may have taken the name while the person was asked to allow the change.
                        ScopedMediaOperations.requireFreeName(resolver, authorizedTarget, mutation.displayName)
                        ScopedMediaOperations.rename(resolver, authorizedTarget, mutation.displayName)
                    }
                }
            }
        }.onFailure {
            android.util.Log.w("GalleryViewModel", "The change was not made: ${it.javaClass.simpleName}")
            mutableShareError.emit(getApplication<Application>().getString(writeFailureMessage(it)))
        }
    }

    /** The viewer header reads the open item's snapshot, which the library sync replaces only later. */
    private fun showRepairedDateInViewer(key: MediaKey, dateTakenMillis: Long) {
        mutableCurrentMedia.value?.takeIf { it.key == key }?.let {
            mutableCurrentMedia.value = it.copy(timelineSortMillis = dateTakenMillis)
        }
        mutableViewerState.value = mutableViewerState.value.let { viewer ->
            viewer.copy(items = viewer.items.map { if (it.key == key) it.copy(timelineSortMillis = dateTakenMillis) else it })
        }
    }

    /**
     * Saves the frame of a public library video at [positionMs] as a JPEG next to the video, with the
     * video's date taken (+ position) and GPS. Result arrives on [savedVideoFrame]. Not for private album videos.
     */
    fun saveVideoFrame(media: TimelineMedia, positionMs: Long) {
        if (media.kind != MediaKind.Video || media.isHiddenOverlay) return
        launchVideoFrameSave(media, null, positionMs)
    }

    /**
     * Same as [saveVideoFrame] for the open video editor's source at [positionMs] (source time).
     * The editor stays open. A source that is not library media is saved to Pictures/Lightforge.
     */
    fun saveVideoEditorFrame(positionMs: Long) {
        val source = mutableVideoEditor.value?.source ?: return
        launchVideoFrameSave(source.libraryMedia?.takeIf { !it.isHiddenOverlay }, source, positionMs)
    }

    /** Same as [saveVideoFrame] for a video of a server; the picture goes to Pictures/Lightforge on this device. */
    fun saveServerVideoFrame(source: VideoFrameSource, positionMs: Long) = launchVideoFrameSave(null, null, positionMs, source)

    private fun launchVideoFrameSave(
        media: TimelineMedia?,
        editorSource: EditorMediaSource?,
        positionMs: Long,
        given: VideoFrameSource? = null,
    ) {
        if (videoFrameJob?.isActive == true) return
        videoFrameJob = viewModelScope.launch {
            val application = getApplication<Application>()
            val database = runtime.value?.database
            val result = try {
                val row = media?.let {
                    withContext(Dispatchers.IO) { database?.libraryDao()?.media(it.key.volumeName, it.key.mediaStoreId) }
                }
                val source = when {
                    given != null -> given
                    media != null && row != null -> VideoFrameSource(
                        uri = mediaUri(media),
                        displayName = row.displayName ?: media.displayName ?: "video",
                        volumeName = row.volumeName,
                        relativePath = com.librestatic.lightforge.core.mediastore.frameStillRelativePath(row.relativePath),
                        dateTakenMillis = row.dateTakenMillis ?: row.timelineSortMillis,
                        width = row.width, height = row.height,
                    )
                    media == null && editorSource != null -> VideoFrameSource(
                        uri = editorSource.uri,
                        displayName = editorSource.displayName ?: "video",
                        volumeName = MediaStore.VOLUME_EXTERNAL_PRIMARY,
                        relativePath = com.librestatic.lightforge.core.mediastore.frameStillRelativePath(null),
                        dateTakenMillis = System.currentTimeMillis(),
                        width = editorSource.width, height = editorSource.height,
                    )
                    else -> null
                }
                if (source == null) VideoFrameSaveResult.Failed(null)
                else VideoFrameSaver(application).save(source, positionMs)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                VideoFrameSaveResult.Failed(failure)
            }
            if (result is VideoFrameSaveResult.Saved) {
                refreshLibrary()
                // MediaProvider ignores third-party DATE_TAKEN writes: keep the frame's date locally,
                // like the repaired-date flow. The override needs the library row, which the refresh
                // above creates; the row hint then re-reads the item and applies it.
                val key = result.key
                if (key != null && database != null) {
                    withContext(Dispatchers.IO) {
                        database.libraryDao().media(key.volumeName, key.mediaStoreId)?.let { row ->
                            database.portableTimelineOverrideDao().put(
                                PortableTimelineOverrideEntity(
                                    volumeName = row.volumeName,
                                    mediaStoreId = row.mediaStoreId,
                                    generationAdded = row.generationAdded,
                                    timelineSortMillis = result.dateTakenMillis,
                                    dateTakenMillis = result.dateTakenMillis,
                                ),
                            )
                            runtime.value?.synchronizer?.applyRowHint(key)
                        }
                    }
                }
            }
            mutableSavedVideoFrame.emit(result)
        }
    }

    fun mediaUri(media: TimelineMedia): Uri = media.uri()

    /**
     * The items a slideshow from [source] plays, in the order of the grid they were started from:
     * the whole viewer or album query walked in windows (bounded), or the selection. Falls back to
     * the viewer's loaded window when its query cannot be walked, such as a search.
     */
    internal suspend fun slideshowItems(source: SlideshowSource): List<TimelineMedia> = withContext(Dispatchers.IO) {
        val active = runtime.value ?: return@withContext emptyList()
        suspend fun walk(query: MediaQuery): List<TimelineMedia> {
            val anchor = active.selectionTargets.firstMedia(query) ?: return emptyList()
            return active.viewerMedia.all(query, anchor)
        }
        when (source) {
            is SlideshowSource.Viewer ->
                if (viewerQuery.scope is MediaQuery.Scope.Search) source.fallback
                else runCatching { walk(viewerQuery) }.getOrNull()
                    ?.takeIf { items -> items.any { it.key == source.current.key } }
                    ?: source.fallback
            is SlideshowSource.Album -> walk(albumQuery(source.album.key, source.filter, source.sort))
            SlideshowSource.Selection -> when (val selected = mutableSelection.value) {
                is SelectionSpec.Explicit -> selected.keys.mapNotNull(explicitTargets::get).map { target ->
                    TimelineMedia(target.key, target.kind, 0L, 0L, 0, 0, 0L)
                }
                is SelectionSpec.QueryAll -> walk(selected.querySnapshot).filterNot { it.key in selected.exclusions }
                is SelectionSpec.Everywhere -> walk(selected.device.querySnapshot).filterNot { it.key in selected.device.exclusions }
            }
        }
    }

    /** Decodes one slideshow photo at screen size; the slideshow shows it once it is ready. */
    fun slideshowPhoto(uri: Uri): Flow<PhotoLoadState> = flow {
        val active = runtime.value
        if (active == null) emit(PhotoLoadState.Error(PhotoFailure.CorruptOrUnsupported))
        else emitAll(PhotoViewerPipeline(active.decoder).load(uri, 1_440, 3_120))
    }

    private var verifiedRuntime: GalleryRuntime? = null
    private var searchIndexVerified = false

    /**
     * Applies journalled changes to the search index. The document count is compared with the
     * library once per process, after the first drain that leaves the journal empty; a mismatch
     * or any index failure rebuilds the index from scratch.
     */
    private suspend fun syncSearchIndex(active: GalleryRuntime, verifyCount: Boolean) {
        val result = active.searchIndex.synchronize(verifyCount) { reason ->
            Log.i(LibraryLogTag, "Rebuilding search index: $reason")
            mutableLibraryMaintenance.value = LibraryMaintenance.SearchIndex
        }
        if (result.rebuildReason != null && mutableLibraryMaintenance.value == LibraryMaintenance.SearchIndex) {
            mutableLibraryMaintenance.value = null
        }
        // A check skipped because new changes were still journalled runs on the next sync.
        if (result.verified) searchIndexVerified = true
    }

    /** Drains the search journal soon after library writes settle, never overlapping a rebuild. */
    private fun observeSearchJournal(created: GalleryRuntime) {
        viewModelScope.launch(Dispatchers.IO) {
            created.searchIndex.pendingChangeCount()
                .filter { it > 0 }
                .debounce(1_500)
                .conflate()
                .collect {
                    try {
                        if (mutableEngineState.value == LibraryEngineState.Ready) {
                            syncSearchIndex(created, verifyCount = !searchIndexVerified)
                            mutableSearchIndexReady.value = true
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        Log.w(LibraryLogTag, "Search index update failed", failure)
                    }
                }
        }
    }

    private suspend fun refreshLibrary(
        reconcileUnobservedChanges: Boolean = false,
        invalidateViews: Boolean = false,
    ) {
        // Audio has its own permission: it neither waits for photos and videos nor holds them up.
        runtime.value?.let(::syncAudio)
        refreshVisualLibrary(reconcileUnobservedChanges, invalidateViews)
    }

    private fun syncAudio(active: GalleryRuntime) {
        viewModelScope.launch {
            try {
                val result = active.audio.sync()
                (result as? com.librestatic.lightforge.core.data.AudioSyncResult.Complete)?.failures?.forEach { (volume, failure) ->
                    Log.w(LibraryLogTag, "Reading the audio of $volume failed", failure)
                }
                removeLostAudio(
                    com.librestatic.lightforge.feature.viewer.AppAudioPlayer.get(getApplication<Application>()),
                    active.database.audioDao()::item,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                // The next refresh tries again; photos and videos do not depend on it.
                Log.w(LibraryLogTag, "Audio sync failed", failure)
            }
        }
    }

    private suspend fun refreshVisualLibrary(
        reconcileUnobservedChanges: Boolean,
        invalidateViews: Boolean,
    ): Unit = refreshMutex.withLock {
        val active = runtime.value ?: return@withLock
        if (access.value.images == com.librestatic.lightforge.core.model.GrantLevel.None &&
            access.value.videos == com.librestatic.lightforge.core.model.GrantLevel.None
        ) {
            mutableEngineState.value = LibraryEngineState.PermissionRequired
            return@withLock
        }
        val previousState = mutableEngineState.value
        // Only a first pass or a state that is not browsable yet announces work. Routine syncs
        // (foreground, MediaStore changes) must not flip a usable library back to "preparing".
        if (verifiedRuntime !== active || previousState != LibraryEngineState.Ready) {
            mutableEngineState.value = LibraryEngineState.Indexing
        }
        try {
            var requiresSearchRebuild = false
            var changedItems = 0L
            val completed = withContext(Dispatchers.IO) {
                val volumes = active.generations.snapshot()
                changedItems += active.synchronizer.hideDisconnectedVolumes(volumes.mapTo(HashSet()) { it.volumeName })
                for (volume in volumes) try {
                    when (val result = active.synchronizer.sync(volume, reconcileUnobservedChanges)) {
                        IncrementalSyncResult.NeedsInitialScan -> {
                            scanVolume(active, volume, "initial scan"); requiresSearchRebuild = true
                        }
                        IncrementalSyncResult.NeedsFullVolumeReconciliation -> {
                            scanVolume(active, volume, "volume reconciliation"); requiresSearchRebuild = true
                        }
                        is IncrementalSyncResult.Complete -> changedItems += result.changedItems
                        is IncrementalSyncResult.PausedPermission -> return@withContext false
                        else -> Unit
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    // A drive pulled out while it was being read is not a failure of the library.
                    val connected = connectedVolumeNames(getApplication())
                    if (connected.isEmpty() || volume.volumeName in connected) throw failure
                    changedItems += active.synchronizer.hideDisconnectedVolumes(connected)
                }
                true
            }
            // Scans, reconciliations, explicit refreshes and the first pass of a runtime reload
            // the timeline and album counts themselves, so a Room notification missed while the
            // first page loaded mid-scan cannot leave the newest days out (V-06).
            // A reconcile pass that changed nothing leaves the views as they are.
            val firstPass = verifiedRuntime !== active
            if (completed && (requiresSearchRebuild || invalidateViews || changedItems > 0 || firstPass)) {
                verifiedRuntime = active
                Log.i(LibraryLogTag, "Invalidating timeline and collections (changed=$changedItems)")
                active.timeline.invalidate()
                active.albums.invalidateSummaries()
            }
            if (completed) mutableEngineState.value = LibraryEngineState.Ready
            if (completed) startMediaDetails(active)
            if (completed && (requiresSearchRebuild || reconcileUnobservedChanges || changedItems > 0)) {
                burstStackSync.requestSync()
            }
            // New or changed photos need duplicates, text, labels and faces too. The system also announces
            // changes that touch no photo; asking for every analysis then only wakes the app for nothing.
            if (completed && (requiresSearchRebuild || firstPass || changedItems > 0)) mlScheduler.onLibraryChanged()
            else if (completed) mlScheduler.resumeLabelRechecks(active.database)
            // The timeline is already usable, so failing maintenance is logged instead of
            // replacing it with the library error screen; the next refresh retries.
            if (completed) try { withContext(Dispatchers.IO) {
                val prefs = getApplication<Application>().getSharedPreferences("search-production", Context.MODE_PRIVATE)
                val needsInitial = prefs.getLong("schema", 0) != com.librestatic.lightforge.core.search.MediaSearchSchema.Version
                val reason = when {
                    needsInitial -> "search schema changed"
                    active.searchIndex.hasInterruptedRebuild() -> "resuming interrupted rebuild"
                    else -> null
                }
                if (reason != null) {
                    // Schema changes start over; an interrupted rebuild resumes from its checkpoint.
                    Log.i(LibraryLogTag, "Rebuilding search index: $reason")
                    mutableLibraryMaintenance.value = LibraryMaintenance.SearchIndex
                    active.searchIndex.rebuild(restart = needsInitial)
                    prefs.edit().putLong("schema", com.librestatic.lightforge.core.search.MediaSearchSchema.Version).commit()
                }
                // Everything else is journalled by database triggers and applied incrementally.
                syncSearchIndex(active, verifyCount = !searchIndexVerified)
                // Moment generation is a resumable Room keyset pass, not a MediaStore scan.
                // Its durable input revision resumes or regenerates after actual candidate
                // changes, including old-dated imports; identical reindexing is a no-op.
                mutableLibraryMaintenance.value = LibraryMaintenance.Moments
                active.moments.generateIfNeeded()
                mutableSearchIndexReady.value = true
            } } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (denied: SecurityException) {
                throw denied
            } catch (failure: Throwable) {
                Log.w(LibraryLogTag, "Library maintenance failed", failure)
            }
            if (!completed) {
                permissions.revalidate()
                mutableEngineState.value = LibraryEngineState.PermissionRequired
            }
        } catch (cancelled: CancellationException) {
            // A cancelled pass must not leave the library announced as preparing forever.
            if (mutableEngineState.value == LibraryEngineState.Indexing) mutableEngineState.value = previousState
            throw cancelled
        } catch (_: SecurityException) {
            permissions.revalidate()
            mutableEngineState.value = LibraryEngineState.PermissionRequired
        } catch (_: Throwable) {
            mutableEngineState.value = LibraryEngineState.Error
        } finally {
            mutableLibraryMaintenance.value = null
        }
    }

    /**
     * Second indexing phase: opens the files pages were indexed without, newest first, in the background.
     * It takes no refresh lock (its writes are guarded by generation) and never delays Ready.
     */
    private fun startMediaDetails(active: GalleryRuntime) {
        if (mediaDetailsJob?.isActive == true) return
        mediaDetailsJob = viewModelScope.launch(Dispatchers.IO) {
            mutableMediaDetailsRunning.value = true
            try {
                active.mediaProber.run()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                Log.w(LibraryLogTag, "Reading media details failed", failure)
            } finally {
                mutableMediaDetailsRunning.value = false
            }
        }
    }

    private suspend fun scanVolume(active: GalleryRuntime, volume: VolumeGeneration, reason: String) {
        // A scan rewrites the timeline, so even an already-browsable library shows it.
        mutableEngineState.value = LibraryEngineState.Indexing
        Log.i(LibraryLogTag, "Scan start: ${volume.volumeName} ($reason) generation=${volume.generation}")
        active.scanner.scan(volume)
        Log.i(LibraryLogTag, "Scan complete: ${volume.volumeName} generation=${volume.generation}")
    }

    override fun onCleared() {
        mediaDetailsJob?.cancel()
        mutableLocalSharingController.value?.close()
        ownSyncController.close()
        offlinePlacesController.close()
        mutableRemoteBackupController.value?.close()
        backupTaskController.close()
        userHardwareLease?.let(UserHardwareWorkloadGate::release)
        semanticSearchEngine?.close()
        semanticModelManager?.close()
        releasePhotoInpainting()
        runtime.value?.let {
            it.monitor?.close()
            it.thumbnails.close()
            it.searchIndex.close()
        }
    }

    private fun createRuntime(context: Context): GalleryRuntime {
        val database = GalleryDatabaseFactory.open(context)
        val reader = MediaStoreReader(context.contentResolver)
        val generations = MediaStoreGenerationProbe(context)
        val store = com.librestatic.lightforge.core.data.HeldTrashIndexStore(RoomMediaIndexStore(database.libraryDao()))
        val maxCache = context.getSystemService(ActivityManager::class.java).memoryClass
            .toLong().times(1024 * 1024).div(8)
            .coerceIn(16L * 1024 * 1024, 64L * 1024 * 1024)
        val decoder = NativeImageDecoder(context)
        val motionKeyFrames = com.librestatic.lightforge.core.data.MotionKeyFrameRepository(context, database)
        val thumbnailFactory = { motionThumbnailLoader(context, decoder, maxCache, motionKeyFrames, launchView.pictures, servers = { serverPhotos.loader }) }
        val archive = GalleryArchiveRepository(database)
        val serverItems = ServerItemsRepository(database)
        return GalleryRuntime(
            database = database,
            timeline = GalleryTimelineRepository(database),
            scanner = InitialMediaScanner(reader, store, { permissions.access.value }),
            synchronizer = IncrementalMediaSynchronizer(
                reader, store, { permissions.access.value }, refreshMutex = refreshMutex,
                fileStillExists = { volume, relativePath, displayName ->
                    advancedStorage.absolutePathOf(volume, relativePath, displayName)
                        ?.let { path -> java.io.File(path).exists() } == true
                },
                volumeConnected = { volume -> connectedVolumeNames(context).let { it.isEmpty() || volume in it } },
            ),
            indexStore = store,
            generations = generations,
            audio = com.librestatic.lightforge.core.data.AudioSynchronizer(
                source = com.librestatic.lightforge.core.mediastore.AudioStoreReader(context.contentResolver),
                dao = database.audioDao(),
                canReadAudio = {
                    permissions.revalidateAudio() == com.librestatic.lightforge.core.model.GrantLevel.Full
                },
                volumes = generations::snapshot,
            ),
            thumbnails = thumbnailFactory(),
            motionKeyFrames = motionKeyFrames,
            thumbnailFactory = thumbnailFactory,
            organizationBackup = GalleryOrganizationBackupAdapter(context, database),
            decoder = decoder,
            albums = GalleryAlbumRepository(database),
            trash = GalleryTrashRepository(database),
            archive = archive,
            serverItems = serverItems,
            marks = LibraryMarks(archive, serverItems),
            activity = GalleryActivityRepository(database),
            highlights = GalleryHighlightsRepository(database),
            queryMedia = GalleryQueryMediaRepository(database),
            metadata = MediaMetadataRepository(context.contentResolver, database),
            selectionTargets = RoomSelectionTargetSource(database),
            viewerMedia = RoomViewerMediaSource(database),
            searchIndex = GallerySearchIndexRepository(context, database),
            moments = MomentRepository(database),
            mediaProber = com.librestatic.lightforge.core.data.PendingMediaProber(
                com.librestatic.lightforge.core.data.RoomPendingProbeStore(database.libraryDao()),
                com.librestatic.lightforge.core.mediastore.MediaFileProber(context.contentResolver),
                volumeConnected = { volume -> connectedVolumeNames(context).let { it.isEmpty() || volume in it } },
            ),
        )
    }

    private fun coordinator(snapshot: MediaActionSnapshot) = MediaStoreActionCoordinator(
        getApplication<Application>().contentResolver,
        snapshot,
        persist = { state ->
            mutableSystemAction.value = state
            savedStateHandle[ActionStateKey] = state
        },
    )

    private fun TimelineMedia.uri(): Uri = ContentUris.withAppendedId(
        when (com.librestatic.lightforge.core.model.MislabelledMedia.indexKind(key.volumeName, key.mediaStoreId, kind)) {
            MediaKind.Image -> MediaStore.Images.Media.getContentUri(key.volumeName)
            MediaKind.Video -> MediaStore.Video.Media.getContentUri(key.volumeName)
        },
        key.mediaStoreId,
    )

    private fun MediaActionTarget.uri(): Uri = ContentUris.withAppendedId(
        when (com.librestatic.lightforge.core.model.MislabelledMedia.indexKind(key.volumeName, key.mediaStoreId, kind)) {
            MediaKind.Image -> MediaStore.Images.Media.getContentUri(key.volumeName)
            MediaKind.Video -> MediaStore.Video.Media.getContentUri(key.volumeName)
        },
        key.mediaStoreId,
    )

    private fun mediaMime(kind: MediaKind) = if (kind == MediaKind.Image) "image/*" else "video/*"

    private fun albumQuery(key: AlbumKey, filter: AlbumMediaFilter, sort: AlbumSort) = folderQuery(
        when (key) {
            is AlbumKey.Physical -> MediaQuery.Scope.PhysicalAlbum(key.volumeName, key.bucketId)
            is AlbumKey.Virtual -> MediaQuery.Scope.VirtualAlbum(key.albumId)
        },
        filter,
        sort,
    )

    /** The viewer query of a grid that lists [scope] with [filter] and [sort], so swiping follows the grid. */
    private fun folderQuery(scope: MediaQuery.Scope, filter: AlbumMediaFilter, sort: AlbumSort) = MediaQuery(
        scope = scope,
        kindFilter = when (filter) {
            AlbumMediaFilter.All -> MediaQuery.KindFilter.ImagesAndVideos
            AlbumMediaFilter.Images -> MediaQuery.KindFilter.Images
            AlbumMediaFilter.Videos -> MediaQuery.KindFilter.Videos
        },
        sort = if (sort.ascending) MediaQuery.Sort.OldestFirst else MediaQuery.Sort.NewestFirst,
        sortField = when (sort) {
            AlbumSort.NameAscending, AlbumSort.NameDescending -> MediaQuery.SortField.Name
            AlbumSort.NameExactAscending, AlbumSort.NameExactDescending -> MediaQuery.SortField.NameExact
            AlbumSort.PathAscending, AlbumSort.PathDescending -> MediaQuery.SortField.Path
            AlbumSort.SizeAscending, AlbumSort.SizeDescending -> MediaQuery.SortField.Size
            AlbumSort.NewestFirst, AlbumSort.OldestFirst -> MediaQuery.SortField.DateTaken
            AlbumSort.ModifiedNewest, AlbumSort.ModifiedOldest -> MediaQuery.SortField.DateModified
            AlbumSort.Random -> MediaQuery.SortField.Random
        },
        shuffleSeed = if (sort == AlbumSort.Random) AlbumShuffle.seed.value else 0,
        grouping = MediaQuery.Grouping.None,
        archiveMode = MediaQuery.ArchiveMode.Include,
    )

    private fun currentLibraryQuery(): MediaQuery {
        val library = gallerySettings.value.library
        return MediaQuery(
            kindFilter = when (library.filter) {
                com.librestatic.lightforge.core.preferences.LibraryFilter.All -> MediaQuery.KindFilter.ImagesAndVideos
                com.librestatic.lightforge.core.preferences.LibraryFilter.Images -> MediaQuery.KindFilter.Images
                com.librestatic.lightforge.core.preferences.LibraryFilter.Videos -> MediaQuery.KindFilter.Videos
                com.librestatic.lightforge.core.preferences.LibraryFilter.Animated -> MediaQuery.KindFilter.Animated
                com.librestatic.lightforge.core.preferences.LibraryFilter.Raw -> MediaQuery.KindFilter.Raw
            },
            extraKinds = library.extraFilters.mapNotNullTo(HashSet()) {
                when (it) {
                    com.librestatic.lightforge.core.preferences.LibraryFilter.Images -> MediaQuery.KindFilter.Images
                    com.librestatic.lightforge.core.preferences.LibraryFilter.Videos -> MediaQuery.KindFilter.Videos
                    com.librestatic.lightforge.core.preferences.LibraryFilter.Animated -> MediaQuery.KindFilter.Animated
                    com.librestatic.lightforge.core.preferences.LibraryFilter.Raw -> MediaQuery.KindFilter.Raw
                    com.librestatic.lightforge.core.preferences.LibraryFilter.All -> null
                }
            },
            sort = if (library.ascending) MediaQuery.Sort.OldestFirst else MediaQuery.Sort.NewestFirst,
            sortField = when (library.sort) {
                com.librestatic.lightforge.core.preferences.LibrarySort.DateTaken -> MediaQuery.SortField.DateTaken
                com.librestatic.lightforge.core.preferences.LibrarySort.DateModified -> MediaQuery.SortField.DateModified
                com.librestatic.lightforge.core.preferences.LibrarySort.Name -> MediaQuery.SortField.Name
                com.librestatic.lightforge.core.preferences.LibrarySort.NameExact -> MediaQuery.SortField.NameExact
                com.librestatic.lightforge.core.preferences.LibrarySort.Path -> MediaQuery.SortField.Path
                com.librestatic.lightforge.core.preferences.LibrarySort.Random -> MediaQuery.SortField.Random
                com.librestatic.lightforge.core.preferences.LibrarySort.Size -> MediaQuery.SortField.Size
            },
            shuffleSeed = library.shuffleSeed,
            grouping = when (library.grouping) {
                com.librestatic.lightforge.core.preferences.LibraryGrouping.Day -> MediaQuery.Grouping.Day
                com.librestatic.lightforge.core.preferences.LibraryGrouping.Month -> MediaQuery.Grouping.Month
                com.librestatic.lightforge.core.preferences.LibraryGrouping.Year -> MediaQuery.Grouping.Year
                com.librestatic.lightforge.core.preferences.LibraryGrouping.None -> MediaQuery.Grouping.None
            },
            folderMode = if (library.folderSelectionMode == com.librestatic.lightforge.core.preferences.FolderSelectionMode.OnlyIncluded) {
                MediaQuery.FolderMode.OnlyIncluded
            } else MediaQuery.FolderMode.AllExceptExcluded,
            folderRules = library.folderRules,
        )
    }

    private fun beginQueryAction(selection: SelectionSpec.QueryAll, action: MediaAction) {
        viewModelScope.launch {
            val source = runtime.value?.selectionTargets ?: return@launch
            val total = (source.count(selection.querySnapshot) - selection.exclusions.size).coerceAtLeast(0)
            if (total == 0L) return@launch
            val coordinator = coordinator(MediaActionReducer.start(action, total))
            currentSystemCoordinator = coordinator
            bulkCursor = BulkCursor(selection, action, null).also { savedStateHandle[BulkStateKey] = it }
            stageNextBulkChunk()
        }
    }

    private suspend fun beginFavoriteImport(targets: List<MediaActionTarget>) =
        beginChunkedTargetsAction(targets, MediaAction.Favorite(true))

    /** Stages an explicit target list through the favorite-import cursor, which is action-agnostic. */
    private suspend fun beginChunkedTargetsAction(targets: List<MediaActionTarget>, action: MediaAction) {
        if (targets.isEmpty()) return
        currentSystemCoordinator = coordinator(MediaActionReducer.start(action, targets.size.toLong()))
        favoriteImportCursor = FavoriteImportCursor(ArrayList(targets)).also {
            savedStateHandle[FavoriteImportStateKey] = it
        }
        stageNextFavoriteImportChunk()
    }

    private suspend fun stageNextFavoriteImportChunk() {
        val cursor = favoriteImportCursor ?: return
        if (!systemCoordinatorReadyForChunk()) return
        val chunk = cursor.remaining.take(MediaActionReducer.MaxChunkSize)
        if (chunk.isEmpty()) {
            val coordinator = currentSystemCoordinator ?: return
            val finished = MediaActionReducer.failUnresolvedRemainder(coordinator.snapshot.value)
            currentSystemCoordinator = coordinator(finished)
            favoriteImportCursor = null
            savedStateHandle[FavoriteImportStateKey] = null
            return
        }
        favoriteImportCursor = FavoriteImportCursor(ArrayList(cursor.remaining.drop(chunk.size))).also {
            savedStateHandle[FavoriteImportStateKey] = it
        }
        stageSystemChunk(chunk)
    }

    // Checked before a cursor advances, so a stale duplicate callback neither skips nor re-stages a chunk.
    private fun systemCoordinatorReadyForChunk() = currentSystemCoordinator?.snapshot?.value?.phase ==
        com.librestatic.lightforge.core.mediastore.MediaActionPhase.ReadyForChunk

    /** A request-creation failure is already recorded as RequestFailed; it must not crash the scope. */
    private suspend fun stageSystemChunk(targets: List<MediaActionTarget>) {
        val coordinator = currentSystemCoordinator ?: return
        runCatching { coordinator.stageChunk(targets) }.getOrNull()?.let { mutableActionLaunches.emit(it) }
    }

    private suspend fun stageNextBulkChunk() {
        val cursor = bulkCursor ?: return
        if (!systemCoordinatorReadyForChunk()) return
        val source = runtime.value?.selectionTargets ?: return
        var after = cursor.afterExclusive
        while (true) {
            val page = source.page(cursor.selection.querySnapshot, after, 500)
            if (page.isEmpty()) {
                val coordinator = currentSystemCoordinator ?: return
                val finished = MediaActionReducer.failUnresolvedRemainder(coordinator.snapshot.value)
                currentSystemCoordinator = coordinator(finished)
                bulkCursor = null
                savedStateHandle[BulkStateKey] = null
                return
            }
            after = page.last().key
            bulkCursor = cursor.copy(afterExclusive = after).also { savedStateHandle[BulkStateKey] = it }
            val targets = page.filterNot { it.key in cursor.selection.exclusions }
            if (targets.isNotEmpty()) {
                stageSystemChunk(targets)
                return
            }
        }
    }

    private fun loadExternalPhoto(uri: Uri) {
        photoJob?.cancel()
        photoJob = viewModelScope.launch {
            PhotoViewerPipeline(NativeImageDecoder(getApplication<Application>().contentResolver))
                .load(uri, 1_440, 3_120).collect { mutableExternalPhotoState.value = it }
        }
    }

    private fun revalidateExternalGrant() {
        val current = mutableExternalMedia.value ?: return
        val restoring = externalVideoDraftIsRestoring(pendingRestoredExternalVideoEditor ?: externalVideoEditorSnapshot,
            mutableVideoEditorSessionId.value, mutableVideoEditorOpening.value, current.uri.toString())
        if (restoring || mutableVideoEditor.value?.let { it.source.uri == current.uri && it.externalAccessBlocked } == true) {
            // A blocked/restoring editor only checks the original after explicit Retry.
            mutableExternalMedia.value = current.copy(available = false)
            return
        }
        val available = canOpen(current.uri)
        mutableExternalMedia.value = current.copy(available = available)
        mutableVideoEditor.value?.takeIf { it.source.libraryMedia == null && it.source.uri == current.uri }
            ?.let { session ->
                if (externalVideoAccessBlocked(session.externalAccessBlocked, available, explicitRetry = false)) {
                    blockExternalVideoAccess(session.id)
                }
            }
        if (available && current.kind == MediaKind.Image && mutableExternalPhotoState.value == null) {
            loadExternalPhoto(current.uri)
        }
    }

    /** Fresh preflight before enqueuing work; restored grants never implicitly resume a blocked editor. */
    private fun canUseExternalVideoSource(session: VideoEditorSession): Boolean {
        if (session.source.libraryMedia != null) return true
        val readable = !session.externalAccessBlocked && canOpen(session.source.uri)
        if (!externalVideoAccessBlocked(session.externalAccessBlocked, readable, explicitRetry = false)) return true
        blockExternalVideoAccess(session.id)
        return false
    }

    private fun blockExternalVideoAccess(sessionId: String) {
        val session = mutableVideoEditor.value?.takeIf { it.id == sessionId } ?: return
        mutableVideoEditor.value = session.copy(externalAccessBlocked = true)
        // Keep recipe, identity and undo/redo. Disposing the gated UI releases video and music players.
        cancelVideoAnnotationTracking()
        cancelVideoEditorExport()
    }

    fun retryExternalVideoAccess() {
        val session = mutableVideoEditor.value?.takeIf {
            it.externalAccessBlocked && !it.externalAccessChecking && it.source.libraryMedia == null
        } ?: return
        mutableVideoEditor.value = session.copy(externalAccessChecking = true)
        externalVideoAccessJob = viewModelScope.launch {
            try {
                val proof = withContext(Dispatchers.IO) {
                    externalVideoFingerprint {
                        requireNotNull(getApplication<Application>().contentResolver.openInputStream(session.source.uri))
                    }
                }
                val current = mutableVideoEditor.value?.takeIf { it.id == session.id } ?: return@launch
                val expected = current.externalRecoverySource
                val matches = expected == null || (expected.sha256 == proof.sha256 && expected.sizeBytes == proof.sizeBytes)
                val assetsAvailable = withContext(Dispatchers.IO) {
                    val music = current.recipe.musicUri
                    (music == null || canOpen(music)) && canOpen(current.source.uri)
                }
                val lutId = current.recipe.colorGrade.lut.customId
                val lut = lutId?.let { id -> runtime.value?.let { active ->
                    withContext(Dispatchers.IO) { runCatching { lutRepository(active).load(id) }.getOrNull() }
                } }
                val latest = mutableVideoEditor.value?.takeIf { it.id == session.id } ?: return@launch
                if (latest.recipe != current.recipe) {
                    mutableVideoEditor.value = latest.copy(externalAccessChecking = false)
                    return@launch
                }
                val available = matches && assetsAvailable && (lutId == null || lut != null)
                mutableVideoEditor.value = latest.copy(
                    externalAccessChecking = false, externalAccessBlocked = !available, externalSourceChanged = !matches,
                    content = latest.content.copy(activeCustomLut = if (available) lut else latest.content.activeCustomLut),
                )
                mutableExternalMedia.value?.takeIf { it.uri == current.source.uri }?.let {
                    mutableExternalMedia.value = it.copy(available = available)
                }
                captureVideoEditorRecovery()
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) {
                mutableVideoEditor.value?.takeIf { it.id == session.id }?.let {
                    mutableVideoEditor.value = it.copy(externalAccessChecking = false, externalAccessBlocked = true)
                }
            }
        }
    }

    private fun probeExternalMedia(media: ExternalMedia): ExternalMedia {
        val resolver = getApplication<Application>().contentResolver
        var displayName: String? = media.displayName
        var sizeBytes = media.sizeBytes
        runCatching {
            resolver.query(media.uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        displayName = cursor.getString(0)
                        if (!cursor.isNull(1)) sizeBytes = cursor.getLong(1)
                    }
                }
        }
        var width = media.width
        var height = media.height
        var duration = media.durationMillis
        if (media.kind == MediaKind.Image) {
            runCatching {
                resolver.openInputStream(media.uri)?.use { input ->
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeStream(input, null, options)
                    width = options.outWidth.coerceAtLeast(0)
                    height = options.outHeight.coerceAtLeast(0)
                }
            }
        } else {
            runCatching {
                MediaMetadataRetriever().use { retriever ->
                    retriever.setDataSource(getApplication<Application>(), media.uri)
                    width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    if (rotation % 180 != 0) {
                        val unrotatedWidth = width
                        width = height
                        height = unrotatedWidth
                    }
                }
            }
        }
        return media.copy(
            displayName = displayName,
            sizeBytes = sizeBytes,
            width = width,
            height = height,
            durationMillis = duration,
            metadataReady = true,
        )
    }

    private fun canOpen(uri: Uri): Boolean = runCatching {
        getApplication<Application>().contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
    }.getOrDefault(false)

    private fun MediaItemEntity.matchesBackupRecord(
        record: FavoriteBackupRecord,
        requireIdentityConfidence: Boolean,
    ): Boolean {
        val kind = if (mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO) "video" else "image"
        if (kind != record.mediaKind) return false
        if (!requireIdentityConfidence) return true
        val matchingSignals = listOf(
            sizeBytes == record.sizeBytes,
            displayName == record.displayName,
            mimeType == record.mimeType,
            relativePath == record.relativePath,
        ).count { it }
        return matchingSignals >= 2
    }

    private fun MediaItemEntity.toActionTarget() = MediaActionTarget(
        key = MediaKey(volumeName, mediaStoreId),
        kind = if (mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO) MediaKind.Video else MediaKind.Image,
    )


    private data class BulkCursor(
        val selection: SelectionSpec.QueryAll,
        val action: MediaAction,
        val afterExclusive: com.librestatic.lightforge.core.model.MediaKey?,
    ) : java.io.Serializable

    private data class FavoriteImportCursor(
        val remaining: ArrayList<MediaActionTarget>,
    ) : java.io.Serializable

    private sealed interface PendingWriteMutation : java.io.Serializable {
        val key: MediaKey
        val kind: MediaKind

        data class Rename(
            override val key: MediaKey,
            override val kind: MediaKind,
            val displayName: String,
        ) : PendingWriteMutation
    }

    data class ExternalMedia(
        val uri: Uri,
        val mimeType: String?,
        override val kind: MediaKind,
        val editMode: Boolean,
        val available: Boolean,
        override val displayName: String? = null,
        val sizeBytes: Long = 0L,
        override val width: Int = 0,
        override val height: Int = 0,
        override val durationMillis: Long = 0,
        override val timelineSortMillis: Long = System.currentTimeMillis(),
        val metadataReady: Boolean = false,
    ) : ViewerMedia {
        override val viewerId: String get() = "external:$uri"
        override val mediaKey: MediaKey? get() = null
        override val generationModified: Long get() = 0
        override val isFavorite: Boolean get() = false
    }

    private companion object {
        const val CreationStateKey = "local_creation_ui_v1"
        const val SelectedMomentStateKey = "selected_moment_id"
        const val ActionStateKey = "media_action_state"
        const val AlbumFromCleanupKey = "album_opened_from_cleanup"
        const val WidgetRefreshDebounceMillis = 1_500L
        const val PendingRemovalReleaseDelayMillis = 2_000L
        const val BulkStateKey = "bulk_action_state"
        const val FavoriteImportStateKey = "favorite_import_state"
        const val WriteMutationStateKey = "pending_write_mutation"
        const val DateEditStateKey = "pending_date_edit"
        const val GeoEditStateKey = "pending_geo_edit"
        const val PathMoveStateKey = "pending_path_move"
        const val ViewerWindowRadius = 80
        const val ViewerWindowRefreshThreshold = 12
        const val AnnotationEraserRadius = 0.028f
        const val PersonMemberPageSize = 200
        const val PetIdentityEtaSamples = 500
        const val PersonSearchLimit = 10_000
        const val CleanupGroupLimit = 50
        const val CleanupStorageFolderLimit = 5
        const val CleanupPreviewLimit = 30
    }
}

private const val SelectionShareLimit = 500

/** Serialises library refreshes across every GalleryViewModel instance in the process. */
private val processWideRefreshMutex = Mutex()
