package com.librestatic.lightforge.core.preferences

import com.librestatic.lightforge.core.model.AudioKind
import java.io.Serializable

data class GallerySettings(
    val schemaVersion: Int = CurrentSchemaVersion,
    val library: LibrarySettings = LibrarySettings(),
    val playback: PlaybackSettings = PlaybackSettings(),
    val gestures: GestureSettings = GestureSettings(),
    val thumbnails: ThumbnailSettings = ThumbnailSettings(),
    val operations: OperationSettings = OperationSettings(),
    val security: SecuritySettings = SecuritySettings(),
    val analysis: AnalysisSettings = AnalysisSettings(),
    val appearance: AppearanceSettings = AppearanceSettings(),
    val slideshow: SlideshowSettings = SlideshowSettings(),
    val audio: AudioSettings = AudioSettings(),
    val navigationPanel: NavigationPanelSettings = NavigationPanelSettings(),
) {
    companion object {
        const val CurrentSchemaVersion = 5
    }
}

/** [Name] reads numbers by value ("IMG 2" before "IMG 10"); [NameExact] goes character by character. */
enum class LibrarySort { DateTaken, DateModified, Name, NameExact, Path, Size, Random }
enum class LibraryFilter { All, Images, Videos, Animated, Raw }
enum class LibraryGrouping { Day, Month, Year, None }
enum class FolderSelectionMode { AllExceptExcluded, OnlyIncluded }

/** The kinds Photos lists: the primary filter and the extra ones; empty means everything. */
fun LibrarySettings.activeFilters(): Set<LibraryFilter> =
    if (filter == LibraryFilter.All) emptySet() else setOf(filter) + extraFilters.filterNot { it == LibraryFilter.All }

/**
 * Toggles [kind] in the multi-select type filter. Choosing All clears it; removing the last kind
 * returns to All; the first kind chosen stays the primary [LibrarySettings.filter].
 */
fun LibrarySettings.withFilterToggled(kind: LibraryFilter): LibrarySettings {
    if (kind == LibraryFilter.All) return copy(filter = LibraryFilter.All, extraFilters = emptySet())
    val next = activeFilters().let { if (kind in it) it - kind else it + kind }
    val primary = next.firstOrNull() ?: return copy(filter = LibraryFilter.All, extraFilters = emptySet())
    return copy(filter = primary, extraFilters = next - primary)
}

data class LibrarySettings(
    val sort: LibrarySort = LibrarySort.DateTaken,
    val ascending: Boolean = false,
    val filter: LibraryFilter = LibraryFilter.All,
    /** More kinds shown together with [filter] (the Photos type chips are multi-select); always empty while [filter] is All. */
    val extraFilters: Set<LibraryFilter> = emptySet(),
    val grouping: LibraryGrouping = LibraryGrouping.Day,
    val folderSelectionMode: FolderSelectionMode = FolderSelectionMode.AllExceptExcluded,
    val folderRules: Map<FolderSelectionTarget, Boolean> = emptyMap(),
    val collectionOrder: List<String> = emptyList(),
    val hiddenCollections: Set<String> = emptySet(),
    /** Album side panel visibility; null follows the window-size default. */
    val albumSidePanelOpen: Boolean? = null,
    /** Camera bursts (name and timestamp based) become saved stacks on their own. */
    val groupBurstsAutomatically: Boolean = true,
    /** Posts a "Import photos" notification when a camera is plugged in; off by default. */
    val offerImportOnCameraConnect: Boolean = false,
    /** Which shuffle [LibrarySort.Random] shows, so the order holds until it is chosen again; 0 in every other order. */
    val shuffleSeed: Long = 0,
)

/** Orders the library by [sort]; choosing [LibrarySort.Random], even again, shuffles anew. */
fun LibrarySettings.withSort(sort: LibrarySort, ascending: Boolean = this.ascending): LibrarySettings = copy(
    sort = sort,
    ascending = ascending,
    shuffleSeed = if (sort == LibrarySort.Random) kotlin.random.Random.nextLong(1, Long.MAX_VALUE) else 0,
)

sealed interface FolderSelectionTarget : Serializable {
    val volumeName: String

    data class Path(
        override val volumeName: String,
        val relativePath: String,
    ) : FolderSelectionTarget {
        init {
            require(volumeName.isNotBlank())
            require(relativePath.isNotBlank() && relativePath.endsWith('/'))
        }
    }

    data class Bucket(
        override val volumeName: String,
        val bucketId: Long,
    ) : FolderSelectionTarget {
        init { require(volumeName.isNotBlank()) }
    }
}

