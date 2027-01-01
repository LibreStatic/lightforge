package com.librestatic.lightforge.core.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.PowerManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.librestatic.lightforge.core.database.AnalysedPhotos
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.ServerItemEntity
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.ServerVolume
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The photos of servers that are already here, looked at with a charger only. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ServerPhotoAnalysisTest {
    @get:Rule val folder = TemporaryFolder()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database = Room.inMemoryDatabaseBuilder(context, GalleryDatabase::class.java)
        .addCallback(AnalysedPhotos.Callback).allowMainThreadQueries().build()
    private val items = database.serverItemsDao()

    /** What the app already downloaded, by the name of the photo. */
    private val saved = mutableMapOf<String, File>()
    private val askedFor = mutableListOf<String>()
    private val looked = mutableListOf<String>()
    private var wanted = All
    private var charging = true
    private var readable = true
    private var whileLooking: suspend () -> Unit = {}

    @After fun close() {
        LocalAnalysisForegroundState.setForeground(false)
        database.close()
    }

    private suspend fun photo(name: String, isSaved: Boolean = true, video: Boolean = false): Long {
        items.insert(
            listOf(
                ServerItemEntity(
                    connectionId = "nas", folder = "/p", displayName = name, mediaType = if (video) 3 else 1, mimeType = "image/jpeg",
                    sizeBytes = 10, modifiedMillis = 5_000, dateTakenMillis = 5_000, timelineSortMillis = 5_000, width = 1, height = 1,
                    durationMillis = 0, isAnimated = false, isFavorite = false, archivedAtMillis = null, firstSeenMillis = 1,
                    missingSinceMillis = null, nameSortKey = name, pathSortKey = "/p/" + name,
                ),
            ),
        )
        if (isSaved) saved[name] = folder.newFile(name)
        return items.item("nas", "/p", name)!!.itemId
    }

    private fun analyzer() = ServerPhotoAnalyzer(
        database,
        saved = { item -> askedFor += item.displayName; saved[item.displayName] },
        wanted = { wanted },
        mayGoOn = {
            MlExecutionController(
                ThermalStatusProvider { PowerManager.THERMAL_STATUS_NONE },
                ServerPhotoAnalysisWorker.chargerOnly { AnalysisBatteryState(100, charging) },
                userWorkloadActive = { false },
            ).decide(consent = true, paused = false, permission = true, mode = MlRunMode.FullLibrary) == MlExecutionDecision.Run
        },
        tools = ServerPhotoAnalyzer.Tools(
            labels = { ImageLabelInference { whileLooking(); listOf(RawImageLabel("Dog", 0.9f), RawImageLabel("Receipt", 0.9f)) } },
            animals = { AnimalDetection { emptyList() } },
            codes = { QrInference { listOf(RawQrCode("https://example.org", "QR", 0f, 0f, 1f, 1f)) } },
            faces = { FaceDetectionInference { listOf(RawDetectedFace(Rect(100, 100, 300, 300), 0f, 0f, 0f, emptyList())) } },
            vectors = { FaceEmbeddingInference { FloatArray(128) { 1f } } },
        ),
        decode = { file ->
            looked += file.name
            if (readable) Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888) else null
        },
        nowMillis = { 9_000 },
    )

    private fun rows(table: String) = database.openHelper.readableDatabase
        .query("SELECT COUNT(*) FROM $table WHERE volumeName='$ServerVolume'").use { it.moveToFirst(); it.getInt(0) }

    private fun everything() = Found.associateWith(::rows)

    @Test fun onlyWhatIsAlreadyHereIsLookedAt() = runBlocking {
        photo("here.jpg")
        photo("away.jpg", isSaved = false)
        photo("film.mp4", video = true)
        assertTrue(analyzer().run())
        assertEquals(listOf("here.jpg"), looked)
        assertEquals(1, rows("face_detection_runs"))
        assertEquals(1, rows("media_label_runs"))
        assertEquals(1, rows("media_qr_codes"))
        // No search in the text of these photos.
        assertEquals(0, rows("media_ocr"))

        // The other one, once it was downloaded for something else.
        saved["away.jpg"] = folder.newFile("away.jpg")
        looked.clear()
        analyzer().run()
        assertEquals(listOf("away.jpg"), looked)
    }

    @Test fun withoutAChargerNothingIsDoneAlsoWithTheAppOpen() = runBlocking {
        photo("here.jpg")
        charging = false
        for (open in listOf(false, true)) {
            LocalAnalysisForegroundState.setForeground(open)
            assertFalse(analyzer().run())
        }
        assertEquals(emptyList<String>(), askedFor)
        assertTrue(everything().values.all { it == 0 })
    }

    @Test fun unpluggingStopsItAtTheNextPhoto() = runBlocking {
        photo("a.jpg"); photo("b.jpg"); photo("c.jpg")
        whileLooking = { charging = false }
        assertFalse(analyzer().run())
        assertEquals(1, looked.size)
        whileLooking = {}
        charging = true
        assertTrue(analyzer().run())
        assertEquals(3, looked.distinct().size)
        assertEquals(3, looked.size)
    }

    @Test fun theSystemIsToldToWaitForACharger() {
        if (!WorkManager.isInitialized()) WorkManager.initialize(context, Configuration.Builder().setExecutor { }.build())
        val work = WorkManager.getInstance(context)
        work.cancelAllWork().result.get()
        fun queued() = work.getWorkInfosForUniqueWork(ServerPhotoAnalysisWorker.Name).get().filter { !it.state.isFinished }
        val state = MlStateStore(context)
        MlTaskType.entries.forEach { state.setConsent(it, false); state.setPaused(it, false) }
        ServerPhotoAnalysisWorker.request(context)
        assertTrue(queued().isEmpty())

        state.setConsent(MlTaskType.FaceDetection, true)
        LocalAnalysisForegroundState.setForeground(true)
        repeat(3) { ServerPhotoAnalysisWorker.request(context) }
        assertTrue(queued().single().constraints.requiresCharging())
    }

    @Test fun whatPhotosDoesNotShowIsLeftAlone() = runBlocking {
        items.setMissing(listOf(photo("hidden.jpg")), 7)
        analyzer().run()
        assertEquals(emptyList<String>(), askedFor)
    }

    @Test fun aChangedFileIsLookedAtAgainAndABetterPictureIsNot() = runBlocking {
        val id = photo("a.jpg")
        analyzer().run()
        items.setPictureReady(listOf(id))
        analyzer().run()
        assertEquals(1, looked.size)

        items.replaceVersion(id, 1, "image/jpeg", 11, 6_000, 6_000, false)
        assertTrue(everything().values.all { it == 0 })
        analyzer().run()
        assertEquals(2, looked.size)
        assertEquals(1, rows("detected_faces"))
    }

    @Test fun whatIsFoundInAFileThatChangedMeanwhileIsNotKept() = runBlocking {
        val id = photo("a.jpg")
        whileLooking = { items.replaceVersion(id, 1, "image/jpeg", 11, 6_000, 6_000, false) }
        analyzer().run()
        assertTrue(everything().values.all { it == 0 })
    }

    @Test fun takingTheServerAwayTakesWhatWasFound() = runBlocking {
        photo("a.jpg"); photo("b.jpg")
        analyzer().run()
        assertTrue(everything().values.all { it > 0 })
        assertEquals(2, items.deleteUnmarked("nas"))
        assertTrue(everything().values.all { it == 0 })
        assertEquals(0, rows("person_memberships"))
        assertEquals(emptyList<Any>(), database.personDao().visiblePersonSummaries(PersonClusteringMlEngine.AlgorithmVersion, 10).first())
    }

    @Test fun theSamePersonIsOnePerson() = runBlocking {
        repeat(3) { photo("p$it.jpg") }
        analyzer().run()
        val person = database.personDao().visiblePersonSummaries(PersonClusteringMlEngine.AlgorithmVersion, 10).first().single()
        assertEquals(3, database.personDao().visibleClusterMembers(person.cluster.clusterId, 10).size)
    }

    @Test fun lookingForSomethingMoreLeavesTheGroupsAsTheyAre() = runBlocking {
        repeat(2) { photo("p$it.jpg") }
        wanted = All - MlTaskType.QrCodes
        analyzer().run()
        assertEquals(2, rows("person_memberships"))
        // The person put a face in this group by hand.
        database.openHelper.writableDatabase.execSQL("UPDATE person_memberships SET assignmentSource='by hand'")

        wanted = All
        analyzer().run()
        assertEquals(2, rows("media_qr_runs"))
        assertEquals(2, database.openHelper.readableDatabase
            .query("SELECT COUNT(*) FROM person_memberships WHERE assignmentSource='by hand'").use { it.moveToFirst(); it.getInt(0) })
    }

    @Test fun whatIsTurnedOffIsNotLookedForNorKept() = runBlocking {
        photo("a.jpg")
        wanted = emptySet()
        analyzer().run()
        assertEquals(emptyList<String>(), askedFor)

        wanted = All
        whileLooking = { wanted = setOf(MlTaskType.QrCodes) }
        analyzer().run()
        assertEquals(1, rows("media_qr_runs"))
        assertEquals(0, rows("media_labels") + rows("face_detection_runs"))
    }

    @Test fun aPictureThatCannotBeReadIsNotTriedForEver() = runBlocking {
        photo("a.jpg")
        readable = false
        repeat(2) { analyzer().run() }
        assertEquals(1, looked.size)
        // Taken away to make room while it was opened: it says nothing about the photo.
        photo("b.jpg")
        saved.getValue("b.jpg").delete()
        repeat(2) { analyzer().run() }
        assertEquals(3, looked.size)
    }

    @Test fun petsOfServersCountWithTheOnesOfTheDevice() = runBlocking {
        val first = photo("a.jpg")
        val last = photo("b.jpg")
        analyzer().run()
        val pets = PetCollectionRepository(database).summary().first()
        assertEquals(2L, pets.dogCount)
        assertEquals(0L, pets.catCount)
        assertTrue(pets.dogCover in listOf(MediaKey(ServerVolume, first), MediaKey(ServerVolume, last)))
        assertNull(pets.catCover)
        items.setMissing(listOf(first), 7)
        assertEquals(1L, PetCollectionRepository(database).summary().first().dogCount)
    }

    private companion object {
        val All = setOf(
            MlTaskType.ImageLabels, MlTaskType.QrCodes, MlTaskType.FaceDetection, MlTaskType.FaceEmbeddings, MlTaskType.PersonClustering,
        )
        val Found = listOf(
            "face_detection_runs", "detected_faces", "face_embeddings", "media_label_runs", "media_labels", "media_qr_runs", "media_qr_codes",
        )
    }
}
