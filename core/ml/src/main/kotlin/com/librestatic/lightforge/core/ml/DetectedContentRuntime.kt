package com.librestatic.lightforge.core.ml

import android.Manifest
import android.content.Context
import android.util.Log
import android.content.pm.PackageManager
import android.os.Build
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.GalleryDatabaseFactory
import com.librestatic.lightforge.core.search.AppSearchMediaIndex

/**
 * Process-lifetime owner for the bundled detected-content engines.
 *
 * Registration does not schedule work: [MlScheduler] remains the explicit opt-in boundary.
 */
object DetectedContentRuntime {
    private var application: Context? = null
    private var database: GalleryDatabase? = null
    private var labelEngine: ImageLabelMlEngine? = null
    private var ocrEngine: OcrMlEngine? = null
    private var qrEngine: QrMlEngine? = null
    private var duplicateEngine: ExactDuplicateMlEngine? = null
    private var similarityEngine: SimilarityMlEngine? = null
    private var faceDetectionEngine: FaceDetectionMlEngine? = null
    private var faceEmbeddingEngine: FaceEmbeddingMlEngine? = null
    private var personClusteringEngine: PersonClusteringMlEngine? = null

    @Synchronized
    fun install(context: Context) {
        if (application != null) return
        application = context.applicationContext
        MlRuntimeRegistry.register(
            LazyEngine(MlTaskType.ImageLabels, ImageLabelMlEngine.ModelVersion),
        )
        MlRuntimeRegistry.register(LazyEngine(MlTaskType.Ocr, OcrMlEngine.ModelVersion))
        MlRuntimeRegistry.register(LazyEngine(MlTaskType.QrCodes, QrMlEngine.ModelVersion))
        MlRuntimeRegistry.register(
            LazyEngine(MlTaskType.ExactDuplicates, ExactDuplicateMlEngine.HashVersion),
        )
        MlRuntimeRegistry.register(LazyEngine(MlTaskType.Similarity, SimilarityMlEngine.AlgorithmVersion))
        MlRuntimeRegistry.register(LazyEngine(MlTaskType.FaceDetection, FaceDetectionMlEngine.ModelVersion))
        MlRuntimeRegistry.register(LazyEngine(MlTaskType.FaceEmbeddings, SFaceLiteRtEmbeddingInference.ModelVersion))
        MlRuntimeRegistry.register(LazyEngine(MlTaskType.PersonClustering, PersonClusteringMlEngine.AlgorithmVersion))
    }

    @Synchronized
    internal fun resetForTest() {
        MlRuntimeRegistry.unregister(MlTaskType.ImageLabels)
        MlRuntimeRegistry.unregister(MlTaskType.Ocr)
        MlRuntimeRegistry.unregister(MlTaskType.QrCodes)
        MlRuntimeRegistry.unregister(MlTaskType.ExactDuplicates)
        MlRuntimeRegistry.unregister(MlTaskType.Similarity)
        MlRuntimeRegistry.unregister(MlTaskType.FaceDetection)
        MlRuntimeRegistry.unregister(MlTaskType.FaceEmbeddings)
        MlRuntimeRegistry.unregister(MlTaskType.PersonClustering)
        labelEngine?.close()
        ocrEngine?.close()
        qrEngine?.close()
        faceEmbeddingEngine?.close()
        // The GalleryDatabase is the process-wide shared instance; only drop our reference.
        database = null
        application = null
        labelEngine = null
        ocrEngine = null
        qrEngine = null
        duplicateEngine = null
        similarityEngine = null
        faceDetectionEngine = null
        faceEmbeddingEngine = null
        personClusteringEngine = null
        database = null
    }