object FolderSelectionPolicy {
    fun normalizeRelativePath(value: String?): String? {
        val segments = value
            ?.replace('\\', '/')
            ?.split('/')
            ?.filter(String::isNotBlank)
            .orEmpty()
        return segments.takeIf(List<String>::isNotEmpty)?.joinToString(separator = "/", postfix = "/")
    }

    fun isSelected(
        defaultSelected: Boolean,
        rules: Map<FolderSelectionTarget, Boolean>,
        volumeName: String,
        bucketId: Long,
        relativePath: String?,
    ): Boolean {
        rules[FolderSelectionTarget.Bucket(volumeName, bucketId)]?.let { return it }
        val normalizedPath = normalizeRelativePath(relativePath) ?: return defaultSelected
        return rules.asSequence()
            .mapNotNull { (target, selected) ->
                val path = target as? FolderSelectionTarget.Path ?: return@mapNotNull null
                if (path.volumeName == volumeName && normalizedPath.startsWith(path.relativePath)) {
                    path.relativePath.length to selected
                } else null
            }
            .maxByOrNull { it.first }
            ?.second
            ?: defaultSelected
    }

}

/**
 * Includes or excludes the folder at [relativePath] and everything below it: the rules of the folder
 * itself and of its sub-folders are replaced by one path rule, so a more specific rule set before no
 * longer overrides it.
 */
fun GallerySettings.withFolderPathSelected(volumeName: String, relativePath: String, selected: Boolean): GallerySettings {
    val path = FolderSelectionPolicy.normalizeRelativePath(relativePath) ?: return this
    val retained = library.folderRules.filterKeys { target ->
        target !is FolderSelectionTarget.Path || target.volumeName != volumeName || !target.relativePath.startsWith(path)
    }
    return copy(library = library.copy(folderRules = retained + (FolderSelectionTarget.Path(volumeName, path) to selected)))
}

internal fun migrateLegacyFolderRules(
    mode: FolderSelectionMode,
    included: Set<String>,
    excluded: Set<String>,
): Map<FolderSelectionTarget, Boolean> = buildMap {
    included.mapNotNull(GalleryFolderToken::decode).forEach { (volume, bucket) ->
        put(FolderSelectionTarget.Bucket(volume, bucket), true)
    }
    excluded.mapNotNull(GalleryFolderToken::decode).forEach { (volume, bucket) ->
        val target = FolderSelectionTarget.Bucket(volume, bucket)
        if (mode == FolderSelectionMode.AllExceptExcluded || target !in this) put(target, false)
    }
}

object GalleryFolderToken {
    fun encode(volumeName: String, bucketId: Long): String = "$volumeName|$bucketId"

    fun decode(token: String): Pair<String, Long>? {
        val separator = token.lastIndexOf('|')
        if (separator <= 0 || separator == token.lastIndex) return null
        return token.substring(0, separator) to (token.substring(separator + 1).toLongOrNull() ?: return null)
    }
}

data class PlaybackSettings(
    val autoplayVideos: Boolean = true,
    val startVideosMuted: Boolean = true,
    val loopVideos: Boolean = false,
    val rememberVideoPosition: Boolean = true,
    val maximumBrightness: Boolean = false,
    /** Show Ultra HDR photos with their gain map in the viewer (HDR window mode on capable screens). */
    val viewerHdrPhotos: Boolean = true,
    /** Look around photo spheres by moving the phone (rotation vector sensor); off until the user turns it on. */
    val sphereGyro: Boolean = false,
    val videoScrubbingMode: VideoScrubbingMode = VideoScrubbingMode.Filmstrip,
    val frameInterpolationEngine: FrameInterpolationEngine = FrameInterpolationEngine.Automatic,
    /** Speed chosen in the viewer's speed picker; applies to every video until changed. */
    val videoPlaybackSpeed: Float = 1f,
    /** Enter picture-in-picture automatically when leaving the app while a video plays. */
    val autoPictureInPicture: Boolean = true,
    /** Keep a playing video's audio going (with a media notification) after leaving the app or turning the screen off. */
    val backgroundAudio: Boolean = false,
    /** Offer casting photos and videos to DLNA/UPnP TVs from the viewer. */
    val castToTv: Boolean = true,
    /** Audio language picked last (or set in Settings); [TrackLanguages.None] keeps the file's default track. */
    val preferredAudioLanguage: String = TrackLanguages.None,
    /** Subtitle language picked last (or set in Settings); [TrackLanguages.None] keeps subtitles off. */
    val preferredSubtitleLanguage: String = TrackLanguages.None,
) {
    companion object {
        /** Speeds offered by the viewer's playback speed picker, slowest first. */
        val PlaybackSpeeds: List<Float> = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    }
}

