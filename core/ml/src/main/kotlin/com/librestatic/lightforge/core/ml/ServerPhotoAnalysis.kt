package com.librestatic.lightforge.core.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.Log
import androidx.room.withTransaction
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.librestatic.lightforge.core.database.FaceDetectionRunEntity
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.GalleryDatabaseFactory
import com.librestatic.lightforge.core.database.MediaLabelRunEntity
import com.librestatic.lightforge.core.database.MediaQrRunEntity
import com.librestatic.lightforge.core.database.ServerItemEntity
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.ServerVolume
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Looks for faces, what is in them and codes in photos of servers. It only gets files that the app already has, from
 * [saved]: it knows no server, so it can ask none for anything. A photo that is not here is left for another time.
 *
 * All of it needs a charger, also with the app open: [mayGoOn] is asked before each photo.
 */
class ServerPhotoAnalyzer(
    private val database: GalleryDatabase,
    private val saved: (ServerItemEntity) -> File?,
    private val wanted: () -> Set<MlTaskType>,
    private val mayGoOn: suspend () -> Boolean,
    private val tools: Tools,
    private val decode: (File) -> Bitmap? = ::decodeForAnalysis,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    /** Each one is made for the first photo that needs it. */
    class Tools(
        labels: () -> ImageLabelInference,
        animals: () -> AnimalDetection?,
        codes: () -> QrInference,
        faces: () -> FaceDetectionInference,
        vectors: () -> FaceEmbeddingInference,
    ) : Closeable {
        private val all = listOf(lazy(labels), lazy(animals), lazy(codes), lazy(faces), lazy(vectors))
        internal val labels by all[0] as Lazy<ImageLabelInference>
        internal val animals by all[1] as Lazy<AnimalDetection?>
        internal val codes by all[2] as Lazy<QrInference>
        internal val faces by all[3] as Lazy<FaceDetectionInference>
        internal val vectors by all[4] as Lazy<FaceEmbeddingInference>

        override fun close() = all.forEach { if (it.isInitialized()) (it.value as? Closeable)?.close() }
    }

    private val library = database.libraryDao()
    private val items = database.serverItemsDao()

    /** Goes once over the photos that miss something. False when it had to stop before the end. */
    suspend fun run(): Boolean = withContext(Dispatchers.IO) {
        var before = Long.MAX_VALUE
        while (true) {
            if (!mayGoOn()) return@withContext false
            val tasks = wanted()
            val page = items.pendingAnalysis(
                ImageLabelMlEngine.ModelVersion.takeIf { MlTaskType.ImageLabels in tasks },
                QrMlEngine.ModelVersion.takeIf { MlTaskType.QrCodes in tasks },
                FaceDetectionMlEngine.ModelVersion.takeIf { MlTaskType.FaceDetection in tasks },
                before, PageSize,
            )
            for (item in page) {
                val file = saved(item) ?: continue
                if (!mayGoOn()) return@withContext false
                analyze(item, file, tasks - done(item))
            }
            before = page.lastOrNull()?.itemId ?: break
        }
        if (MlTaskType.PersonClustering in wanted()) {
            val groups = PersonClusteringMlEngine(database, { true }, nowMillis, servers = true)
            do {
                if (!mayGoOn()) return@withContext false
            } while (groups.process(null, GroupSize) is MlChunkOutcome.More)
        }
        true
    }

    /** Looking for faces again would undo the groups, and what the person changed in them. */
    private suspend fun done(item: ServerItemEntity): Set<MlTaskType> {
        val versions = items.analysedWith(item.itemId)
        return buildSet {
            if (ImageLabelMlEngine.ModelVersion in versions) add(MlTaskType.ImageLabels)
            if (QrMlEngine.ModelVersion in versions) add(MlTaskType.QrCodes)
            if (FaceDetectionMlEngine.ModelVersion in versions) add(MlTaskType.FaceDetection)
        }
    }

    private suspend fun analyze(item: ServerItemEntity, file: File, tasks: Set<MlTaskType>) {
        val key = MediaKey(ServerVolume, item.itemId)
        val generation = maxOf(item.modifiedMillis, 0) / 1000 * 1000
        val large = decode(file)
        // Taken away meanwhile to make room: that says nothing about the photo.
        if (large == null && !file.isFile) return
        try {
            val medium = large?.within(FaceDetectionMlEngine.DetectionThumbnail)
            val small = medium?.within(ImageLabelMlEngine.LabelThumbnail)
            try {
                // A picture that cannot be read counts as looked at, as on the device.
                val labels = if (MlTaskType.ImageLabels !in tasks) null else {
                    val found = small?.let { ImageLabelMlEngine.detect(it, tools.labels) { tools.animals } }.orEmpty()
                    ImageLabelMlEngine.labelsOf(found, key, library.suppressedLabels().toSet())
                }
                val codes = if (MlTaskType.QrCodes !in tasks) null else {
                    QrMlEngine.codesOf(large?.takeIf { it.isLargeEnough() }?.let { tools.codes.infer(it) }.orEmpty(), key)
                }
                val faces = if (MlTaskType.FaceDetection !in tasks) null else {
                    medium?.takeIf { it.isLargeEnough() }?.let { tools.faces.facesOf(it, key, FaceDetectionMlEngine.ModelVersion) }.orEmpty()
                }
                val vectors = if (faces.isNullOrEmpty() || MlTaskType.FaceEmbeddings !in tasks) emptyList() else faces.map {
                    tools.vectors.embedding(medium!!, it, SFaceLiteRtEmbeddingInference.ModelVersion, nowMillis())
                }
                database.withTransaction {
                    // It may have changed or gone while it was looked at.
                    val now = items.item(item.itemId) ?: return@withTransaction
                    if (now.sizeBytes != item.sizeBytes || now.modifiedMillis != item.modifiedMillis || now.missingSinceMillis != null) return@withTransaction
                    val at = nowMillis()
                    // The person may have turned some of it off meanwhile, and what was found so far is gone then.
                    val still = wanted()
                    labels?.takeIf { MlTaskType.ImageLabels in still }?.let {
                        library.replaceLabelResult(MediaLabelRunEntity(key.volumeName, key.mediaStoreId, generation, ImageLabelMlEngine.ModelVersion, at), it)
                    }
                    codes?.takeIf { MlTaskType.QrCodes in still }?.let {
                        library.replaceQrResult(MediaQrRunEntity(key.volumeName, key.mediaStoreId, generation, QrMlEngine.ModelVersion, at), it)
                    }
                    faces?.takeIf { MlTaskType.FaceDetection in still }?.let {
                        library.replaceFaceDetection(
                            FaceDetectionRunEntity(key.volumeName, key.mediaStoreId, generation, FaceDetectionMlEngine.ModelVersion, it.size, at), it,
                        )
                        if (vectors.isNotEmpty() && MlTaskType.FaceEmbeddings in still) library.upsertFaceEmbeddings(vectors)
                    }
                }
            } finally {
                if (small !== medium) small?.recycle()
                if (medium !== large) medium?.recycle()
            }
        } finally {
            large?.recycle()
        }
    }

    private fun Bitmap.isLargeEnough() = width >= MinimumPixels && height >= MinimumPixels

    private fun Bitmap.within(edge: Int): Bitmap {
        val longest = maxOf(width, height)
        if (longest <= edge) return this
        return Bitmap.createScaledBitmap(this, maxOf(1, width * edge / longest), maxOf(1, height * edge / longest), true)
    }

    private companion object {
        const val PageSize = 200
        const val GroupSize = 50
        const val MinimumPixels = 32
    }
}