    @Synchronized
    private fun resolved(task: MlTaskType): MlTaskEngine {
        labelEngine?.takeIf { task == MlTaskType.ImageLabels }?.let { return it }
        ocrEngine?.takeIf { task == MlTaskType.Ocr }?.let { return it }
        qrEngine?.takeIf { task == MlTaskType.QrCodes }?.let { return it }
        duplicateEngine?.takeIf { task == MlTaskType.ExactDuplicates }?.let { return it }
        similarityEngine?.takeIf { task == MlTaskType.Similarity }?.let { return it }
        faceDetectionEngine?.takeIf { task == MlTaskType.FaceDetection }?.let { return it }
        faceEmbeddingEngine?.takeIf { task == MlTaskType.FaceEmbeddings }?.let { return it }
        personClusteringEngine?.takeIf { task == MlTaskType.PersonClustering }?.let { return it }
        val context = checkNotNull(application) { "DetectedContentRuntime is not installed" }
        val activeDatabase = activeDatabase(context)
        val imagePermission = { context.hasReadableImages() }
        return when (task) {
            MlTaskType.ImageLabels -> ImageLabelMlEngine(
                context.contentResolver,
                activeDatabase,
                AppSearchMediaIndex(context),
                imagePermission,
                animalDetector = {
                    // Without it a photo keeps its surer species, as it did before the detector shipped.
                    try { BundledAnimalDetector(context) } catch (failure: Exception) {
                        Log.w("DetectedContentRuntime", "Animal detector unavailable", failure); null
                    }
                },
            ).also { labelEngine = it }
            MlTaskType.Ocr -> OcrMlEngine(
                context.contentResolver,
                activeDatabase,
                AppSearchMediaIndex(context),
                imagePermission,
            ).also { ocrEngine = it }
            MlTaskType.QrCodes -> QrMlEngine(
                context.contentResolver,
                activeDatabase,
                imagePermission,
            ).also { qrEngine = it }
            MlTaskType.ExactDuplicates -> ExactDuplicateMlEngine(
                activeDatabase,
                ResolverDuplicateContentHasher(context.contentResolver),
                { context.hasReadableMedia() },
            ).also { duplicateEngine = it }
            MlTaskType.Similarity -> SimilarityMlEngine(
                activeDatabase,
                NativeSimilarityFeatureExtractor(context.contentResolver),
                imagePermission,
            ).also { similarityEngine = it }
            MlTaskType.FaceDetection -> FaceDetectionMlEngine(
                context.contentResolver,
                activeDatabase,
                imagePermission,
            ).also { faceDetectionEngine = it }
            MlTaskType.FaceEmbeddings -> FaceEmbeddingMlEngine(
                context.contentResolver,
                activeDatabase,
                imagePermission,
                SFaceLiteRtEmbeddingInference(context),
            ).also { faceEmbeddingEngine = it }
            MlTaskType.PersonClustering -> PersonClusteringMlEngine(
                activeDatabase,
                imagePermission,
            ).also { personClusteringEngine = it }
        }
    }

    @Synchronized
    private fun activeDatabase(context: Context = checkNotNull(application)): GalleryDatabase =
        database ?: GalleryDatabaseFactory.open(context).also { database = it }

    private suspend fun purgeWithoutLoadingModel(task: MlTaskType) {
        val context = checkNotNull(application) { "DetectedContentRuntime is not installed" }
        val dao = activeDatabase(context).libraryDao()
        when (task) {
            MlTaskType.ImageLabels -> {
                dao.purgeLabels()
                dao.purgeLabelRuns()
                AppSearchMediaIndex(context).also { index ->
                    try { rewriteSearchDocuments(dao, index) } finally { index.close() }
                }
            }
            MlTaskType.Ocr -> {
                dao.purgeOcr()
                AppSearchMediaIndex(context).also { index ->
                    try { rewriteSearchDocuments(dao, index) } finally { index.close() }
                }
            }
            MlTaskType.QrCodes -> dao.purgeQr()
            MlTaskType.ExactDuplicates -> dao.purgeDuplicateHashes()
            MlTaskType.Similarity -> {
                dao.purgeSimilarityFeatures()
                dao.purgeSimilarityExclusions()
            }
            MlTaskType.FaceDetection -> purgeAllPersonIdentityData(activeDatabase(context))
            MlTaskType.FaceEmbeddings -> {
                activeDatabase(context).personDao().deleteMeProfile()
                dao.purgeFaceEmbeddings()
            }
            MlTaskType.PersonClustering -> activeDatabase(context).personDao().run {
                deleteMeProfile()
                purgeMemberships()
                purgeClusters()
                purgeConstraints()
                purgeFaceOverrides()
            }
        }
    }

    private class LazyEngine(
        override val task: MlTaskType,
        override val modelVersion: String,
    ) : MlTaskEngine {
        override fun hasCurrentPermission(): Boolean = application?.let { context ->
            if (task == MlTaskType.ExactDuplicates) context.hasReadableMedia()
            else context.hasReadableImages()
        } == true
        override suspend fun process(afterExclusive: com.librestatic.lightforge.core.model.MediaKey?, limit: Int) =
            resolved(task).process(afterExclusive, limit)
        override suspend fun purgeDerivedData() = purgeWithoutLoadingModel(task)
    }
}

private fun Context.hasReadableImages(): Boolean = when {
    Build.VERSION.SDK_INT >= 34 -> {
        checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) ==
            PackageManager.PERMISSION_GRANTED
    }
    Build.VERSION.SDK_INT >= 33 ->
        checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
    else -> checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
}

private fun Context.hasReadableMedia(): Boolean = hasReadableImages() || when {
    Build.VERSION.SDK_INT >= 33 ->
        checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
    else -> checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
}