/** Look of the slideshow's changes between items. */
enum class SlideshowTransition { Fade, KenBurns }

/** Last options chosen for the full-screen slideshow. */
data class SlideshowSettings(
    val intervalSeconds: Int = 5,
    val shuffle: Boolean = false,
    val transition: SlideshowTransition = SlideshowTransition.Fade,
    val includeVideos: Boolean = true,
    val keepScreenOn: Boolean = true,
    val repeat: Boolean = true,
    /** Also show the slideshow on the outer display or face to face when the device offers it. */
    val mirrorToSharedView: Boolean = false,
    /** Show Ultra HDR photos with their gain map during the slideshow. */
    val hdrPhotos: Boolean = false,
) {
    companion object {
        /** Seconds each photo stays on screen, shortest first. */
        val IntervalSeconds: List<Int> = listOf(3, 5, 10, 30)
    }
}

/** One set of choices for the audio of the device and of the servers. */
data class AudioSettings(
    /** Show audio among photos and videos too; off keeps it in its own Audio filter. */
    val mixIntoLibrary: Boolean = false,
    /** Tapping an audio file goes on with the rest of its folder; off plays only that file. */
    val queueFolder: Boolean = true,
    /** The kinds of audio that are shown; never empty. */
    val kinds: Set<AudioKind> = AudioKind.Default,
    /** Copy audio files in backups too. */
    val includeInBackups: Boolean = false,
)

/** The side of the window the floating navigation panel sits on. */
enum class NavigationPanelSide { Right, Left }

/** What the floating navigation panel does while the content is scrolled. */
enum class NavigationPanelScroll { Hide, Dim, Keep }

/** The floating panel with Photos, Collections, Create and Search. */
data class NavigationPanelSettings(
    val side: NavigationPanelSide = NavigationPanelSide.Right,
    val namesAtStart: Boolean = true,
    val namesOnChange: Boolean = true,
    val onScroll: NavigationPanelScroll = NavigationPanelScroll.Hide,
    val dimWhenIdle: Boolean = true,
    val idleSeconds: Int = 5,
) {
    companion object {
        val IdleSeconds = listOf(3, 5, 10, 30)
    }
}

enum class VideoScrubbingMode { LegacySeekBar, Filmstrip }

/** Which backend synthesizes in-between frames; the app maps it to the frame-interpolation module. */
enum class FrameInterpolationEngine { Automatic, Dsp, Gpu }

/**
 * App colour palette. [MaterialYou] follows the wallpaper on Android 12+; the others are fixed
 * palettes in the style of popular galleries; [MinimalistBlack] is a monochrome, always-dark,
 * pure-black theme.
 */
enum class ThemePalette { MaterialYou, Neutral, Rounded, Crisp, Warm, MinimalistBlack }

enum class ThemeMode { System, Light, Dark }

data class AppearanceSettings(
    val palette: ThemePalette = ThemePalette.MaterialYou,
    val mode: ThemeMode = ThemeMode.System,
    /** Pure-black (AMOLED) backgrounds whenever the effective theme is dark. */
    val pureBlack: Boolean = false,
) {
    /** Whether the theme is dark, given whether the system is in dark mode. */
    fun isDark(systemDark: Boolean): Boolean = when {
        palette == ThemePalette.MinimalistBlack -> true
        mode == ThemeMode.Light -> false
        mode == ThemeMode.Dark -> true
        else -> systemDark
    }

    /** Whether surfaces are pure black, given whether the system is in dark mode. */
    fun isPureBlack(systemDark: Boolean): Boolean =
        palette == ThemePalette.MinimalistBlack || (pureBlack && isDark(systemDark))
}

enum class VideoHoldAction { None, SlowMotion, FastForward, FastRewind }

enum class VideoDoubleTapAction { None, Zoom, SeekBack, SeekForward, PlayPause }

enum class SlowMotionDragMode { Shuttle, Scrub }