/** As large as codes need it, which is more than the rest does. Null when the picture cannot be read. */
internal fun decodeForAnalysis(file: File): Bitmap? =
    try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > QrMlEngine.QrThumbnail) {
                decoder.setTargetSize(
                    maxOf(1, (info.size.width.toLong() * QrMlEngine.QrThumbnail / longest).toInt()),
                    maxOf(1, (info.size.height.toLong() * QrMlEngine.QrThumbnail / longest).toInt()),
                )
            }
        }
    } catch (failure: IOException) {
        Log.w("LightforgeMl", "Unreadable picture of a server", failure)
        null
    }

/** Runs [ServerPhotoAnalyzer] when there is a charger. Without one the system does not even start it. */
class ServerPhotoAnalysisWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val saved = saved ?: return Result.success()
        val state = MlStateStore(applicationContext)
        val battery = AndroidAnalysisBatteryStateProvider(applicationContext)
        val controller = MlExecutionController(AndroidThermalStatusProvider(applicationContext), chargerOnly(battery))
        val until = System.nanoTime() + LongestRun.toNanos()
        var last = System.nanoTime()
        var hot = false
        val tools = ServerPhotoAnalyzer.Tools(
            labels = ::BundledMlKitImageLabelInference,
            animals = {
                try { BundledAnimalDetector(applicationContext) } catch (failure: Exception) {
                    Log.w("LightforgeMl", "Animal detector unavailable", failure); null
                }
            },
            codes = ::BundledMlKitBarcodeInference,
            faces = ::BundledMlKitFaceDetectionInference,
            vectors = { SFaceLiteRtEmbeddingInference(applicationContext) },
        )
        val finished = try {
            ServerPhotoAnalyzer(
                GalleryDatabaseFactory.open(applicationContext), saved, { state.wantedForServers() },
                mayGoOn = {
                    if (controller.pace() == ThermalPace.Slow) delay(thermalRest(Duration.ofNanos(System.nanoTime() - last)).toMillis())
                    last = System.nanoTime()
                    val decision = controller.decide(consent = true, paused = false, permission = true, mode = MlRunMode.FullLibrary, heldForHeat = hot)
                    hot = decision == MlExecutionDecision.ThermalBackoff
                    decision == MlExecutionDecision.Run && last < until
                },
                tools,
            ).run()
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Exception) {
            Log.w("LightforgeMl", "Analysis of server photos failed", failure)
            return if (runAttemptCount < MaxChunkRunAttempts) Result.retry() else Result.success()
        } finally {
            tools.close()
        }
        if (!finished) request(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE, ThermalHoldWait)
        return Result.success()
    }

    companion object {
        internal const val Name = "lightforge-ml-servers"
        // The system ends a run after ten minutes.
        private val LongestRun: Duration = Duration.ofMinutes(8)

        /** The file of a photo when the app already has it whole. */
        @Volatile private var saved: ((ServerItemEntity) -> File?)? = null

        fun install(saved: (ServerItemEntity) -> File?) {
            this.saved = saved
        }

        internal fun chargerOnly(battery: AnalysisBatteryStateProvider) = FullAnalysisEligibility { battery.current().charging }

        /** Looks at what the app downloaded, the next time there is a charger. Nothing is asked for when every analysis is off. */
        fun request(context: Context) {
            if (MlStateStore(context).wantedForServers().isNotEmpty()) request(context, ExistingWorkPolicy.KEEP, Duration.ZERO)
        }

        private fun request(context: Context, policy: ExistingWorkPolicy, after: Duration) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                Name, policy,
                OneTimeWorkRequestBuilder<ServerPhotoAnalysisWorker>()
                    .setConstraints(MlWorkPolicy.forMode(MlRunMode.FullLibrary).constraints.requiringCharging())
                    .setInitialDelay(after)
                    .build(),
            )
        }

        /** The switches are the ones of the photos of the device. */
        internal fun MlStateStore.wantedForServers(): Set<MlTaskType> =
            listOf(MlTaskType.ImageLabels, MlTaskType.QrCodes, MlTaskType.FaceDetection, MlTaskType.FaceEmbeddings, MlTaskType.PersonClustering)
                .filterTo(LinkedHashSet()) { isConsentEnabled(it) && !isPaused(it) }
    }
}
