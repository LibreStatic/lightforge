package com.librestatic.lightforge.core.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.librestatic.lightforge.core.model.AudioKind
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class PortablePreferencesRepositoryTest {
    private fun payload(value: String) = value.toByteArray(Charsets.UTF_8)

    private val all = PortablePreferenceGroup.entries.toSet()

    private suspend fun failure(reason: PortablePreferencesFailure, block: suspend () -> Unit) {
        try {
            block()
            fail("Expected $reason")
        } catch (e: PortablePreferencesException) {
            assertEquals(reason, e.reason)
        }
    }

    private fun test(block: suspend (GallerySettingsRepository, File) -> Unit) = runBlocking {
        val directory = kotlin.io.path.createTempDirectory("portable-preferences").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val file = File(directory, "test.preferences_pb")
        val store = PreferenceDataStoreFactory.create(scope = scope) { file }
        try {
            block(GallerySettingsRepository(store), file)
        } finally {
            scope.coroutineContext[Job]!!.cancelAndJoin()
            directory.deleteRecursively()
        }
    }

    @Test
    fun selectedPresentationPreservesSecurityVolumesAnalysisPlaybackAndOnboarding() =
        test { repo, _ ->
            repo.update {
                it.copy(
                    library =
                        it.library.copy(
                            folderSelectionMode = FolderSelectionMode.OnlyIncluded,
                            folderRules = mapOf(FolderSelectionTarget.Bucket("local", 55) to true),
                        ),
                    security = SecuritySettings(true, true, 15),
                    operations = OperationSettings(true, false, false),
                    analysis = AnalysisSettings(50),
                    gestures = it.gestures.copy(videoSkipSeconds = 30),
                    playback = it.playback.copy(loopVideos = true),
                )
            }
            val before = repo.settings.first()
            val bytes =
                payload(
                    """{"schemaVersion":5,"thumbnails":{"gridColumns":7},"library":{"sort":"Name","folderSelectionMode":"AllExceptExcluded","folderRules":[]},"security":{"appLockEnabled":false},"analysis":{"fullAnalysisMinimumBatteryPercent":20},"operations":{"skipAppDeleteConfirmation":true},"gestures":{"onboardingShown":false,"pinchZoom":false},"playback":{"loopVideos":false}}"""
                )
            val review = repo.review(bytes, UUID.randomUUID().toString())
            assertEquals(all, review.availableGroups)
            repo.apply(bytes, review, setOf(PortablePreferenceGroup.Presentation))
            val after = repo.settings.first()
            assertEquals(7, after.thumbnails.gridColumns)
            assertEquals(LibrarySort.Name, after.library.sort)
            assertEquals(before.library.folderRules, after.library.folderRules)
            assertEquals(before.library.folderSelectionMode, after.library.folderSelectionMode)
            assertEquals(before.security, after.security)
            assertEquals(before.operations, after.operations)
            assertEquals(before.analysis, after.analysis)
            assertEquals(before.playback, after.playback)
            assertEquals(before.gestures, after.gestures)
        }

    @Test
    fun frameInterpolationEngineRestoresFromBackupAndRejectsUnknownNames() = test { repo, _ ->
        val bytes = payload("""{"playback":{"frameInterpolationEngine":"Gpu"}}""")
        val review = repo.review(bytes, UUID.randomUUID().toString())
        repo.apply(bytes, review, review.availableGroups)
        assertEquals(FrameInterpolationEngine.Gpu, repo.settings.first().playback.frameInterpolationEngine)

        // Unknown names are rejected by the strict backup path, as for the other enum fields.
        failure(PortablePreferencesFailure.InvalidPayload) {
            repo.review(
                payload("""{"playback":{"frameInterpolationEngine":"Quantum"}}"""),
                UUID.randomUUID().toString(),
            )
        }
        assertEquals(FrameInterpolationEngine.Gpu, repo.settings.first().playback.frameInterpolationEngine)
    }

    @Test
    fun fullImportFallsBackToAutomaticForMissingOrUnknownEngine() = test { repo, _ ->
        repo.update { it.copy(playback = it.playback.copy(frameInterpolationEngine = FrameInterpolationEngine.Gpu)) }
        repo.importJson(org.json.JSONObject("""{"playback":{"frameInterpolationEngine":"Quantum"}}"""))
        assertEquals(FrameInterpolationEngine.Automatic, repo.settings.first().playback.frameInterpolationEngine)
        repo.update { it.copy(playback = it.playback.copy(frameInterpolationEngine = FrameInterpolationEngine.Gpu)) }
        repo.importJson(org.json.JSONObject("""{"playback":{"loopVideos":true}}"""))
        assertEquals(FrameInterpolationEngine.Automatic, repo.settings.first().playback.frameInterpolationEngine)
    }

    @Test
    fun playbackAndGesturesApplyOnlyPresentFieldsAndRestoreOldToggleKeys() = test { repo, _ ->
        repo.update { it.copy(gestures = it.gestures.copy(videoSkipSeconds = 30)) }
        // onboardingShown was removed and is ignored; the thumbnail and rotate toggles keep their
        // original key names, so older exports restore them.
        val bytes =
            payload(
                """{"playback":{"loopVideos":true,"videoScrubbingMode":"LegacySeekBar"},"gestures":{"pinchZoom":false,"photoMaxZoom":3.5,"onboardingShown":false,"rotatePhotos":false,"panoramasFillScreen":true,"movePhotoPastEdges":false},"thumbnails":{"featurePhotos":false,"animateMedia":true,"showFileType":false,"markFavorites":false}}"""
            )
        val review = repo.review(bytes, UUID.randomUUID().toString())
        assertEquals(11, review.differences.size)
        repo.apply(bytes, review, review.availableGroups)
        val after = repo.settings.first()
        assertTrue(after.gestures.panoramasFillScreen)
        assertFalse(after.gestures.movePhotoPastEdges)
        assertFalse(after.thumbnails.featurePhotos)
        assertTrue(after.playback.loopVideos)
        assertTrue(after.playback.autoplayVideos)
        assertEquals(VideoScrubbingMode.LegacySeekBar, after.playback.videoScrubbingMode)
        assertFalse(after.gestures.pinchZoom)
        assertEquals(30, after.gestures.videoSkipSeconds)
        assertEquals(3.5f, after.gestures.photoMaxZoom)
        assertFalse(after.gestures.rotatePhotos)
        assertTrue(after.thumbnails.animateMedia)
        assertFalse(after.thumbnails.showFileType)
        assertFalse(after.thumbnails.markFavorites)
    }

    @Test
    fun swipeUpForDetailsPersistsAndImportsWhileOlderExportsKeepIt() = test { repo, _ ->
        assertTrue(repo.settings.first().gestures.swipeUpForDetails)
        repo.update { it.copy(gestures = it.gestures.copy(swipeUpForDetails = false)) }
        assertFalse(repo.settings.first().gestures.swipeUpForDetails)

        // An export without the field leaves the current choice alone.
        val older = payload("""{"gestures":{"pinchZoom":false}}""")
        val olderReview = repo.review(older, UUID.randomUUID().toString())
        assertTrue(olderReview.differences.none { it.field == PortablePreferenceField.SwipeUp })
        repo.apply(older, olderReview, olderReview.availableGroups)
        assertFalse(repo.settings.first().gestures.swipeUpForDetails)

        val bytes = payload("""{"gestures":{"swipeUpForDetails":true}}""")
        val review = repo.review(bytes, UUID.randomUUID().toString())
        val difference = review.differences.single { it.field == PortablePreferenceField.SwipeUp }
        assertEquals("false", difference.currentValue)
        assertEquals("true", difference.importedValue)
        repo.apply(bytes, review, review.availableGroups)
        assertTrue(repo.settings.first().gestures.swipeUpForDetails)
    }

    @Test
    fun viewerGesturesPersistAndImportWhileOlderExportsKeepThem() = test { repo, _ ->
        fun GestureSettings.added() =
            listOf(tapSidesToChange, oneToOneZoom, oneFingerZoom, videoTapTimesToSkip, videoDragToSeek)
        val defaults = listOf(true, false, true, true, false)
        val opposite = defaults.map { !it }
        assertEquals(defaults, repo.settings.first().gestures.added())
        repo.update {
            it.copy(
                gestures = it.gestures.copy(
                    tapSidesToChange = false,
                    oneToOneZoom = true,
                    oneFingerZoom = false,
                    videoTapTimesToSkip = false,
                    videoDragToSeek = true,
                ),
            )
        }
        assertEquals(opposite, repo.settings.first().gestures.added())

        val older = payload("""{"gestures":{"pinchZoom":false}}""")
        val olderReview = repo.review(older, UUID.randomUUID().toString())
        repo.apply(older, olderReview, olderReview.availableGroups)
        assertEquals(opposite, repo.settings.first().gestures.added())

        val bytes = payload(
            """{"gestures":{"tapSidesToChange":true,"oneToOneZoom":false,"oneFingerZoom":true,"videoTapTimesToSkip":true,"videoDragToSeek":false}}""",
        )
        val review = repo.review(bytes, UUID.randomUUID().toString())
        assertEquals(5, review.differences.size)
        repo.apply(bytes, review, review.availableGroups)
        assertEquals(defaults, repo.settings.first().gestures.added())
    }

    @Test
    fun concurrentReviewsOnlyOneCommitsAndForgedDiffRejected() = test { repo, _ ->
        val bytes = payload("""{"thumbnails":{"gridColumns":6}}""")
        val a = repo.review(bytes, UUID.randomUUID().toString())
        val b = repo.review(bytes, UUID.randomUUID().toString())
        coroutineScope {
            val results =
                listOf(a, b)
                    .map { review ->
                        async { runCatching { repo.apply(bytes, review, review.availableGroups) } }
                    }
                    .awaitAll()
            assertEquals(1, results.count { it.isSuccess })
            assertEquals(
                PortablePreferencesFailure.Conflict,
                (results.single { it.isFailure }.exceptionOrNull() as PortablePreferencesException)
                    .reason,
            )
        }
        val current = repo.review(bytes, UUID.randomUUID().toString())
        failure(PortablePreferencesFailure.Conflict) {
            repo.apply(bytes, current.copy(differences = emptyList()), current.availableGroups)
        }
        assertEquals(6, repo.settings.first().thumbnails.gridColumns)
    }

    @Test
    fun resetKeepsReceiptAndReplayDoesNotRestoreOldSettings() = test { repo, _ ->
        val bytes = payload("""{"thumbnails":{"gridColumns":8},"playback":{"loopVideos":true}}""")
        val review = repo.review(bytes, UUID.randomUUID().toString())
        repo.apply(bytes, review, review.availableGroups)
        repo.reset()
        val refreshed = repo.review(bytes, review.operationId)
        assertTrue(refreshed.alreadyApplied)
        val repeated = repo.apply(bytes, review, review.availableGroups)
        assertTrue(repeated.alreadyApplied)
        assertEquals(GallerySettings(), repo.settings.first())
        failure(PortablePreferencesFailure.OperationMismatch) {
            repo.apply(bytes, review, setOf(PortablePreferenceGroup.Playback))
        }
        failure(PortablePreferencesFailure.OperationMismatch) {
            repo.review(payload("{}"), review.operationId)
        }
    }

    @Test
    fun receiptSurvivesRealDataStoreCloseAndReopen() = runBlocking {
        val directory = kotlin.io.path.createTempDirectory("portable-reopen").toFile()
        val file = File(directory, "settings.preferences_pb")
        var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val bytes = payload("""{"playback":{"loopVideos":true}}""")
        try {
            var repo =
                GallerySettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { file })
            val review = repo.review(bytes, UUID.randomUUID().toString())
            repo.apply(bytes, review, review.availableGroups)
            scope.coroutineContext[Job]!!.cancelAndJoin()
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            repo =
                GallerySettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { file })
            repo.update { it.copy(playback = it.playback.copy(loopVideos = false)) }
            assertTrue(repo.apply(bytes, review, review.availableGroups).alreadyApplied)
            assertFalse(repo.settings.first().playback.loopVideos)
        } finally {
            scope.coroutineContext[Job]!!.cancelAndJoin()
            directory.deleteRecursively()
        }
    }

    @Test
    fun ordinaryUpdateAndLegacyImportInvalidateReview() = test { repo, _ ->
        val bytes = payload("""{"playback":{"loopVideos":true}}""")
        var review = repo.review(bytes, UUID.randomUUID().toString())
        repo.update { it.copy(thumbnails = it.thumbnails.copy(gridColumns = 4)) }
        failure(PortablePreferencesFailure.Conflict) {
            repo.apply(bytes, review, review.availableGroups)
        }
        review = repo.review(bytes, UUID.randomUUID().toString())
        repo.importJson(org.json.JSONObject("{}"))
        failure(PortablePreferencesFailure.Conflict) {
            repo.apply(bytes, review, review.availableGroups)
        }
    }

    @Test
    fun videoPlaybackSpeedRoundTripsAndFallsBackToNormalWhenInvalid() = test { repo, _ ->
        assertEquals(1f, repo.settings.first().playback.videoPlaybackSpeed)
        repo.update { it.copy(playback = it.playback.copy(videoPlaybackSpeed = 0.25f)) }
        assertEquals(0.25f, repo.settings.first().playback.videoPlaybackSpeed)
        assertEquals(0.25, repo.exportJson().getJSONObject("playback").getDouble("videoPlaybackSpeed"), 0.0)

        repo.update { it.copy(playback = it.playback.copy(videoPlaybackSpeed = 1.6f)) }
        assertEquals(1f, repo.settings.first().playback.videoPlaybackSpeed)

        repo.importJson(org.json.JSONObject().put("playback", org.json.JSONObject().put("videoPlaybackSpeed", 1.5)))
        assertEquals(1.5f, repo.settings.first().playback.videoPlaybackSpeed)
        repo.importJson(org.json.JSONObject().put("playback", org.json.JSONObject().put("videoPlaybackSpeed", 9.0)))
        assertEquals(1f, repo.settings.first().playback.videoPlaybackSpeed)
    }

    @Test
    fun preferredTrackLanguagesRoundTripAndDropUnknownValues() = test { repo, _ ->
        assertEquals("", repo.settings.first().playback.preferredAudioLanguage)
        repo.update { it.copy(playback = it.playback.copy(preferredAudioLanguage = "es", preferredSubtitleLanguage = "pt-BR")) }
        assertEquals("es", repo.settings.first().playback.preferredAudioLanguage)
        assertEquals("pt-BR", repo.settings.first().playback.preferredSubtitleLanguage)
        assertEquals("pt-BR", repo.exportJson().getJSONObject("playback").getString("preferredSubtitleLanguage"))

        repo.importJson(org.json.JSONObject().put("playback", org.json.JSONObject().put("preferredAudioLanguage", "garbage!")))
        assertEquals("", repo.settings.first().playback.preferredAudioLanguage)
    }

    @Test
    fun autoPictureInPictureDefaultsOnAndRoundTrips() = test { repo, _ ->
        assertEquals(true, repo.settings.first().playback.autoPictureInPicture)
        repo.update { it.copy(playback = it.playback.copy(autoPictureInPicture = false)) }
        assertEquals(false, repo.settings.first().playback.autoPictureInPicture)
        assertEquals(false, repo.exportJson().getJSONObject("playback").getBoolean("autoPictureInPicture"))
        repo.importJson(org.json.JSONObject().put("playback", org.json.JSONObject().put("autoPictureInPicture", true)))
        assertEquals(true, repo.settings.first().playback.autoPictureInPicture)
    }

    @Test
    fun backgroundAudioDefaultsOffAndRoundTrips() = test { repo, _ ->
        assertEquals(false, repo.settings.first().playback.backgroundAudio)
        repo.update { it.copy(playback = it.playback.copy(backgroundAudio = true)) }
        assertEquals(true, repo.settings.first().playback.backgroundAudio)
        assertEquals(true, repo.exportJson().getJSONObject("playback").getBoolean("backgroundAudio"))
        repo.importJson(org.json.JSONObject().put("playback", org.json.JSONObject().put("backgroundAudio", false)))
        assertEquals(false, repo.settings.first().playback.backgroundAudio)
    }

    @Test
    fun audioStaysApartPlaysTheFolderAndIsNotCopiedUntilChosen() = test { repo, _ ->
        val defaults = repo.settings.first().audio
        assertFalse(defaults.mixIntoLibrary)
        assertTrue(defaults.queueFolder)
        assertFalse(defaults.includeInBackups)
        assertEquals(setOf(AudioKind.Music, AudioKind.Recording, AudioKind.VoiceNote), defaults.kinds)
    }

    @Test
    fun everyAudioChoiceIsKeptAndTravelsInAnExport() = test { repo, _ ->
        val chosen = AudioSettings(
            mixIntoLibrary = true, queueFolder = false,
            kinds = setOf(AudioKind.Ringtone, AudioKind.Music), includeInBackups = true,
        )
        repo.update { it.copy(audio = chosen) }
        assertEquals(chosen, repo.settings.first().audio)
        val exported = repo.exportJson()
        repo.update { it.copy(audio = AudioSettings()) }
        assertEquals(AudioSettings(), repo.settings.first().audio)
        repo.importJson(exported)
        assertEquals(chosen, repo.settings.first().audio)
        // An export made before audio existed.
        repo.importJson(org.json.JSONObject("""{"playback":{"loopVideos":true}}"""))
        assertEquals(AudioSettings(), repo.settings.first().audio)
    }

    @Test
    fun noKindOfAudioAtAllMeansTheUsualOnes() = test { repo, _ ->
        repo.update { it.copy(audio = it.audio.copy(kinds = emptySet())) }
        assertEquals(AudioKind.Default, repo.settings.first().audio.kinds)
        repo.importJson(org.json.JSONObject("""{"audio":{"kinds":"hologram"}}"""))
        assertEquals(AudioKind.Default, repo.settings.first().audio.kinds)
    }

    @Test
    fun audioChoicesAreReviewedByGroupInAPortableImport() = test { repo, _ ->
        val bytes = payload("""{"audio":{"mixIntoLibrary":true,"queueFolder":false,"kinds":"ringtone,hologram,music","includeInBackups":true}}""")
        val review = repo.review(bytes, UUID.randomUUID().toString())
        assertEquals("music,ringtone", review.differences.single { it.field == PortablePreferenceField.AudioKinds }.importedValue)
        repo.apply(bytes, review, setOf(PortablePreferenceGroup.Presentation))
        assertEquals(
            AudioSettings(true, queueFolder = true, kinds = setOf(AudioKind.Music, AudioKind.Ringtone), includeInBackups = true),
            repo.settings.first().audio,
        )
        failure(PortablePreferencesFailure.InvalidPayload) {
            repo.review(payload("""{"audio":{"kinds":"hologram"}}"""), UUID.randomUUID().toString())
        }
    }

    @Test
    fun castToTvDefaultsOnAndRoundTrips() = test { repo, _ ->
        assertEquals(true, repo.settings.first().playback.castToTv)
        repo.update { it.copy(playback = it.playback.copy(castToTv = false)) }
        assertEquals(false, repo.settings.first().playback.castToTv)
        assertEquals(false, repo.exportJson().getJSONObject("playback").getBoolean("castToTv"))
        repo.importJson(org.json.JSONObject().put("playback", org.json.JSONObject().put("castToTv", true)))
        assertEquals(true, repo.settings.first().playback.castToTv)
    }

    @Test
    fun hdrPhotoFlagsDefaultAndRoundTrip() = test { repo, _ ->
        val defaults = repo.settings.first()
        assertEquals(true, defaults.playback.viewerHdrPhotos)
        assertEquals(false, defaults.slideshow.hdrPhotos)
        repo.update {
            it.copy(
                playback = it.playback.copy(viewerHdrPhotos = false),
                slideshow = it.slideshow.copy(hdrPhotos = true),
            )
        }
        assertEquals(false, repo.settings.first().playback.viewerHdrPhotos)
        assertEquals(true, repo.settings.first().slideshow.hdrPhotos)
        assertEquals(false, repo.exportJson().getJSONObject("playback").getBoolean("viewerHdrPhotos"))
        assertEquals(true, repo.exportJson().getJSONObject("slideshow").getBoolean("hdrPhotos"))
    }

    @Test
    fun sphereGyroIsOffByDefaultAndRoundTrips() = test { repo, _ ->
        assertEquals(false, repo.settings.first().playback.sphereGyro)
        repo.update { it.copy(playback = it.playback.copy(sphereGyro = true)) }
        assertEquals(true, repo.settings.first().playback.sphereGyro)
        assertEquals(true, repo.exportJson().getJSONObject("playback").getBoolean("sphereGyro"))
    }

    @Test
    fun slideshowOptionsTravelInThePlaybackGroup() = test { repo, _ ->
        val bytes = payload(
            """{"slideshow":{"intervalSeconds":30,"shuffle":true,"transition":"KenBurns","includeVideos":false,"keepScreenOn":false,"repeat":false,"mirrorToSharedView":true,"hdrPhotos":true}}"""
        )
        val review = repo.review(bytes, UUID.randomUUID().toString())
        assertEquals(setOf(PortablePreferenceGroup.Playback), review.availableGroups)
        assertEquals(SlideshowSettings(), repo.settings.first().slideshow)
        repo.apply(bytes, review, setOf(PortablePreferenceGroup.Playback))
        assertEquals(
            SlideshowSettings(
                intervalSeconds = 30,
                shuffle = true,
                transition = SlideshowTransition.KenBurns,
                includeVideos = false,
                keepScreenOn = false,
                repeat = false,
                mirrorToSharedView = true,
                hdrPhotos = true,
            ),
            repo.settings.first().slideshow,
        )
    }

    @Test
    fun slideshowSettingsDefaultRoundTripAndNormalizeInterval() = test { repo, _ ->
        val defaults = repo.settings.first().slideshow
        assertEquals(SlideshowSettings(), defaults)
        assertEquals(5, defaults.intervalSeconds)
        assertEquals(true, defaults.repeat)
        assertEquals(false, defaults.mirrorToSharedView)

        val custom = SlideshowSettings(
            intervalSeconds = 30,
            shuffle = true,
            transition = SlideshowTransition.KenBurns,
            includeVideos = false,
            keepScreenOn = false,
            repeat = false,
            mirrorToSharedView = true,
        )
        repo.update { it.copy(slideshow = custom) }
        assertEquals(custom, repo.settings.first().slideshow)
        val exported = repo.exportJson().getJSONObject("slideshow")
        assertEquals(30, exported.getInt("intervalSeconds"))
        assertEquals("KenBurns", exported.getString("transition"))

        repo.update { it.copy(slideshow = it.slideshow.copy(intervalSeconds = 7)) }
        assertEquals(5, repo.settings.first().slideshow.intervalSeconds)

        repo.importJson(org.json.JSONObject().put("slideshow", org.json.JSONObject().put("intervalSeconds", 10).put("repeat", true)))
        assertEquals(10, repo.settings.first().slideshow.intervalSeconds)
        assertEquals(true, repo.settings.first().slideshow.repeat)
    }

    @Test
    fun malformedOversizedDeepAndWrongTypedPayloadsRejectBeforeWrite() = test { repo, _ ->
        val invalid =
            listOf(
                ByteArray(PortablePreferencesCodec.MaxBytes + 1),
                byteArrayOf(0xc3.toByte(), 0x28),
                payload("""{"thumbnails":{"gridColumns":100}}"""),
                payload("""{"playback":{"loopVideos":"true"}}"""),
                payload("""{"schemaVersion":999} """),
                payload("""{"schemaVersion":4294967297}"""),
                payload("{} {}"),
                payload("[".repeat(17) + "]".repeat(17)),
                payload("""{"gestures":{"videoSkipSeconds":7}}"""),
                payload("""{"gestures":{"videoFastSpeed":2.5}}"""),
                payload("""{"gestures":{"videoHoldLeft":"Teleport"}}"""),
                payload("""{"gestures":{"videoDoubleTapCenter":"Teleport"}}"""),
                payload("""{"gestures":{"slowMotionDragMode":"Teleport"}}"""),
                payload("""{"library":{"sort":"unknown"}}"""),
            )
        invalid.forEach { bytes ->
            failure(PortablePreferencesFailure.InvalidPayload) {
                repo.review(bytes, UUID.randomUUID().toString())
            }
        }
        assertEquals(GallerySettings(), repo.settings.first())
        try {
            PortablePreferencesCodec.readBounded(
                ByteArray(PortablePreferencesCodec.MaxBytes + 1).inputStream()
            )
            fail("Unbounded input accepted")
        } catch (_: IllegalArgumentException) {}
    }

    @Test
    fun fullReceiptLedgerRejectsWithoutEvictingReplayProtection() = test { repo, _ ->
        val bytes = payload("""{"playback":{"loopVideos":true}}""")
        val first = repo.review(bytes, UUID.randomUUID().toString())
        repo.apply(bytes, first, first.availableGroups)
        repeat(PortablePreferencesCodec.MaxReceipts - 1) {
            val review = repo.review(bytes, UUID.randomUUID().toString())
            repo.apply(bytes, review, review.availableGroups)
        }
        val rejected = repo.review(bytes, UUID.randomUUID().toString())
        failure(PortablePreferencesFailure.ReceiptLimit) {
            repo.apply(bytes, rejected, rejected.availableGroups)
        }
        repo.reset()
        assertTrue(repo.apply(bytes, first, first.availableGroups).alreadyApplied)
        assertFalse(repo.settings.first().playback.loopVideos)
    }

    @Test
    fun albumSidePanelChoicePersistsAndRoundTripsThroughJson() = test { repo, _ ->
        assertNull(repo.settings.first().library.albumSidePanelOpen)
        repo.update { it.copy(library = it.library.copy(albumSidePanelOpen = false)) }
        assertEquals(false, repo.settings.first().library.albumSidePanelOpen)
        val exported = repo.exportJson()
        repo.reset()
        assertNull(repo.settings.first().library.albumSidePanelOpen)
        repo.importJson(exported)
        assertEquals(false, repo.settings.first().library.albumSidePanelOpen)
        repo.update { it.copy(library = it.library.copy(albumSidePanelOpen = null)) }
        assertNull(repo.settings.first().library.albumSidePanelOpen)
    }

    @Test
    fun spacingAndCornersStartAsTheyWereAndTravelWithThePresentationGroup() = test { repo, _ ->
        fun GallerySettings.look() = thumbnails.spacing to thumbnails.roundedCorners
        assertEquals(GridSpacing.Small to false, repo.settings.first().look())
        repo.update { it.copy(thumbnails = it.thumbnails.copy(spacing = GridSpacing.Large, roundedCorners = true)) }
        assertEquals(GridSpacing.Large to true, repo.settings.first().look())
        val exported = repo.exportJson()
        repo.reset()
        assertEquals(GridSpacing.Small to false, repo.settings.first().look())
        repo.importJson(exported)
        assertEquals(GridSpacing.Large to true, repo.settings.first().look())
        // A file from before these settings keeps the current choice.
        val other = payload("""{"thumbnails":{"gridColumns":4}}""")
        repo.apply(other, repo.review(other, UUID.randomUUID().toString()), setOf(PortablePreferenceGroup.Presentation))
        assertEquals(GridSpacing.Large to true, repo.settings.first().look())
        val none = payload("""{"thumbnails":{"spacing":"None","roundedCorners":false}}""")
        repo.apply(none, repo.review(none, UUID.randomUUID().toString()), setOf(PortablePreferenceGroup.Presentation))
        assertEquals(GridSpacing.None to false, repo.settings.first().look())
    }

    @Test
    fun tileDetailsDefaultsOffRoundTripsAndTravelsWithThePresentationGroup() = test { repo, _ ->
        assertFalse(repo.settings.first().thumbnails.showTileDetails)
        repo.update { it.copy(thumbnails = it.thumbnails.copy(showTileDetails = true)) }
        assertTrue(repo.settings.first().thumbnails.showTileDetails)
        val exported = repo.exportJson()
        repo.reset()
        assertFalse(repo.settings.first().thumbnails.showTileDetails)
        repo.importJson(exported)
        assertTrue(repo.settings.first().thumbnails.showTileDetails)
        // A partial file without the field keeps the current choice.
        val other = payload("""{"thumbnails":{"gridColumns":4}}""")
        repo.apply(other, repo.review(other, UUID.randomUUID().toString()), setOf(PortablePreferenceGroup.Presentation))
        assertTrue(repo.settings.first().thumbnails.showTileDetails)
        val off = payload("""{"thumbnails":{"showTileDetails":false}}""")
        repo.apply(off, repo.review(off, UUID.randomUUID().toString()), setOf(PortablePreferenceGroup.Presentation))
        assertFalse(repo.settings.first().thumbnails.showTileDetails)
    }

    @Test
    fun gridScreensStayOnTheDeviceAndSurviveImportsThatDoNotChangeTheCount() = test { repo, _ ->
        val outside = GridScreen.of(1080, 2520, 2.75f)
        val inside = GridScreen.of(2232, 2484, 2.75f)
        repo.update { it.copy(thumbnails = it.thumbnails.copy(gridColumns = 5)) }
        repo.rememberGridScreen(outside)
        repo.rememberGridScreen(inside)
        repo.update { it.copy(thumbnails = it.thumbnails.withColumnsOn(inside, 9)) }
        suspend fun columns() = repo.settings.first().thumbnails.let { it.columnsOn(outside) to it.columnsOn(inside) }
        assertEquals(5 to 9, columns())

        val exported = repo.exportJson()
        assertFalse(exported.toString().contains("gridScreens"))
        repo.importJson(exported)
        assertEquals(5 to 9, columns())
        val other = payload("""{"playback":{"loopVideos":true}}""")
        repo.apply(other, repo.review(other, UUID.randomUUID().toString()), setOf(PortablePreferenceGroup.Playback))
        assertEquals(5 to 9, columns())

        // Another count belongs to the screen in use when it is imported.
        val count = payload("""{"thumbnails":{"gridColumns":4}}""")
        repo.apply(count, repo.review(count, UUID.randomUUID().toString()), setOf(PortablePreferenceGroup.Presentation))
        repo.rememberGridScreen(inside)
        assertEquals(AutoGridColumns to 4, columns())

        val off = payload("""{"thumbnails":{"gridColumnsPerScreen":false}}""")
        repo.apply(off, repo.review(off, UUID.randomUUID().toString()), setOf(PortablePreferenceGroup.Presentation))
        assertEquals(4 to 4, columns())
    }

    @Test
    fun tileDetailsKeepTheChoiceMadeWhenItOnlyCoveredSearch() = runBlocking {
        val directory = kotlin.io.path.createTempDirectory("tile-details").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = PreferenceDataStoreFactory.create(scope = scope) { File(directory, "test.preferences_pb") }
        try {
            val legacy = booleanPreferencesKey("thumbnails.search_result_details")
            store.edit { it[legacy] = true }
            val repo = GallerySettingsRepository(store)
            assertTrue(repo.settings.first().thumbnails.showTileDetails)
            // An unrelated change moves the choice to its new place.
            repo.update { it.copy(thumbnails = it.thumbnails.copy(gridColumns = 4)) }
            assertTrue(repo.settings.first().thumbnails.showTileDetails)
            assertNull(store.data.first()[legacy])
            repo.update { it.copy(thumbnails = it.thumbnails.copy(showTileDetails = false)) }
            assertFalse(repo.settings.first().thumbnails.showTileDetails)

            val older = payload("""{"thumbnails":{"searchResultDetails":true}}""")
            repo.apply(older, repo.review(older, UUID.randomUUID().toString()), setOf(PortablePreferenceGroup.Presentation))
            assertTrue(repo.settings.first().thumbnails.showTileDetails)
            repo.reset()
            repo.importJson(org.json.JSONObject("""{"thumbnails":{"searchResultDetails":true}}"""))
            assertTrue(repo.settings.first().thumbnails.showTileDetails)
        } finally {
            scope.coroutineContext[Job]!!.cancelAndJoin()
            directory.deleteRecursively()
        }
    }

    @Test
    fun appearancePersistsRoundTripsAndFallsBackOnUnknownValues() = test { repo, _ ->
        assertEquals(AppearanceSettings(), repo.settings.first().appearance)
        val chosen = AppearanceSettings(ThemePalette.Warm, ThemeMode.Dark, pureBlack = true)
        repo.update { it.copy(appearance = chosen) }
        assertEquals(chosen, repo.settings.first().appearance)
        val exported = repo.exportJson()
        repo.reset()
        assertEquals(AppearanceSettings(), repo.settings.first().appearance)
        repo.importJson(exported)
        assertEquals(chosen, repo.settings.first().appearance)
        repo.importJson(
            org.json.JSONObject(
                """{"schemaVersion":5,"appearance":{"palette":"Sepia","mode":"Dusk","pureBlack":true}}"""
            )
        )
        assertEquals(
            AppearanceSettings(ThemePalette.MaterialYou, ThemeMode.System, pureBlack = true),
            repo.settings.first().appearance,
        )
    }

    @Test
    fun minimalistBlackIsAlwaysDarkAndPureBlack() {
        val minimalist = AppearanceSettings(ThemePalette.MinimalistBlack, ThemeMode.Light)
        assertEquals(true, minimalist.isDark(systemDark = false))
        assertEquals(true, minimalist.isPureBlack(systemDark = false))
        val amoled = AppearanceSettings(pureBlack = true)
        assertEquals(false, amoled.isPureBlack(systemDark = false))
        assertEquals(true, amoled.isPureBlack(systemDark = true))
        assertEquals(false, amoled.copy(mode = ThemeMode.Light).isPureBlack(systemDark = true))
    }

    @Test
    fun dismissedWarningsPersistAndRoundTripThroughTheBackup() = test { repo, _ ->
        val all = DismissibleWarning.entries.toSet()
        assertTrue(DismissibleWarning.VirtualCropPortableExport in all)
        assertEquals(emptySet<DismissibleWarning>(), repo.settings.first().operations.dismissedWarnings)
        repo.update {
            it.copy(operations = it.operations.copy(dismissedWarnings = all))
        }
        assertEquals(
            all,
            repo.settings.first().operations.dismissedWarnings,
        )
        val exported = repo.exportJson()
        repo.reset()
        assertEquals(emptySet<DismissibleWarning>(), repo.settings.first().operations.dismissedWarnings)
        repo.importJson(exported)
        assertEquals(
            all,
            repo.settings.first().operations.dismissedWarnings,
        )
    }

    @Test
    fun backupsWithoutDismissedWarningsDismissNothingAndUnknownKeysAreIgnored() = test { repo, _ ->
        repo.update {
            it.copy(operations = it.operations.copy(dismissedWarnings = setOf(DismissibleWarning.VirtualCropShare)))
        }
        repo.importJson(org.json.JSONObject("""{"operations":{"skipAppDeleteConfirmation":true}}"""))
        assertEquals(emptySet<DismissibleWarning>(), repo.settings.first().operations.dismissedWarnings)

        repo.importJson(
            org.json.JSONObject("""{"operations":{"dismissedWarnings":["from_the_future","virtual_crop_share","virtual_crop_portable_export"]}}"""),
        )
        assertEquals(
            setOf(DismissibleWarning.VirtualCropShare, DismissibleWarning.VirtualCropPortableExport),
            repo.settings.first().operations.dismissedWarnings,
        )
    }

    @Test
    fun videoGestureFieldsRoundTripThroughPortablePayload() = test { repo, _ ->
        val bytes =
            payload(
                """{"gestures":{"videoHoldLeft":"None","videoHoldCenter":"FastForward","videoHoldRight":"SlowMotion","videoFastSpeed":3,"slowMotionDragMode":"Scrub","videoFastForwardAudio":false,"videoHoldLiveSpeed":false,"videoDoubleTapLeft":"PlayPause","videoDoubleTapCenter":"None","videoDoubleTapRight":"Zoom","videoTwoFingerPlayPause":false}}"""
            )
        val review = repo.review(bytes, UUID.randomUUID().toString())
        repo.apply(bytes, review, review.availableGroups)
        val g = repo.settings.first().gestures
        assertEquals(VideoHoldAction.None, g.videoHoldLeft)
        assertEquals(VideoHoldAction.FastForward, g.videoHoldCenter)
        assertEquals(VideoHoldAction.SlowMotion, g.videoHoldRight)
        assertEquals(3f, g.videoFastSpeed)
        assertEquals(SlowMotionDragMode.Scrub, g.slowMotionDragMode)
        assertFalse(g.videoFastForwardAudio)
        assertFalse(g.videoHoldLiveSpeed)
        assertEquals(VideoDoubleTapAction.PlayPause, g.videoDoubleTapLeft)
        assertEquals(VideoDoubleTapAction.None, g.videoDoubleTapCenter)
        assertEquals(VideoDoubleTapAction.Zoom, g.videoDoubleTapRight)
        assertFalse(g.videoTwoFingerPlayPause)
        // Export and re-import keeps every field.
        val exported = repo.exportJson()
        repo.update { GallerySettings() }
        repo.importJson(exported)
        assertEquals(g, repo.settings.first().gestures)
    }

    @Test
    fun absentDoubleTapZonesMigrateFromLegacyToggles() = test { repo, _ ->
        suspend fun zones(json: String): Triple<VideoDoubleTapAction, VideoDoubleTapAction, VideoDoubleTapAction> {
            repo.importJson(org.json.JSONObject(json))
            val g = repo.settings.first().gestures
            return Triple(g.videoDoubleTapLeft, g.videoDoubleTapCenter, g.videoDoubleTapRight)
        }
        val z = VideoDoubleTapAction.Zoom
        val n = VideoDoubleTapAction.None
        assertEquals(Triple(z, z, z), zones("""{"gestures":{"videoSeek":false,"doubleTapZoom":true}}"""))
        assertEquals(Triple(n, n, n), zones("""{"gestures":{"videoSeek":false,"doubleTapZoom":false}}"""))
        assertEquals(
            Triple(VideoDoubleTapAction.SeekBack, z, VideoDoubleTapAction.SeekForward),
            zones("""{"gestures":{"videoSeek":true,"doubleTapZoom":true}}"""),
        )
        assertEquals(
            Triple(VideoDoubleTapAction.SeekBack, n, VideoDoubleTapAction.SeekForward),
            zones("""{"gestures":{"videoSeek":true,"doubleTapZoom":false}}"""),
        )
        assertEquals(
            Triple(n, z, n),
            zones("""{"gestures":{"videoSeek":false,"videoDoubleTapCenter":"Zoom","videoDoubleTapLeft":"None","videoDoubleTapRight":"None"}}"""),
        )
    }
}