data class GestureSettings(
    val doubleTapZoom: Boolean = true,
    val pinchZoom: Boolean = true,
    val swipeDownToClose: Boolean = true,
    val photoBrightness: Boolean = true,
    val videoBrightness: Boolean = true,
    val videoVolume: Boolean = true,
    /**
     * Legacy input of the double-tap zone migration only. The viewer no longer reads it; the
     * double-tap zone actions replace it.
     */
    val videoSeek: Boolean = true,
    val rotatePhotos: Boolean = true,
    val photoMaxZoom: Float = 8f,
    /** Open panoramas filling the screen height at their left edge instead of whole. */
    val panoramasFillScreen: Boolean = false,
    /** Photo editor: a zoomed photo can be moved past the edges of the screen. Off stops it at its own edges. */
    val movePhotoPastEdges: Boolean = true,
    val videoMaxZoom: Float = 4f,
    val videoSkipSeconds: Int = 10,
    /** Swipe up from the middle of the viewer to open Details. */
    val swipeUpForDetails: Boolean = true,
    val videoHoldLeft: VideoHoldAction = VideoHoldAction.FastRewind,
    val videoHoldCenter: VideoHoldAction = VideoHoldAction.SlowMotion,
    val videoHoldRight: VideoHoldAction = VideoHoldAction.FastForward,
    val videoFastSpeed: Float = 2f,
    val slowMotionDragMode: SlowMotionDragMode = SlowMotionDragMode.Shuttle,
    val videoFastForwardAudio: Boolean = true,
    val videoHoldLiveSpeed: Boolean = true,
    val videoDoubleTapLeft: VideoDoubleTapAction = VideoDoubleTapAction.SeekBack,
    val videoDoubleTapCenter: VideoDoubleTapAction = VideoDoubleTapAction.Zoom,
    val videoDoubleTapRight: VideoDoubleTapAction = VideoDoubleTapAction.SeekForward,
    val videoTwoFingerPlayPause: Boolean = true,
    /** Tap near the left or right side of the viewer for the previous or next item. */
    val tapSidesToChange: Boolean = true,
    /** A second double tap on a photo shows its real size; the third one goes back. */
    val oneToOneZoom: Boolean = false,
    /** Double tap, keep the finger down and move it up or down to zoom. */
    val oneFingerZoom: Boolean = true,
    /** Tap the times next to the bar of a video to skip back or forward. */
    val videoTapTimesToSkip: Boolean = true,
    /** Drag sideways on a video to move through it, instead of changing to another item. */
    val videoDragToSeek: Boolean = false,
) {
    companion object {
        val VideoFastSpeeds: List<Float> = listOf(1.5f, 2f, 3f, 4f)

        /** Double-tap zone action an absent setting inherits from the legacy toggles. */
        fun legacyDoubleTap(
            side: Boolean,
            videoSeek: Boolean,
            doubleTapZoom: Boolean,
            seek: VideoDoubleTapAction,
        ): VideoDoubleTapAction =
            when {
                side && videoSeek -> seek
                doubleTapZoom -> VideoDoubleTapAction.Zoom
                else -> VideoDoubleTapAction.None
            }
    }
}

data class ThumbnailSettings(
    val cropToFill: Boolean = true,
    /** Give the photos the on-device analysis finds most interesting a larger tile in the timeline. */
    val featurePhotos: Boolean = true,
    val animateMedia: Boolean = false,
    val showVideoDuration: Boolean = true,
    val showFileType: Boolean = true,
    val markFavorites: Boolean = true,
    /** Explicit grid column count ([MinGridColumns]..[MaxGridColumns]), or [AutoGridColumns] to follow the window width. */
    val gridColumns: Int = AutoGridColumns,
    /**
     * Every grid except Photos shows the file name and a second line under each tile; off gives them all the
     * plain look of Photos.
     */
    val showTileDetails: Boolean = false,
    /** Each screen of the device keeps its own count in [gridScreens]; off uses [gridColumns] everywhere. */
    val gridColumnsPerScreen: Boolean = true,
    /** The screens the app has been shown on. Device-local: never exported. See [columnsOn]. */
    val gridScreens: List<GridScreenColumns> = emptyList(),
    /** How far apart the photos of a grid are. */
    val spacing: GridSpacing = GridSpacing.Small,
    /** Round the corners of the photos and folders of a grid. */
    val roundedCorners: Boolean = false,
    /** The row of cards with memories at the top of Photos. */
    val showMemories: Boolean = true,
)

/** Stored by name. */
enum class GridSpacing { None, Small, Medium, Large }

/** Sentinel for [ThumbnailSettings.gridColumns]: pick columns from the available width. */
const val AutoGridColumns = 0

/** Bounds shared by the Settings picker, timeline pinch and settings import. */
const val MinGridColumns = 2
const val MaxGridColumns = 13

