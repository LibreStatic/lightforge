package com.librestatic.lightforge.core.preferences

import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.LocalDate
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.librestatic.lightforge.core.model.AudioKind
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.gallerySettingsStore by preferencesDataStore("gallery-settings")

class GallerySettingsRepository(private val store: DataStore<Preferences>) :
    PortablePreferencesPort {
    constructor(context: Context) : this(context.applicationContext.gallerySettingsStore)

    private val revisionKey = longPreferencesKey("portable.revision")
    private val receiptsKey = stringSetPreferencesKey("portable.receipts")
    private val onboardingKey = booleanPreferencesKey("onboarding.completed")
    private val advancedStorageMigrationKey = stringPreferencesKey("advanced.migration")

    private fun advance(target: MutablePreferences): Long =
        Math.addExact(target[revisionKey] ?: 0L, 1L).also { target[revisionKey] = it }

    private data class Receipt(
        val id: String,
        val sha: String,
        val groups: Set<PortablePreferenceGroup>,
        val revision: Long,
    ) {
        fun encode() =
            "$id|$sha|${groups.sortedBy { it.ordinal }.joinToString(",") { it.name }}|$revision"
    }

    private fun receipts(preferences: Preferences): List<Receipt> {
        val encoded = preferences[receiptsKey].orEmpty()
        require(encoded.size <= PortablePreferencesCodec.MaxReceipts)
        val result =
            encoded.map { value ->
                require(value.length <= 256)
                val parts = value.split('|')
                require(parts.size == 4)
                val id = PortablePreferencesCodec.operationId(parts[0])
                require(parts[1].matches(Regex("[0-9a-f]{64}")))
                val groups = parts[2].split(',').map { PortablePreferenceGroup.valueOf(it) }.toSet()
                require(groups.isNotEmpty())
                val revision = parts[3].toLong().also { require(it > 0) }
                Receipt(id, parts[1], groups, revision)
            }
        require(result.map { it.id }.distinct().size == result.size)
        return result
    }

    private fun differences(
        current: GallerySettings,
        document: PortablePreferencesDocument,
    ): List<PortablePreferenceDifference> {
        val json = current.toJson()
        return document.values.map { (field, value) ->
            PortablePreferenceDifference(
                field,
                field.validate(json.getJSONObject(field.section).get(field.key)),
                value,
            )
        }
    }

    override suspend fun review(bytes: ByteArray, operationId: String): PortablePreferencesReview {
        PortablePreferencesCodec.operationId(operationId)
        val document = PortablePreferencesCodec.decode(bytes.copyOf())
        val current = store.data.first() // Never convert a storage failure into an empty review.
        val previous = receipts(current).singleOrNull { it.id == operationId }
        if (previous != null && previous.sha != document.sha256)
            throw PortablePreferencesException(PortablePreferencesFailure.OperationMismatch)
        return PortablePreferencesReview(
            operationId,
            document.sha256,
            current[revisionKey] ?: 0L,
            differences(decode(current), document),
            previous?.groups.orEmpty(),
        )
    }

    override suspend fun apply(
        bytes: ByteArray,
        review: PortablePreferencesReview,
        selectedGroups: Set<PortablePreferenceGroup>,
    ): PortablePreferencesResult {
        PortablePreferencesCodec.operationId(review.operationId)
        val document = PortablePreferencesCodec.decode(bytes.copyOf())
        val selected = selectedGroups.toSet()
        if (document.sha256 != review.payloadSha256)
            throw PortablePreferencesException(PortablePreferencesFailure.OperationMismatch)
        require(
            selected.isNotEmpty() &&
                selected.all { group -> document.values.keys.any { it.group == group } }
        )
        var result: PortablePreferencesResult? = null
        store.edit { target ->
            val prior = receipts(target)
            val receipt = prior.singleOrNull { it.id == review.operationId }
            if (receipt != null) {
                if (receipt.sha != document.sha256 || receipt.groups != selected)
                    throw PortablePreferencesException(PortablePreferencesFailure.OperationMismatch)
                result = PortablePreferencesResult(receipt.revision, receipt.groups, true)
            } else {
                // Rebuild the entire diff from the exact bounded payload and destination inside
                // this atomic edit. UI DTO fields never authorize writes by themselves.
                val current = decode(target)
                if (
                    (target[revisionKey] ?: 0L) != review.expectedRevision ||
                        differences(current, document) != review.differences
                )
                    throw PortablePreferencesException(PortablePreferencesFailure.Conflict)
                if (prior.size >= PortablePreferencesCodec.MaxReceipts)
                    throw PortablePreferencesException(PortablePreferencesFailure.ReceiptLimit)
                val merged = current.toJson()
                document.values
                    .filterKeys { it.group in selected }
                    .forEach { (field, value) ->
                        merged.getJSONObject(field.section).put(field.key, field.jsonValue(value))
                    }
                encode(target, merged.toSettings().withDeviceState(current).normalized())
                val revision = advance(target)
                val added = Receipt(review.operationId, document.sha256, selected, revision)
                target[receiptsKey] = (prior + added).map { it.encode() }.toSet()
                result = PortablePreferencesResult(revision, selected, false)
            }
        }
        return checkNotNull(result)
    }

    val settings: Flow<GallerySettings> =
        store.data
            .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
            .map(::decode)

    /** See [HiddenMemoryCards]. A choice about this library, so it stays out of exports. */
    val hiddenMemoryCards: Flow<Set<String>> =
        store.data.map { it[Keys.HiddenMemoryCards].orEmpty() }.distinctUntilChanged()

    suspend fun setMemoryCardHidden(entry: String, hidden: Boolean, today: Long = LocalDate.now().toEpochDay()) {
        store.edit { target ->
            val current = target[Keys.HiddenMemoryCards].orEmpty()
            target[Keys.HiddenMemoryCards] = HiddenMemoryCards.prune(if (hidden) current + entry else current - entry, today)
        }
    }

    /** Every hidden card is shown again. Returns what was hidden, so that it can be put back. */
    suspend fun clearHiddenMemoryCards(): Set<String> {
        var cleared = emptySet<String>()
        store.edit { target ->
            cleared = target[Keys.HiddenMemoryCards].orEmpty()
            target.remove(Keys.HiddenMemoryCards)
        }
        return cleared
    }

    suspend fun hideMemoryCards(entries: Set<String>, today: Long = LocalDate.now().toEpochDay()) {
        store.edit { target ->
            target[Keys.HiddenMemoryCards] = HiddenMemoryCards.prune(target[Keys.HiddenMemoryCards].orEmpty() + entries, today)
        }
    }

    suspend fun update(transform: (GallerySettings) -> GallerySettings) {
        store.edit { target ->
            encode(target, transform(decode(target)).normalized())
            advance(target)
        }
    }

    /**
     * Device-local first-run flag, deliberately outside [GallerySettings] so portable exports,
     * imports and resets never replay or clear it. Null until [resolveOnboarding] runs.
     */
    val onboardingCompleted: Flow<Boolean?> =
        store.data
            .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
            .map { it[onboardingKey] }

    /**
     * Settles the first-run flag once: an install that already stored any setting predates the
     * wizard and is treated as completed, so upgrades never see it. Call before other writes.
     */
    suspend fun resolveOnboarding(): Boolean {
        var completed = false
        store.edit { target ->
            completed = target[onboardingKey] ?: target.asMap().isNotEmpty()
            target[onboardingKey] = completed
        }
        return completed
    }

    /** True while an upgraded install has not yet answered the advanced storage migration offer. */
    val advancedStorageMigrationPending: Flow<Boolean> =
        store.data
            .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
            .map { it[advancedStorageMigrationKey] == MigrationPending }

    /**
     * Settles the advanced storage default (ADR-046) once per install, device-locally like
     * [onboardingCompleted]. Call right after [resolveOnboarding]. An upgraded install that never
     * stored a choice keeps the previous behaviour (explicit off) and is offered the switch once; a
     * fresh install or an explicit stored choice needs no offer.
     */
    suspend fun resolveAdvancedStorageDefault() {
        store.edit { target ->
            if (target[advancedStorageMigrationKey] != null) return@edit
            // A write that ran before this saw the mode as off (see advancedStorageDefault), so only an explicit on counts as a choice.
            if (target[onboardingKey] == true && target[Keys.AdvancedStorageEnabled] != true) {
                target[Keys.AdvancedStorageEnabled] = false
                target[advancedStorageMigrationKey] = MigrationPending
            } else {
                target[advancedStorageMigrationKey] = MigrationResolved
            }
        }
    }

    /**
     * The wish when none is stored: on, except for an upgraded install whose migration is not settled
     * yet. Reading it as off until [resolveAdvancedStorageDefault] runs keeps an upgrade from ever
     * observing (or persisting) a transient "on" that would then flip back off.
     */
    private fun advancedStorageDefault(p: Preferences): Boolean =
        p[advancedStorageMigrationKey] != null || p.asMap().isEmpty() || p[onboardingKey] == false

    /** Records the answer to the migration offer, whatever it was; it is never shown again. */
    suspend fun resolveAdvancedStorageMigration() {
        store.edit { it[advancedStorageMigrationKey] = MigrationResolved }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        store.edit { it[onboardingKey] = completed }
    }

    private companion object {
        const val MigrationPending = "pending"
        const val MigrationResolved = "resolved"
    }

    suspend fun reset() {
        // Reset known settings only; atomic import receipts and future unrelated keys survive.
        store.edit { target ->
            encode(target, GallerySettings())
            advance(target)
        }
    }

    suspend fun exportTo(output: OutputStream) {
        output.bufferedWriter().use { it.write(exportJson().toString(2)) }
    }

    suspend fun exportJson(): JSONObject = decode(store.data.first()).toJson()

    suspend fun importFrom(input: InputStream) {
        importJson(JSONObject(PortablePreferencesCodec.readBounded(input).toString(Charsets.UTF_8)))
    }

    suspend fun importJson(json: JSONObject) {
        require(
            json.toString().toByteArray(Charsets.UTF_8).size <= PortablePreferencesCodec.MaxBytes
        )
        val parsed = json.toSettings()
        require(parsed.schemaVersion in 1..GallerySettings.CurrentSchemaVersion) {
            "Unsupported settings version"
        }
        store.edit { target ->
            encode(target, parsed.withDeviceState(decode(target)).normalized())
            advance(target)
        }
    }

    /** What an export leaves out because it only means something on this device. */
    private fun GallerySettings.withDeviceState(current: GallerySettings) =
        copy(thumbnails = thumbnails.withScreensOf(current.thumbnails))

    /** Remembers a screen the app is shown on. Not a choice, so it does not count as a settings change. */
    suspend fun rememberGridScreen(screen: GridScreen) {
        store.edit { target ->
            val thumbnails = decode(target).thumbnails
            if (!thumbnails.knowsScreen(screen)) target[Keys.GridScreens] = GridScreensCodec.encode(thumbnails.withScreen(screen).gridScreens)
        }
    }

    private fun GallerySettings.normalized() =
        copy(
            schemaVersion = GallerySettings.CurrentSchemaVersion,
            library =
                library.copy(
                    collectionOrder = library.collectionOrder.also(CollectionLayoutPolicy::validate),
                    hiddenCollections = library.hiddenCollections.also(CollectionLayoutPolicy::validate),
                    folderRules =
                        buildMap {
                            library.folderRules.forEach { (target, selected) ->
                                val normalized =
                                    when (target) {
                                        is FolderSelectionTarget.Path ->
                                            FolderSelectionPolicy.normalizeRelativePath(
                                                    target.relativePath
                                                )
                                                ?.let {
                                                    FolderSelectionTarget.Path(
                                                        target.volumeName,
                                                        it,
                                                    )
                                                }
                                        is FolderSelectionTarget.Bucket -> target
                                    }
                                normalized?.let { put(it, selected) }
                            }
                        }
                ),
            playback =
                playback.copy(
                    videoPlaybackSpeed =
                        playback.videoPlaybackSpeed.takeIf { it in PlaybackSettings.PlaybackSpeeds }
                            ?: 1f,
                    preferredAudioLanguage = TrackLanguages.sanitize(playback.preferredAudioLanguage),
                    preferredSubtitleLanguage = TrackLanguages.sanitize(playback.preferredSubtitleLanguage),
                ),
            slideshow =
                slideshow.copy(
                    intervalSeconds =
                        slideshow.intervalSeconds.takeIf { it in SlideshowSettings.IntervalSeconds }
                            ?: 5
                ),
            gestures =
                gestures.copy(
                    photoMaxZoom = gestures.photoMaxZoom.coerceIn(2f, 8f),
                    videoMaxZoom = gestures.videoMaxZoom.coerceIn(2f, 8f),
                    videoSkipSeconds =
                        gestures.videoSkipSeconds.takeIf { it in setOf(5, 10, 15, 30) } ?: 10,
                    videoFastSpeed =
                        gestures.videoFastSpeed.takeIf { it in GestureSettings.VideoFastSpeeds }
                            ?: 2f,
                ),
            thumbnails = thumbnails.copy(
                gridColumns = thumbnails.gridColumns.takeIf { it == AutoGridColumns }
                    ?: thumbnails.gridColumns.coerceIn(MinGridColumns, MaxGridColumns),
            ),
            audio = audio.copy(kinds = audio.kinds.ifEmpty { AudioKind.Default }),
            navigationPanel = navigationPanel.copy(
                idleSeconds = navigationPanel.idleSeconds.takeIf { it in NavigationPanelSettings.IdleSeconds } ?: 5,
            ),
            security =
                security.copy(
                    relockTimeoutMinutes =
                        security.relockTimeoutMinutes.takeIf { it in setOf(0, 1, 5, 15) } ?: 1
                ),
            analysis =
                analysis.copy(
                    fullAnalysisMinimumBatteryPercent =
                        analysis.fullAnalysisMinimumBatteryPercent.takeIf {
                            it in setOf(20, 30, 40, 50)
                        } ?: 20
                ),
        )

    private fun decode(p: Preferences) =
        GallerySettings(
                library =
                    LibrarySettings(
                        sort =
                            p[Keys.LibrarySort]?.enumOrDefault(LibrarySort.DateTaken)
                                ?: LibrarySort.DateTaken,
                        ascending = p[Keys.LibraryAscending] ?: false,
                        // Only the shuffled order has a seed, or the default settings would not compare as the default.
                        shuffleSeed = p[Keys.LibraryShuffleSeed]?.takeIf { p[Keys.LibrarySort] == LibrarySort.Random.name } ?: 0,
                        albumSidePanelOpen = p[Keys.AlbumSidePanelOpen],
                        collectionOrder = runCatching { CollectionLayoutPolicy.decode(p[Keys.CollectionOrder].orEmpty()) }.getOrDefault(emptyList()),
                        hiddenCollections = runCatching { CollectionLayoutPolicy.decode(p[Keys.HiddenCollections].orEmpty()).toSet() }.getOrDefault(emptySet()),
                        filter =
                            p[Keys.LibraryFilter]?.enumOrDefault(LibraryFilter.All)
                                ?: LibraryFilter.All,
                        extraFilters = p[Keys.LibraryExtraFilters].orEmpty().mapNotNullTo(linkedSetOf()) {
                            it.enumOrDefault(LibraryFilter.All).takeIf { kind -> kind != LibraryFilter.All }
                        },
                        groupBurstsAutomatically = p[Keys.GroupBursts] ?: true,
                        offerImportOnCameraConnect = p[Keys.OfferImportOnCameraConnect] ?: false,
                        grouping =
                            p[Keys.LibraryGrouping]?.enumOrDefault(LibraryGrouping.Day)
                                ?: LibraryGrouping.Day,
                        folderSelectionMode =
                            p[Keys.FolderMode]?.enumOrDefault(FolderSelectionMode.AllExceptExcluded)
                                ?: FolderSelectionMode.AllExceptExcluded,
                        folderRules =
                            p[Keys.FolderRules]?.mapNotNull(::decodeStoredFolderRule)?.toMap()
                                ?: migrateLegacyFolderRules(
                                    mode =
                                        p[Keys.FolderMode]?.enumOrDefault(
                                            FolderSelectionMode.AllExceptExcluded
                                        ) ?: FolderSelectionMode.AllExceptExcluded,
                                    included = p[Keys.IncludedFolders].orEmpty(),
                                    excluded = p[Keys.ExcludedFolders].orEmpty(),
                                ),
                    ),
                playback =
                    PlaybackSettings(
                        autoplayVideos = p[Keys.Autoplay] ?: true,
                        startVideosMuted = p[Keys.StartMuted] ?: true,
                        loopVideos = p[Keys.Loop] ?: false,
                        rememberVideoPosition = p[Keys.RememberPosition] ?: true,
                        maximumBrightness = p[Keys.MaximumBrightness] ?: false,
                        viewerHdrPhotos = p[Keys.ViewerHdrPhotos] ?: true,
                        sphereGyro = p[Keys.SphereGyro] ?: false,
                        videoScrubbingMode =
                            p[Keys.VideoScrubbingMode]?.enumOrDefault(
                                VideoScrubbingMode.Filmstrip
                            ) ?: VideoScrubbingMode.Filmstrip,
                        videoPlaybackSpeed = p[Keys.VideoPlaybackSpeed] ?: 1f,
                        autoPictureInPicture = p[Keys.AutoPictureInPicture] ?: true,
                        backgroundAudio = p[Keys.BackgroundAudio] ?: false,
                        castToTv = p[Keys.CastToTv] ?: true,
                        preferredAudioLanguage = p[Keys.PreferredAudioLanguage].orEmpty(),
                        preferredSubtitleLanguage = p[Keys.PreferredSubtitleLanguage].orEmpty(),
                        frameInterpolationEngine =
                            p[Keys.FrameInterpolationEngine]?.enumOrDefault(
                                FrameInterpolationEngine.Automatic
                            ) ?: FrameInterpolationEngine.Automatic,
                    ),
                gestures =
                    GestureSettings(
                        doubleTapZoom = p[Keys.DoubleTapZoom] ?: true,
                        pinchZoom = p[Keys.PinchZoom] ?: true,
                        swipeDownToClose = p[Keys.SwipeDown] ?: true,
                        photoBrightness = p[Keys.PhotoBrightness] ?: true,
                        videoBrightness = p[Keys.VideoBrightness] ?: true,
                        videoVolume = p[Keys.VideoVolume] ?: true,
                        videoSeek = p[Keys.VideoSeek] ?: true,
                        rotatePhotos = p[Keys.RotatePhotos] ?: true,
                        panoramasFillScreen = p[Keys.PanoramasFillScreen] ?: false,
                        movePhotoPastEdges = p[Keys.MovePhotoPastEdges] ?: true,
                        photoMaxZoom = p[Keys.PhotoMaxZoom] ?: 8f,
                        videoMaxZoom = p[Keys.VideoMaxZoom] ?: 4f,
                        videoSkipSeconds = p[Keys.VideoSkipSeconds] ?: 10,
                        swipeUpForDetails = p[Keys.SwipeUpDetails] ?: true,
                        videoHoldLeft =
                            p[Keys.VideoHoldLeft]?.enumOrDefault(VideoHoldAction.FastRewind)
                                ?: VideoHoldAction.FastRewind,
                        videoHoldCenter =
                            p[Keys.VideoHoldCenter]?.enumOrDefault(VideoHoldAction.SlowMotion)
                                ?: VideoHoldAction.SlowMotion,
                        videoHoldRight =
                            p[Keys.VideoHoldRight]?.enumOrDefault(VideoHoldAction.FastForward)
                                ?: VideoHoldAction.FastForward,
                        videoFastSpeed = p[Keys.VideoFastSpeed] ?: 2f,
                        slowMotionDragMode =
                            p[Keys.SlowMotionDragMode]?.enumOrDefault(SlowMotionDragMode.Shuttle)
                                ?: SlowMotionDragMode.Shuttle,
                        videoFastForwardAudio = p[Keys.VideoFastForwardAudio] ?: true,
                        videoHoldLiveSpeed = p[Keys.VideoHoldLiveSpeed] ?: true,
                        videoDoubleTapLeft =
                            p[Keys.VideoDoubleTapLeft]?.enumOrDefault(VideoDoubleTapAction.SeekBack)
                                ?: GestureSettings.legacyDoubleTap(
                                    true, (p[Keys.VideoSeek] ?: true), (p[Keys.DoubleTapZoom] ?: true), VideoDoubleTapAction.SeekBack),
                        videoDoubleTapCenter =
                            p[Keys.VideoDoubleTapCenter]?.enumOrDefault(VideoDoubleTapAction.Zoom)
                                ?: GestureSettings.legacyDoubleTap(
                                    false, (p[Keys.VideoSeek] ?: true), (p[Keys.DoubleTapZoom] ?: true), VideoDoubleTapAction.Zoom),
                        videoDoubleTapRight =
                            p[Keys.VideoDoubleTapRight]
                                ?.enumOrDefault(VideoDoubleTapAction.SeekForward)
                                ?: GestureSettings.legacyDoubleTap(
                                    true, (p[Keys.VideoSeek] ?: true), (p[Keys.DoubleTapZoom] ?: true), VideoDoubleTapAction.SeekForward),
                        videoTwoFingerPlayPause = p[Keys.VideoTwoFingerPlayPause] ?: true,
                        tapSidesToChange = p[Keys.TapSides] ?: true,
                        oneToOneZoom = p[Keys.OneToOneZoom] ?: false,
                        oneFingerZoom = p[Keys.OneFingerZoom] ?: true,
                        videoTapTimesToSkip = p[Keys.VideoTapTimes] ?: true,
                        videoDragToSeek = p[Keys.VideoDragSeek] ?: false,
                    ),
                thumbnails =
                    ThumbnailSettings(
                        cropToFill = p[Keys.CropThumbnails] ?: true,
                        featurePhotos = p[Keys.FeaturePhotos] ?: true,
                        showMemories = p[Keys.ShowMemories] ?: true,
                        animateMedia = p[Keys.AnimateMedia] ?: false,
                        showVideoDuration = p[Keys.ShowDuration] ?: true,
                        showFileType = p[Keys.ShowFileType] ?: true,
                        markFavorites = p[Keys.MarkFavorites] ?: true,
                        gridColumns = p[Keys.GridColumnsChoice] ?: AutoGridColumns,
                        showTileDetails = p[Keys.TileDetails] ?: p[Keys.LegacySearchResultDetails] ?: false,
                        gridColumnsPerScreen = p[Keys.GridColumnsPerScreen] ?: true,
                        gridScreens = GridScreensCodec.decode(p[Keys.GridScreens]),
                        spacing = p[Keys.GridSpacingChoice]?.enumOrDefault(GridSpacing.Small) ?: GridSpacing.Small,
                        roundedCorners = p[Keys.RoundedCorners] ?: false,
                    ),
                operations =
                    OperationSettings(
                        shareWithoutLocationByDefault = p[Keys.ShareSanitized] ?: false,
                        keepLastModifiedWhenPossible = p[Keys.KeepModified] ?: true,
                        skipAppDeleteConfirmation = p[Keys.SkipDeleteConfirmation] ?: false,
                        dismissedWarnings = DismissibleWarning.fromKeys(p[Keys.DismissedWarnings].orEmpty()),
                        advancedStorageEnabled = p[Keys.AdvancedStorageEnabled] ?: advancedStorageDefault(p),
                        advancedShowHidden = p[Keys.AdvancedShowHidden] ?: false,
                        advancedDeleteEmptyFolders = p[Keys.AdvancedDeleteEmptyFolders] ?: false,
                        compactFolderChains = p[Keys.CompactFolderChains] ?: true,
                        folderViewOptions = decodeStringMap(p[Keys.FolderViewOptions]),
                        pinnedFolders = p[Keys.PinnedFolders].orEmpty(),
                        lastFolder = p[Keys.LastFolder],
                        showEvenIfHidden = p[Keys.ShowEvenIfHidden].orEmpty(),
                        folderCovers = decodeStringMap(p[Keys.FolderCovers]),
                        startScreen = StartScreen.fromKey(p[Keys.StartScreen]),
                        scannedFolders = p[Keys.ScannedFolders].orEmpty(),
                        saveEditsInBackground = p[Keys.SaveEditsInBackground] ?: true,
                    ),
                security =
                    SecuritySettings(
                        appLockEnabled = p[Keys.AppLock] ?: false,
                        destructiveActionLockEnabled = p[Keys.DestructiveLock] ?: false,
                        relockTimeoutMinutes = p[Keys.RelockTimeout] ?: 1,
                        protectHiddenItems = p[Keys.ProtectHiddenItems] ?: false,
                        saveSearchHistory = p[Keys.SaveSearchHistory] ?: true,
                        privateAlbumShortcut = p[Keys.PrivateAlbumShortcut] ?: false,
                    ),
                analysis =
                    AnalysisSettings(
                        fullAnalysisMinimumBatteryPercent = p[Keys.FullAnalysisMinimumBattery] ?: 20,
                        modelDownloadsOnMobileData = p[Keys.ModelDownloadsOnMobileData] ?: false,
                        showLibraryStatus = p[Keys.ShowLibraryStatus] ?: true,
                    ),
                appearance =
                    AppearanceSettings(
                        palette =
                            p[Keys.AppearancePalette]?.enumOrDefault(ThemePalette.MaterialYou)
                                ?: ThemePalette.MaterialYou,
                        mode = p[Keys.AppearanceMode]?.enumOrDefault(ThemeMode.System) ?: ThemeMode.System,
                        pureBlack = p[Keys.PureBlack] ?: false,
                    ),
                slideshow =
                    SlideshowSettings(
                        intervalSeconds = p[Keys.SlideshowInterval] ?: 5,
                        shuffle = p[Keys.SlideshowShuffle] ?: false,
                        transition =
                            p[Keys.SlideshowTransition]?.enumOrDefault(SlideshowTransition.Fade)
                                ?: SlideshowTransition.Fade,
                        includeVideos = p[Keys.SlideshowIncludeVideos] ?: true,
                        keepScreenOn = p[Keys.SlideshowKeepScreenOn] ?: true,
                        repeat = p[Keys.SlideshowRepeat] ?: true,
                        mirrorToSharedView = p[Keys.SlideshowMirror] ?: false,
                        hdrPhotos = p[Keys.SlideshowHdrPhotos] ?: false,
                    ),
                audio =
                    AudioSettings(
                        mixIntoLibrary = p[Keys.AudioMixIntoLibrary] ?: false,
                        queueFolder = p[Keys.AudioQueueFolder] ?: true,
                        kinds = AudioKind.fromKeys(p[Keys.AudioKinds].orEmpty()),
                        includeInBackups = p[Keys.AudioIncludeInBackups] ?: false,
                    ),
                navigationPanel =
                    NavigationPanelSettings(
                        side = p[Keys.NavigationPanelSideKey].orEmpty().enumOrDefault(NavigationPanelSide.Right),
                        namesAtStart = p[Keys.NavigationPanelNamesAtStart] ?: true,
                        namesOnChange = p[Keys.NavigationPanelNamesOnChange] ?: true,
                        onScroll = p[Keys.NavigationPanelOnScroll].orEmpty().enumOrDefault(NavigationPanelScroll.Hide),
                        dimWhenIdle = p[Keys.NavigationPanelDimWhenIdle] ?: true,
                        idleSeconds = p[Keys.NavigationPanelIdleSeconds] ?: 5,
                    ),
            )
            .normalized()

    private fun encode(p: MutablePreferences, s: GallerySettings) {
        p[Keys.LibrarySort] = s.library.sort.name
        p[Keys.LibraryAscending] = s.library.ascending
        p[Keys.LibraryShuffleSeed] = s.library.shuffleSeed
        s.library.albumSidePanelOpen?.let { p[Keys.AlbumSidePanelOpen] = it } ?: p.remove(Keys.AlbumSidePanelOpen)
        p[Keys.LibraryFilter] = s.library.filter.name
        p[Keys.LibraryExtraFilters] = s.library.extraFilters.mapTo(linkedSetOf()) { it.name }
        p[Keys.LibraryGrouping] = s.library.grouping.name
        p[Keys.GroupBursts] = s.library.groupBurstsAutomatically
        p[Keys.OfferImportOnCameraConnect] = s.library.offerImportOnCameraConnect
        p[Keys.CollectionOrder] = s.library.collectionOrder.joinToString(",")
        p[Keys.HiddenCollections] = s.library.hiddenCollections.sorted().joinToString(",")
        p[Keys.FolderMode] = s.library.folderSelectionMode.name
        p[Keys.FolderRules] =
            s.library.folderRules.entries.mapTo(linkedSetOf()) { encodeStoredFolderRule(it) }
        p.remove(Keys.IncludedFolders)
        p.remove(Keys.ExcludedFolders)
        p[Keys.Autoplay] = s.playback.autoplayVideos
        p[Keys.StartMuted] = s.playback.startVideosMuted
        p[Keys.Loop] = s.playback.loopVideos
        p[Keys.RememberPosition] = s.playback.rememberVideoPosition
        p[Keys.MaximumBrightness] = s.playback.maximumBrightness
        p[Keys.ViewerHdrPhotos] = s.playback.viewerHdrPhotos
        p[Keys.SphereGyro] = s.playback.sphereGyro
        p[Keys.VideoScrubbingMode] = s.playback.videoScrubbingMode.name
        p[Keys.VideoPlaybackSpeed] = s.playback.videoPlaybackSpeed
        p[Keys.AutoPictureInPicture] = s.playback.autoPictureInPicture
        p[Keys.BackgroundAudio] = s.playback.backgroundAudio
        p[Keys.CastToTv] = s.playback.castToTv
        p[Keys.PreferredAudioLanguage] = s.playback.preferredAudioLanguage
        p[Keys.PreferredSubtitleLanguage] = s.playback.preferredSubtitleLanguage
        p[Keys.FrameInterpolationEngine] = s.playback.frameInterpolationEngine.name
        p[Keys.DoubleTapZoom] = s.gestures.doubleTapZoom
        p[Keys.PinchZoom] = s.gestures.pinchZoom
        p[Keys.SwipeDown] = s.gestures.swipeDownToClose
        p[Keys.PhotoBrightness] = s.gestures.photoBrightness
        p[Keys.VideoBrightness] = s.gestures.videoBrightness
        p[Keys.VideoVolume] = s.gestures.videoVolume
        p[Keys.VideoSeek] = s.gestures.videoSeek
        p[Keys.RotatePhotos] = s.gestures.rotatePhotos
        p[Keys.PanoramasFillScreen] = s.gestures.panoramasFillScreen
        p[Keys.MovePhotoPastEdges] = s.gestures.movePhotoPastEdges
        p[Keys.PhotoMaxZoom] = s.gestures.photoMaxZoom
        p[Keys.VideoMaxZoom] = s.gestures.videoMaxZoom
        p[Keys.VideoSkipSeconds] = s.gestures.videoSkipSeconds
        p[Keys.SwipeUpDetails] = s.gestures.swipeUpForDetails
        p[Keys.VideoHoldLeft] = s.gestures.videoHoldLeft.name
        p[Keys.VideoHoldCenter] = s.gestures.videoHoldCenter.name
        p[Keys.VideoHoldRight] = s.gestures.videoHoldRight.name
        p[Keys.VideoFastSpeed] = s.gestures.videoFastSpeed
        p[Keys.SlowMotionDragMode] = s.gestures.slowMotionDragMode.name
        p[Keys.VideoFastForwardAudio] = s.gestures.videoFastForwardAudio
        p[Keys.VideoHoldLiveSpeed] = s.gestures.videoHoldLiveSpeed
        p[Keys.VideoDoubleTapLeft] = s.gestures.videoDoubleTapLeft.name
        p[Keys.VideoDoubleTapCenter] = s.gestures.videoDoubleTapCenter.name
        p[Keys.VideoDoubleTapRight] = s.gestures.videoDoubleTapRight.name
        p[Keys.VideoTwoFingerPlayPause] = s.gestures.videoTwoFingerPlayPause
        p[Keys.TapSides] = s.gestures.tapSidesToChange
        p[Keys.OneToOneZoom] = s.gestures.oneToOneZoom
        p[Keys.OneFingerZoom] = s.gestures.oneFingerZoom
        p[Keys.VideoTapTimes] = s.gestures.videoTapTimesToSkip
        p[Keys.VideoDragSeek] = s.gestures.videoDragToSeek
        p[Keys.CropThumbnails] = s.thumbnails.cropToFill
        p[Keys.FeaturePhotos] = s.thumbnails.featurePhotos
        p[Keys.ShowMemories] = s.thumbnails.showMemories
        p[Keys.AnimateMedia] = s.thumbnails.animateMedia
        p[Keys.ShowDuration] = s.thumbnails.showVideoDuration
        p[Keys.ShowFileType] = s.thumbnails.showFileType
        p[Keys.MarkFavorites] = s.thumbnails.markFavorites
        p[Keys.GridColumnsChoice] = s.thumbnails.gridColumns
        p[Keys.TileDetails] = s.thumbnails.showTileDetails
        p[Keys.GridSpacingChoice] = s.thumbnails.spacing.name
        p[Keys.RoundedCorners] = s.thumbnails.roundedCorners
        p[Keys.GridColumnsPerScreen] = s.thumbnails.gridColumnsPerScreen
        p[Keys.GridScreens] = GridScreensCodec.encode(s.thumbnails.gridScreens)
        p.remove(Keys.LegacySearchResultDetails)
        p[Keys.ShareSanitized] = s.operations.shareWithoutLocationByDefault
        p[Keys.KeepModified] = s.operations.keepLastModifiedWhenPossible
        p[Keys.SkipDeleteConfirmation] = s.operations.skipAppDeleteConfirmation
        p[Keys.DismissedWarnings] = s.operations.dismissedWarnings.mapTo(linkedSetOf()) { it.key }
        p[Keys.AdvancedStorageEnabled] = s.operations.advancedStorageEnabled
        p[Keys.AdvancedShowHidden] = s.operations.advancedShowHidden
        p[Keys.AdvancedDeleteEmptyFolders] = s.operations.advancedDeleteEmptyFolders
        p[Keys.CompactFolderChains] = s.operations.compactFolderChains
        p[Keys.FolderViewOptions] = encodeStringMap(s.operations.folderViewOptions)
        p[Keys.PinnedFolders] = s.operations.pinnedFolders
        s.operations.lastFolder?.let { p[Keys.LastFolder] = it } ?: p.remove(Keys.LastFolder)
        p[Keys.ShowEvenIfHidden] = s.operations.showEvenIfHidden
        p[Keys.FolderCovers] = encodeStringMap(s.operations.folderCovers)
        p[Keys.StartScreen] = s.operations.startScreen.key
        p[Keys.ScannedFolders] = s.operations.scannedFolders
        p[Keys.SaveEditsInBackground] = s.operations.saveEditsInBackground
        p[Keys.AppLock] = s.security.appLockEnabled
        p[Keys.DestructiveLock] = s.security.destructiveActionLockEnabled
        p[Keys.RelockTimeout] = s.security.relockTimeoutMinutes
        p[Keys.ProtectHiddenItems] = s.security.protectHiddenItems
        p[Keys.SaveSearchHistory] = s.security.saveSearchHistory
        p[Keys.PrivateAlbumShortcut] = s.security.privateAlbumShortcut
        p[Keys.FullAnalysisMinimumBattery] = s.analysis.fullAnalysisMinimumBatteryPercent
        p[Keys.ModelDownloadsOnMobileData] = s.analysis.modelDownloadsOnMobileData
        p[Keys.ShowLibraryStatus] = s.analysis.showLibraryStatus
        p[Keys.AppearancePalette] = s.appearance.palette.name
        p[Keys.AppearanceMode] = s.appearance.mode.name
        p[Keys.PureBlack] = s.appearance.pureBlack
        p[Keys.SlideshowInterval] = s.slideshow.intervalSeconds
        p[Keys.SlideshowShuffle] = s.slideshow.shuffle
        p[Keys.SlideshowTransition] = s.slideshow.transition.name
        p[Keys.SlideshowIncludeVideos] = s.slideshow.includeVideos
        p[Keys.SlideshowKeepScreenOn] = s.slideshow.keepScreenOn
        p[Keys.SlideshowRepeat] = s.slideshow.repeat
        p[Keys.SlideshowMirror] = s.slideshow.mirrorToSharedView
        p[Keys.SlideshowHdrPhotos] = s.slideshow.hdrPhotos
        p[Keys.AudioMixIntoLibrary] = s.audio.mixIntoLibrary
        p[Keys.AudioQueueFolder] = s.audio.queueFolder
        p[Keys.AudioKinds] = s.audio.kinds.mapTo(linkedSetOf()) { it.key }
        p[Keys.AudioIncludeInBackups] = s.audio.includeInBackups
        p[Keys.NavigationPanelSideKey] = s.navigationPanel.side.name
        p[Keys.NavigationPanelNamesAtStart] = s.navigationPanel.namesAtStart
        p[Keys.NavigationPanelNamesOnChange] = s.navigationPanel.namesOnChange
        p[Keys.NavigationPanelOnScroll] = s.navigationPanel.onScroll.name
        p[Keys.NavigationPanelDimWhenIdle] = s.navigationPanel.dimWhenIdle
        p[Keys.NavigationPanelIdleSeconds] = s.navigationPanel.idleSeconds
    }

    private fun GallerySettings.toJson() =
        JSONObject().apply {
            put("schemaVersion", schemaVersion)
            put(
                "library",
                JSONObject().apply {
                    put("sort", library.sort.name)
                    put("ascending", library.ascending)
                    library.albumSidePanelOpen?.let { put("albumSidePanelOpen", it) }
                    put("filter", library.filter.name)
                    put("extraFilters", JSONArray(library.extraFilters.map { it.name }))
                    put("grouping", library.grouping.name)
                    put("groupBurstsAutomatically", library.groupBurstsAutomatically)
                    put("offerImportOnCameraConnect", library.offerImportOnCameraConnect)
                    put("collectionOrder", library.collectionOrder.joinToString(","))
                    put("hiddenCollections", library.hiddenCollections.sorted().joinToString(","))
                    put("folderSelectionMode", library.folderSelectionMode.name)
                    put(
                        "folderRules",
                        JSONArray().apply {
                            library.folderRules.entries
                                .sortedBy { encodeStoredFolderRule(it) }
                                .forEach { put(folderRuleJson(it.key, it.value)) }
                        },
                    )
                },
            )
            put(
                "playback",
                JSONObject().apply {
                    put("autoplayVideos", playback.autoplayVideos)
                    put("startVideosMuted", playback.startVideosMuted)
                    put("loopVideos", playback.loopVideos)
                    put("rememberVideoPosition", playback.rememberVideoPosition)
                    put("maximumBrightness", playback.maximumBrightness)
                    put("viewerHdrPhotos", playback.viewerHdrPhotos)
                    put("sphereGyro", playback.sphereGyro)
                    put("videoScrubbingMode", playback.videoScrubbingMode.name)
                    put("videoPlaybackSpeed", playback.videoPlaybackSpeed)
                    put("autoPictureInPicture", playback.autoPictureInPicture)
                    put("backgroundAudio", playback.backgroundAudio)
                    put("castToTv", playback.castToTv)
                    put("preferredAudioLanguage", playback.preferredAudioLanguage)
                    put("preferredSubtitleLanguage", playback.preferredSubtitleLanguage)
                    put("frameInterpolationEngine", playback.frameInterpolationEngine.name)
                },
            )
            put(
                "gestures",
                JSONObject().apply {
                    put("doubleTapZoom", gestures.doubleTapZoom)
                    put("pinchZoom", gestures.pinchZoom)
                    put("swipeDownToClose", gestures.swipeDownToClose)
                    put("photoBrightness", gestures.photoBrightness)
                    put("videoBrightness", gestures.videoBrightness)
                    put("videoVolume", gestures.videoVolume)
                    put("videoSeek", gestures.videoSeek)
                    put("rotatePhotos", gestures.rotatePhotos)
                    put("panoramasFillScreen", gestures.panoramasFillScreen)
                    put("movePhotoPastEdges", gestures.movePhotoPastEdges)
                    put("photoMaxZoom", gestures.photoMaxZoom)
                    put("videoMaxZoom", gestures.videoMaxZoom)
                    put("videoSkipSeconds", gestures.videoSkipSeconds)
                    put("swipeUpForDetails", gestures.swipeUpForDetails)
                    put("videoHoldLeft", gestures.videoHoldLeft.name)
                    put("videoHoldCenter", gestures.videoHoldCenter.name)
                    put("videoHoldRight", gestures.videoHoldRight.name)
                    put("videoFastSpeed", gestures.videoFastSpeed)
                    put("slowMotionDragMode", gestures.slowMotionDragMode.name)
                    put("videoFastForwardAudio", gestures.videoFastForwardAudio)
                    put("videoHoldLiveSpeed", gestures.videoHoldLiveSpeed)
                    put("videoDoubleTapLeft", gestures.videoDoubleTapLeft.name)
                    put("videoDoubleTapCenter", gestures.videoDoubleTapCenter.name)
                    put("videoDoubleTapRight", gestures.videoDoubleTapRight.name)
                    put("videoTwoFingerPlayPause", gestures.videoTwoFingerPlayPause)
                    put("tapSidesToChange", gestures.tapSidesToChange)
                    put("oneToOneZoom", gestures.oneToOneZoom)
                    put("oneFingerZoom", gestures.oneFingerZoom)
                    put("videoTapTimesToSkip", gestures.videoTapTimesToSkip)
                    put("videoDragToSeek", gestures.videoDragToSeek)
                },
            )
            put(
                "thumbnails",
                JSONObject().apply {
                    put("cropToFill", thumbnails.cropToFill)
                    put("featurePhotos", thumbnails.featurePhotos)
                    put("showMemories", thumbnails.showMemories)
                    put("animateMedia", thumbnails.animateMedia)
                    put("showVideoDuration", thumbnails.showVideoDuration)
                    put("showFileType", thumbnails.showFileType)
                    put("markFavorites", thumbnails.markFavorites)
                    put("gridColumns", thumbnails.gridColumns)
                    put("showTileDetails", thumbnails.showTileDetails)
                    put("spacing", thumbnails.spacing.name)
                    put("roundedCorners", thumbnails.roundedCorners)
                    put("gridColumnsPerScreen", thumbnails.gridColumnsPerScreen)
                },
            )
            put(
                "operations",
                JSONObject().apply {
                    put("shareWithoutLocationByDefault", operations.shareWithoutLocationByDefault)
                    put("keepLastModifiedWhenPossible", operations.keepLastModifiedWhenPossible)
                    put("skipAppDeleteConfirmation", operations.skipAppDeleteConfirmation)
                    put("dismissedWarnings", JSONArray(operations.dismissedWarnings.map { it.key }))
                    put("advancedStorageEnabled", operations.advancedStorageEnabled)
                    put("advancedShowHidden", operations.advancedShowHidden)
                    put("advancedDeleteEmptyFolders", operations.advancedDeleteEmptyFolders)
                    put("compactFolderChains", operations.compactFolderChains)
                    put("folderViewOptions", encodeStringMap(operations.folderViewOptions))
                    put("pinnedFolders", JSONArray(operations.pinnedFolders.sorted()))
                    operations.lastFolder?.let { put("lastFolder", it) }
                    put("showEvenIfHidden", JSONArray(operations.showEvenIfHidden.sorted()))
                    put("folderCovers", encodeStringMap(operations.folderCovers))
                    put("startScreen", operations.startScreen.key)
                    put("scannedFolders", JSONArray(operations.scannedFolders.sorted()))
                    put("saveEditsInBackground", operations.saveEditsInBackground)
                },
            )
            put(
                "security",
                JSONObject().apply {
                    put("appLockEnabled", security.appLockEnabled)
                    put("destructiveActionLockEnabled", security.destructiveActionLockEnabled)
                    put("relockTimeoutMinutes", security.relockTimeoutMinutes)
                    put("protectHiddenItems", security.protectHiddenItems)
                    put("saveSearchHistory", security.saveSearchHistory)
                    put("privateAlbumShortcut", security.privateAlbumShortcut)
                },
            )
            put(
                "analysis",
                JSONObject().apply {
                    put(
                        "fullAnalysisMinimumBatteryPercent",
                        analysis.fullAnalysisMinimumBatteryPercent,
                    )
                    put("modelDownloadsOnMobileData", analysis.modelDownloadsOnMobileData)
                    put("showLibraryStatus", analysis.showLibraryStatus)
                },
            )
            put(
                "appearance",
                JSONObject().apply {
                    put("palette", appearance.palette.name)
                    put("mode", appearance.mode.name)
                    put("pureBlack", appearance.pureBlack)
                },
            )
            put(
                "slideshow",
                JSONObject().apply {
                    put("intervalSeconds", slideshow.intervalSeconds)
                    put("shuffle", slideshow.shuffle)
                    put("transition", slideshow.transition.name)
                    put("includeVideos", slideshow.includeVideos)
                    put("keepScreenOn", slideshow.keepScreenOn)
                    put("repeat", slideshow.repeat)
                    put("mirrorToSharedView", slideshow.mirrorToSharedView)
                    put("hdrPhotos", slideshow.hdrPhotos)
                },
            )
            put(
                "audio",
                JSONObject().apply {
                    put("mixIntoLibrary", audio.mixIntoLibrary)
                    put("queueFolder", audio.queueFolder)
                    put("kinds", AudioKindsCodec.encode(audio.kinds))
                    put("includeInBackups", audio.includeInBackups)
                },
            )
            put(
                "navigationPanel",
                JSONObject().apply {
                    put("side", navigationPanel.side.name)
                    put("namesAtStart", navigationPanel.namesAtStart)
                    put("namesOnChange", navigationPanel.namesOnChange)
                    put("onScroll", navigationPanel.onScroll.name)
                    put("dimWhenIdle", navigationPanel.dimWhenIdle)
                    put("idleSeconds", navigationPanel.idleSeconds)
                },
            )
        }

    private fun JSONObject.toSettings(): GallerySettings {
        fun JSONObject.bool(name: String, fallback: Boolean) =
            if (has(name)) getBoolean(name) else fallback
        val p = optJSONObject("playback") ?: JSONObject()
        val l = optJSONObject("library") ?: JSONObject()
        val g = optJSONObject("gestures") ?: JSONObject()
        val legacyZoom = g.bool("doubleTapZoom", true)
        val legacySeek = g.bool("videoSeek", true)
        val t = optJSONObject("thumbnails") ?: JSONObject()
        val o = optJSONObject("operations") ?: JSONObject()
        val s = optJSONObject("security") ?: JSONObject()
        val a = optJSONObject("analysis") ?: JSONObject()
        val ap = optJSONObject("appearance") ?: JSONObject()
        val sl = optJSONObject("slideshow") ?: JSONObject()
        val au = optJSONObject("audio") ?: JSONObject()
        val np = optJSONObject("navigationPanel") ?: JSONObject()
        return GallerySettings(
            schemaVersion = optInt("schemaVersion", 1),
            library =
                LibrarySettings(
                    sort = l.optString("sort").enumOrDefault(LibrarySort.DateTaken),
                    ascending = l.bool("ascending", false),
                    albumSidePanelOpen = if (l.has("albumSidePanelOpen")) l.optBoolean("albumSidePanelOpen") else null,
                    filter = l.optString("filter").enumOrDefault(LibraryFilter.All),
                    extraFilters = l.stringSet("extraFilters").mapNotNullTo(linkedSetOf()) {
                        it.enumOrDefault(LibraryFilter.All).takeIf { kind -> kind != LibraryFilter.All }
                    },
                    grouping = l.optString("grouping").enumOrDefault(LibraryGrouping.Day),
                    groupBurstsAutomatically = l.bool("groupBurstsAutomatically", true),
                    offerImportOnCameraConnect = l.bool("offerImportOnCameraConnect", false),
                    collectionOrder = CollectionLayoutPolicy.decode(l.optString("collectionOrder", "")),
                    hiddenCollections = CollectionLayoutPolicy.decode(l.optString("hiddenCollections", "")).toSet(),
                    folderSelectionMode =
                        l.optString("folderSelectionMode")
                            .enumOrDefault(FolderSelectionMode.AllExceptExcluded),
                    folderRules =
                        if (l.has("folderRules")) {
                            l.optJSONArray("folderRules").toFolderRules()
                        } else {
                            migrateLegacyFolderRules(
                                mode =
                                    l.optString("folderSelectionMode")
                                        .enumOrDefault(FolderSelectionMode.AllExceptExcluded),
                                included = l.stringSet("includedFolders"),
                                excluded = l.stringSet("excludedFolders"),
                            )
                        },
                ),
            playback =
                PlaybackSettings(
                    autoplayVideos = p.bool("autoplayVideos", true),
                    startVideosMuted = p.bool("startVideosMuted", true),
                    loopVideos = p.bool("loopVideos", false),
                    rememberVideoPosition = p.bool("rememberVideoPosition", true),
                    maximumBrightness = p.bool("maximumBrightness", false),
                    viewerHdrPhotos = p.bool("viewerHdrPhotos", true),
                    sphereGyro = p.bool("sphereGyro", false),
                    videoScrubbingMode =
                        p.optString("videoScrubbingMode")
                            .enumOrDefault(VideoScrubbingMode.Filmstrip),
                    videoPlaybackSpeed = p.optDouble("videoPlaybackSpeed", 1.0).toFloat(),
                    autoPictureInPicture = p.optBoolean("autoPictureInPicture", true),
                    backgroundAudio = p.optBoolean("backgroundAudio", false),
                    castToTv = p.optBoolean("castToTv", true),
                    preferredAudioLanguage = TrackLanguages.sanitize(p.optString("preferredAudioLanguage")),
                    preferredSubtitleLanguage = TrackLanguages.sanitize(p.optString("preferredSubtitleLanguage")),
                    frameInterpolationEngine =
                        p.optString("frameInterpolationEngine")
                            .enumOrDefault(FrameInterpolationEngine.Automatic),
                ),
            gestures =
                GestureSettings(
                    doubleTapZoom = legacyZoom,
                    pinchZoom = g.bool("pinchZoom", true),
                    swipeDownToClose = g.bool("swipeDownToClose", true),
                    photoBrightness = g.bool("photoBrightness", true),
                    videoBrightness = g.bool("videoBrightness", true),
                    videoVolume = g.bool("videoVolume", true),
                    videoSeek = legacySeek,
                    rotatePhotos = g.bool("rotatePhotos", true),
                    panoramasFillScreen = g.bool("panoramasFillScreen", false),
                    movePhotoPastEdges = g.bool("movePhotoPastEdges", true),
                    photoMaxZoom = g.optDouble("photoMaxZoom", 8.0).toFloat(),
                    videoMaxZoom = g.optDouble("videoMaxZoom", 4.0).toFloat(),
                    videoSkipSeconds = g.optInt("videoSkipSeconds", 10),
                    swipeUpForDetails = g.bool("swipeUpForDetails", true),
                    videoHoldLeft =
                        g.optString("videoHoldLeft").enumOrDefault(VideoHoldAction.FastRewind),
                    videoHoldCenter =
                        g.optString("videoHoldCenter").enumOrDefault(VideoHoldAction.SlowMotion),
                    videoHoldRight =
                        g.optString("videoHoldRight").enumOrDefault(VideoHoldAction.FastForward),
                    videoFastSpeed = g.optDouble("videoFastSpeed", 2.0).toFloat(),
                    slowMotionDragMode =
                        g.optString("slowMotionDragMode")
                            .enumOrDefault(SlowMotionDragMode.Shuttle),
                    videoFastForwardAudio = g.bool("videoFastForwardAudio", true),
                    videoHoldLiveSpeed = g.bool("videoHoldLiveSpeed", true),
                    videoDoubleTapLeft =
                        if (g.has("videoDoubleTapLeft"))
                            g.optString("videoDoubleTapLeft")
                                .enumOrDefault(VideoDoubleTapAction.SeekBack)
                        else GestureSettings.legacyDoubleTap(
                            true, legacySeek, legacyZoom, VideoDoubleTapAction.SeekBack),
                    videoDoubleTapCenter =
                        if (g.has("videoDoubleTapCenter"))
                            g.optString("videoDoubleTapCenter")
                                .enumOrDefault(VideoDoubleTapAction.Zoom)
                        else GestureSettings.legacyDoubleTap(
                            false, legacySeek, legacyZoom, VideoDoubleTapAction.Zoom),
                    videoDoubleTapRight =
                        if (g.has("videoDoubleTapRight"))
                            g.optString("videoDoubleTapRight")
                                .enumOrDefault(VideoDoubleTapAction.SeekForward)
                        else GestureSettings.legacyDoubleTap(
                            true, legacySeek, legacyZoom, VideoDoubleTapAction.SeekForward),
                    videoTwoFingerPlayPause = g.bool("videoTwoFingerPlayPause", true),
                    tapSidesToChange = g.bool("tapSidesToChange", true),
                    oneToOneZoom = g.bool("oneToOneZoom", false),
                    oneFingerZoom = g.bool("oneFingerZoom", true),
                    videoTapTimesToSkip = g.bool("videoTapTimesToSkip", true),
                    videoDragToSeek = g.bool("videoDragToSeek", false),
                ),
            thumbnails =
                ThumbnailSettings(
                    t.bool("cropToFill", true),
                    t.bool("featurePhotos", true),
                    t.bool("animateMedia", false),
                    t.bool("showVideoDuration", true),
                    t.bool("showFileType", true),
                    t.bool("markFavorites", true),
                    t.optInt("gridColumns", AutoGridColumns),
                    t.bool("showTileDetails", t.bool("searchResultDetails", false)),
                    t.bool("gridColumnsPerScreen", true),
                    spacing = t.optString("spacing").enumOrDefault(GridSpacing.Small),
                    roundedCorners = t.bool("roundedCorners", false),
                    showMemories = t.bool("showMemories", true),
                ),
            operations =
                OperationSettings(
                    o.bool("shareWithoutLocationByDefault", false),
                    o.bool("keepLastModifiedWhenPossible", true),
                    o.bool("skipAppDeleteConfirmation", false),
                    DismissibleWarning.fromKeys(o.stringSet("dismissedWarnings")),
                    // Optional and lenient: absent or malformed (older or foreign export) means the default (on).
                    o.optBoolean("advancedStorageEnabled", true),
                    o.optBoolean("advancedShowHidden", false),
                    o.optBoolean("advancedDeleteEmptyFolders", false),
                    o.optBoolean("compactFolderChains", true),
                    decodeStringMap(o.optString("folderViewOptions", "")),
                    o.stringSet("pinnedFolders"),
                    o.optString("lastFolder", "").ifBlank { null },
                    o.stringSet("showEvenIfHidden"),
                    decodeStringMap(o.optString("folderCovers", "")),
                    StartScreen.fromKey(o.optString("startScreen", "")),
                    o.stringSet("scannedFolders"),
                    o.optBoolean("saveEditsInBackground", true),
                ),
            security =
                SecuritySettings(
                    s.bool("appLockEnabled", false),
                    s.bool("destructiveActionLockEnabled", false),
                    s.optInt("relockTimeoutMinutes", 1),
                    s.optBoolean("protectHiddenItems", false),
                    s.bool("saveSearchHistory", true),
                    s.bool("privateAlbumShortcut", false),
                ),
            analysis =
                AnalysisSettings(
                    a.optInt("fullAnalysisMinimumBatteryPercent", 20),
                    a.bool("modelDownloadsOnMobileData", false),
                    a.bool("showLibraryStatus", true),
                ),
            appearance =
                AppearanceSettings(
                    palette = ap.optString("palette").enumOrDefault(ThemePalette.MaterialYou),
                    mode = ap.optString("mode").enumOrDefault(ThemeMode.System),
                    pureBlack = ap.bool("pureBlack", false),
                ),
            slideshow =
                SlideshowSettings(
                    intervalSeconds = sl.optInt("intervalSeconds", 5),
                    shuffle = sl.bool("shuffle", false),
                    transition = sl.optString("transition").enumOrDefault(SlideshowTransition.Fade),
                    includeVideos = sl.bool("includeVideos", true),
                    keepScreenOn = sl.bool("keepScreenOn", true),
                    repeat = sl.bool("repeat", true),
                    mirrorToSharedView = sl.bool("mirrorToSharedView", false),
                    hdrPhotos = sl.bool("hdrPhotos", false),
                ),
            audio =
                AudioSettings(
                    mixIntoLibrary = au.bool("mixIntoLibrary", false),
                    queueFolder = au.bool("queueFolder", true),
                    kinds = AudioKindsCodec.decode(au.optString("kinds")),
                    includeInBackups = au.bool("includeInBackups", false),
                ),
            navigationPanel =
                NavigationPanelSettings(
                    side = np.optString("side").enumOrDefault(NavigationPanelSide.Right),
                    namesAtStart = np.bool("namesAtStart", true),
                    namesOnChange = np.bool("namesOnChange", true),
                    onScroll = np.optString("onScroll").enumOrDefault(NavigationPanelScroll.Hide),
                    dimWhenIdle = np.bool("dimWhenIdle", true),
                    idleSeconds = np.optInt("idleSeconds", 5),
                ),
        )
    }

    private object Keys {
        val LibrarySort = stringPreferencesKey("library.sort")
        val LibraryAscending = booleanPreferencesKey("library.ascending")
        val LibraryShuffleSeed = longPreferencesKey("library.shuffle_seed")
        val AlbumSidePanelOpen = booleanPreferencesKey("library.album_side_panel_open")
        val LibraryFilter = stringPreferencesKey("library.filter")
        val LibraryExtraFilters = stringSetPreferencesKey("library.extra_filters")
        val LibraryGrouping = stringPreferencesKey("library.grouping")
        val GroupBursts = booleanPreferencesKey("library.groupBursts")
        val OfferImportOnCameraConnect = booleanPreferencesKey("library.offerImportOnCameraConnect")
        val CollectionOrder = stringPreferencesKey("library.collectionOrder")
        val HiddenCollections = stringPreferencesKey("library.hiddenCollections")
        val FolderMode = stringPreferencesKey("library.folder_mode")
        val FolderRules = stringSetPreferencesKey("library.folder_rules")
        val IncludedFolders = stringSetPreferencesKey("library.included_folders")
        val ExcludedFolders = stringSetPreferencesKey("library.excluded_folders")
        val Autoplay = booleanPreferencesKey("playback.autoplay")
        val StartMuted = booleanPreferencesKey("playback.start_muted")
        val Loop = booleanPreferencesKey("playback.loop")
        val RememberPosition = booleanPreferencesKey("playback.remember_position")
        val MaximumBrightness = booleanPreferencesKey("playback.maximum_brightness")
        val ViewerHdrPhotos = booleanPreferencesKey("playback.viewer_hdr_photos")
        val SphereGyro = booleanPreferencesKey("playback.sphere_gyro")
        val VideoScrubbingMode = stringPreferencesKey("playback.video_scrubbing_mode")
        val VideoPlaybackSpeed = floatPreferencesKey("playback.video_speed")
        val AutoPictureInPicture = booleanPreferencesKey("playback.auto_pip")
        val BackgroundAudio = booleanPreferencesKey("playback.background_audio")
        val CastToTv = booleanPreferencesKey("playback.cast_to_tv")
        val PreferredAudioLanguage = stringPreferencesKey("playback.preferred_audio_language")
        val PreferredSubtitleLanguage = stringPreferencesKey("playback.preferred_subtitle_language")
        val FrameInterpolationEngine = stringPreferencesKey("playback.frame_interpolation_engine")
        val DoubleTapZoom = booleanPreferencesKey("gestures.double_tap_zoom")
        val PinchZoom = booleanPreferencesKey("gestures.pinch_zoom")
        val SwipeDown = booleanPreferencesKey("gestures.swipe_down")
        val PhotoBrightness = booleanPreferencesKey("gestures.photo_brightness")
        val VideoBrightness = booleanPreferencesKey("gestures.video_brightness")
        val VideoVolume = booleanPreferencesKey("gestures.video_volume")
        val VideoSeek = booleanPreferencesKey("gestures.video_seek")
        val RotatePhotos = booleanPreferencesKey("gestures.rotate_photos")
        val PanoramasFillScreen = booleanPreferencesKey("gestures.panoramas_fill_screen")
        val MovePhotoPastEdges = booleanPreferencesKey("gestures.move_photo_past_edges")
        val PhotoMaxZoom = floatPreferencesKey("gestures.photo_max_zoom")
        val VideoMaxZoom = floatPreferencesKey("gestures.video_max_zoom")
        val VideoSkipSeconds = intPreferencesKey("gestures.video_skip_seconds")
        val VideoHoldLeft = stringPreferencesKey("gestures.video_hold_left")
        val VideoHoldCenter = stringPreferencesKey("gestures.video_hold_center")
        val VideoHoldRight = stringPreferencesKey("gestures.video_hold_right")
        val VideoFastSpeed = floatPreferencesKey("gestures.video_fast_speed")
        val SlowMotionDragMode = stringPreferencesKey("gestures.slow_motion_drag_mode")
        val VideoFastForwardAudio = booleanPreferencesKey("gestures.video_fast_forward_audio")
        val VideoHoldLiveSpeed = booleanPreferencesKey("gestures.video_hold_live_speed")
        val VideoDoubleTapLeft = stringPreferencesKey("gestures.video_double_tap_left")
        val VideoDoubleTapCenter = stringPreferencesKey("gestures.video_double_tap_center")
        val VideoDoubleTapRight = stringPreferencesKey("gestures.video_double_tap_right")
        val VideoTwoFingerPlayPause = booleanPreferencesKey("gestures.video_two_finger_play_pause")
        val TapSides = booleanPreferencesKey("gestures.tap_sides_to_change")
        val OneToOneZoom = booleanPreferencesKey("gestures.one_to_one_zoom")
        val OneFingerZoom = booleanPreferencesKey("gestures.one_finger_zoom")
        val VideoTapTimes = booleanPreferencesKey("gestures.video_tap_times")
        val VideoDragSeek = booleanPreferencesKey("gestures.video_drag_seek")
        val SwipeUpDetails = booleanPreferencesKey("gestures.swipe_up_details")
        val CropThumbnails = booleanPreferencesKey("thumbnails.crop")
        val FeaturePhotos = booleanPreferencesKey("thumbnails.feature_photos")
        val ShowMemories = booleanPreferencesKey("thumbnails.show_memories")
        val HiddenMemoryCards = stringSetPreferencesKey("memories.hidden_cards")
        val AnimateMedia = booleanPreferencesKey("thumbnails.animate")
        val ShowDuration = booleanPreferencesKey("thumbnails.duration")
        val ShowFileType = booleanPreferencesKey("thumbnails.file_type")
        val MarkFavorites = booleanPreferencesKey("thumbnails.favorite")
        // The legacy "thumbnails.columns" key was written on every launch, so it cannot tell an
        // explicit choice from the old default; only deliberate choices land in this key.
        val GridColumnsChoice = intPreferencesKey("thumbnails.columns.choice")
        val TileDetails = booleanPreferencesKey("thumbnails.tile_details")
        val GridSpacingChoice = stringPreferencesKey("thumbnails.spacing")
        val RoundedCorners = booleanPreferencesKey("thumbnails.rounded_corners")
        val GridColumnsPerScreen = booleanPreferencesKey("thumbnails.columns.per_screen")
        val GridScreens = stringPreferencesKey("thumbnails.columns.screens")
        // The choice when it only covered search results; read until the settings are next written.
        val LegacySearchResultDetails = booleanPreferencesKey("thumbnails.search_result_details")
        val ShareSanitized = booleanPreferencesKey("operations.share_sanitized")
        val KeepModified = booleanPreferencesKey("operations.keep_modified")
        val SkipDeleteConfirmation = booleanPreferencesKey("operations.skip_delete_confirmation")
        val DismissedWarnings = stringSetPreferencesKey("operations.dismissed_warnings")
        val AdvancedStorageEnabled = booleanPreferencesKey("advanced.enabled")
        val AdvancedShowHidden = booleanPreferencesKey("advanced.show_hidden")
        val AdvancedDeleteEmptyFolders = booleanPreferencesKey("advanced.delete_empty_folders")
        val CompactFolderChains = booleanPreferencesKey("folders.compact_chains")
        val FolderViewOptions = stringPreferencesKey("folders.view_options")
        val PinnedFolders = stringSetPreferencesKey("folders.pinned")
        val LastFolder = stringPreferencesKey("folders.last")
        val ShowEvenIfHidden = stringSetPreferencesKey("folders.show_even_if_hidden")
        val FolderCovers = stringPreferencesKey("folders.covers")
        val StartScreen = stringPreferencesKey("operations.start_screen")
        val ScannedFolders = stringSetPreferencesKey("operations.scanned_folders")
        val SaveEditsInBackground = booleanPreferencesKey("operations.save_edits_in_background")
        val ProtectHiddenItems = booleanPreferencesKey("security.protect_hidden_items")
        val SaveSearchHistory = booleanPreferencesKey("security.save_search_history")
        val PrivateAlbumShortcut = booleanPreferencesKey("security.private_album_shortcut")
        val AppLock = booleanPreferencesKey("security.app_lock")
        val DestructiveLock = booleanPreferencesKey("security.destructive_lock")
        val RelockTimeout = intPreferencesKey("security.relock_timeout")
        val FullAnalysisMinimumBattery = intPreferencesKey("analysis.full_minimum_battery_percent")
        val ModelDownloadsOnMobileData = booleanPreferencesKey("analysis.model_downloads_on_mobile_data")
        val ShowLibraryStatus = booleanPreferencesKey("analysis.show_library_status")
        val AppearancePalette = stringPreferencesKey("appearance.palette")
        val AppearanceMode = stringPreferencesKey("appearance.mode")
        val PureBlack = booleanPreferencesKey("appearance.pure_black")
        val SlideshowInterval = intPreferencesKey("slideshow.interval_seconds")
        val SlideshowShuffle = booleanPreferencesKey("slideshow.shuffle")
        val SlideshowTransition = stringPreferencesKey("slideshow.transition")
        val SlideshowIncludeVideos = booleanPreferencesKey("slideshow.include_videos")
        val SlideshowKeepScreenOn = booleanPreferencesKey("slideshow.keep_screen_on")
        val SlideshowRepeat = booleanPreferencesKey("slideshow.repeat")
        val SlideshowMirror = booleanPreferencesKey("slideshow.mirror_to_shared_view")
        val SlideshowHdrPhotos = booleanPreferencesKey("slideshow.hdr_photos")
        val AudioMixIntoLibrary = booleanPreferencesKey("audio.mix_into_library")
        val AudioQueueFolder = booleanPreferencesKey("audio.queue_folder")
        val AudioKinds = stringSetPreferencesKey("audio.kinds")
        val AudioIncludeInBackups = booleanPreferencesKey("audio.include_in_backups")
        val NavigationPanelSideKey = stringPreferencesKey("navigation_panel.side")
        val NavigationPanelNamesAtStart = booleanPreferencesKey("navigation_panel.names_at_start")
        val NavigationPanelNamesOnChange = booleanPreferencesKey("navigation_panel.names_on_change")
        val NavigationPanelOnScroll = stringPreferencesKey("navigation_panel.on_scroll")
        val NavigationPanelDimWhenIdle = booleanPreferencesKey("navigation_panel.dim_when_idle")
        val NavigationPanelIdleSeconds = intPreferencesKey("navigation_panel.idle_seconds")
    }

    private inline fun <reified T : Enum<T>> String.enumOrDefault(default: T): T =
        enumValues<T>().firstOrNull { it.name == this } ?: default

    private fun JSONObject.stringSet(name: String): Set<String> {
        val values = optJSONArray(name) ?: return emptySet()
        return buildSet {
            for (index in 0 until values.length()) values
                .optString(index)
                .takeIf(String::isNotBlank)
                ?.let(::add)
        }
    }

    private fun folderRuleJson(target: FolderSelectionTarget, selected: Boolean) =
        JSONObject().apply {
            put("selected", selected)
            put("volumeName", target.volumeName)
            when (target) {
                is FolderSelectionTarget.Path -> {
                    put("type", "path")
                    put("relativePath", target.relativePath)
                }
                is FolderSelectionTarget.Bucket -> {
                    put("type", "bucket")
                    put("bucketId", target.bucketId)
                }
            }
        }

    private fun encodeStoredFolderRule(entry: Map.Entry<FolderSelectionTarget, Boolean>): String =
        folderRuleJson(entry.key, entry.value).toString()

    private fun decodeStoredFolderRule(value: String): Pair<FolderSelectionTarget, Boolean>? =
        runCatching { JSONObject(value).toFolderRule() }.getOrNull()

    private fun JSONObject.toFolderRule(): Pair<FolderSelectionTarget, Boolean>? {
        val volume = optString("volumeName").takeIf(String::isNotBlank) ?: return null
        val target =
            when (optString("type")) {
                "path" ->
                    FolderSelectionPolicy.normalizeRelativePath(optString("relativePath"))?.let {
                        FolderSelectionTarget.Path(volume, it)
                    }
                "bucket" ->
                    if (has("bucketId")) FolderSelectionTarget.Bucket(volume, getLong("bucketId"))
                    else null
                else -> null
            } ?: return null
        return target to optBoolean("selected", false)
    }

    private fun JSONArray?.toFolderRules(): Map<FolderSelectionTarget, Boolean> = buildMap {
        val array = this@toFolderRules ?: return@buildMap
        for (index in 0 until array.length()) {
            runCatching { array.optJSONObject(index)?.toFolderRule() }
                .getOrNull()
                ?.let { (target, selected) -> put(target, selected) }
        }
    }
}

/** Tab-separated "key, value" lines; keys and values never hold a tab or a newline. */
internal fun encodeStringMap(map: Map<String, String>): String =
    map.entries.sortedBy { it.key }.joinToString("\n") { (key, value) -> "$key\t$value" }

internal fun decodeStringMap(text: String?): Map<String, String> =
    text.orEmpty().lineSequence().mapNotNull { line ->
        val parts = line.split('\t')
        if (parts.size == 2 && parts[0].isNotEmpty()) parts[0] to parts[1] else null
    }.toMap()