data class OperationSettings(
    val shareWithoutLocationByDefault: Boolean = false,
    val keepLastModifiedWhenPossible: Boolean = true,
    val skipAppDeleteConfirmation: Boolean = false,
    /** Warnings the user chose not to see again; empty means every warning is shown. */
    val dismissedWarnings: Set<DismissibleWarning> = emptySet(),
    /**
     * The user's wish for the advanced storage mode (ADR-046): on by default, can be turned off in
     * Settings. Only a wish: the mode is active when this is on AND the system grants All files
     * access. Builds without the feature keep the value.
     */
    val advancedStorageEnabled: Boolean = true,
    /** Advanced mode only: list media a `.nomedia` or dot-prefixed folder hides (ADR-046). */
    val advancedShowHidden: Boolean = false,
    /** Advanced mode only: remove a folder left empty after a move (ADR-046). */
    val advancedDeleteEmptyFolders: Boolean = false,
    /** Device folders: merge a chain of single-child folders into one card ("A/B/C"). Available in every build. */
    val compactFolderChains: Boolean = true,
    /** Device folders: how each folder is sorted and shown. Key is the folder's identity, value an encoded option set; "default" applies elsewhere. */
    val folderViewOptions: Map<String, String> = emptyMap(),
    /** Device folders: identities (`volume|path/`) of the folders pinned to the top. */
    val pinnedFolders: Set<String> = emptySet(),
    /** Device folders: the last folder opened as `volume|path/`, restored on a cold start. */
    val lastFolder: String? = null,
    /** Advanced mode: identities (`volume|path/`) of folders whose items Photos lists even though they are hidden. */
    val showEvenIfHidden: Set<String> = emptySet(),
    /** Device folders: the cover the user chose per folder, as `volume|path/` to `volume:mediaStoreId`. */
    val folderCovers: Map<String, String> = emptyMap(),
    /** Where the app opens on a cold start. */
    val startScreen: StartScreen = StartScreen.Photos,
    /** Advanced mode: absolute paths of folders the user asked to add to the library even though MediaStore does not index them. */
    val scannedFolders: Set<String> = emptySet(),
    /**
     * Photo editor: go back right away on Save copy and let the copy finish in the background, with a placeholder
     * tile in Photos. Off holds the person on the editor until the copy is ready and shown.
     */
    val saveEditsInBackground: Boolean = true,
)

/** The surface the app opens on. [key] is persisted: never rename it. */
enum class StartScreen(val key: String) {
    Photos("photos"),
    Albums("albums"),
    Folders("folders");

    companion object {
        /** An unknown key (a newer app or a damaged backup) means the default. */
        fun fromKey(key: String?): StartScreen = entries.firstOrNull { it.key == key } ?: Photos
    }
}

/** Confirmation dialogs the user can silence, and bring back from Settings. [key] is persisted: never rename it. */
enum class DismissibleWarning(val key: String) {
    VirtualCropShare("virtual_crop_share"),
    VirtualCropPortableExport("virtual_crop_portable_export");

    companion object {
        /** Unknown keys (from a newer app version or a damaged backup) are ignored. */
        fun fromKeys(keys: Collection<String>): Set<DismissibleWarning> =
            entries.filterTo(linkedSetOf()) { it.key in keys }
    }
}

data class SecuritySettings(
    val appLockEnabled: Boolean = false,
    val destructiveActionLockEnabled: Boolean = false,
    val relockTimeoutMinutes: Int = 1,
    /** Asks for the app lock before hidden items or the hidden-folders list are shown (ADR-046). */
    val protectHiddenItems: Boolean = false,
    /** Keeps recent searches on this device; turning it off clears them (they are never exported). */
    val saveSearchHistory: Boolean = true,
    /** Offers a launcher shortcut to the private album; off by default because its label reveals the album exists. */
    val privateAlbumShortcut: Boolean = false,
)

data class AnalysisSettings(
    val fullAnalysisMinimumBatteryPercent: Int = 20,
    /** Off by default: model downloads and updates wait for unmetered Wi-Fi. */
    val modelDownloadsOnMobileData: Boolean = false,
    /** Shows the indexing and analysis status cards at the top of Photos. */
    val showLibraryStatus: Boolean = true,
)


/** Bounded stable identifiers, never translated titles or device album IDs. */
object CollectionLayoutPolicy {
    fun decode(value: String): List<String> = if (value.isEmpty()) emptyList() else value.split(',').also { validate(it) }
    fun validate(values: Collection<String>) {
        require(values.size <= 64 && values.size == values.distinct().size)
        require(values.all { it.matches(Regex("[a-z][a-z0-9-]{0,63}")) })
    }
}
