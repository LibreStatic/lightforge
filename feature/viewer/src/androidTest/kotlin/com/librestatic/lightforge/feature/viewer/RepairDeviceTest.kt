package com.librestatic.lightforge.feature.viewer

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore
import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.ServerReads
import com.librestatic.lightforge.core.model.ViewerMedia
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class RepairDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("repairScreenshots") != "true") return
        // Let the viewer finish fading the poster and playback gesture overlay before capturing the surface.
        compose.mainClock.advanceTimeBy(800L)
        compose.waitForIdle()
        SystemClock.sleep(180)
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        if (name.substringAfterLast('-').toLongOrNull() != null) {
            val center = bitmap.height / 2
            val colors = (1..8).map { bitmap.getPixel(bitmap.width * it / 10, center - 40) }
            check(colors.distinct().size >= 4) { "The video surface is blank at $name ms" }
        }
        File(context.cacheDir, "repair-$name.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        bitmap.recycle()
    }

    @Test fun copyIsPublishedOnlyAfterAllBytesAreWritten() = runBlocking {
        val bytes = instrumentation.context.assets.open("h264.mp4").use { it.readBytes() }
        val resolver = context.contentResolver
        val copy = object : Mp4Repair.Source {
            override fun size() = bytes.size.toLong()
            override fun read(position: Long, dest: ByteArray, offset: Int, length: Int) {
                bytes.copyInto(dest, offset, position.toInt(), position.toInt() + length)
            }
        }
        val saved = saveRepair(context, copy)
        try {
            assertArrayEquals(bytes, resolver.openInputStream(saved)!!.use { it.readBytes() })
            resolver.query(saved, arrayOf(MediaStore.Video.Media.IS_PENDING), null, null, null)!!.use {
                assertTrue(it.moveToFirst())
                assertEquals(0, it.getInt(0))
            }
        } finally {
            check(resolver.delete(saved, null, null) == 1)
        }
        fun copies() = resolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Video.Media._ID),
            "${MediaStore.Video.Media.OWNER_PACKAGE_NAME} = ? AND ${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?",
            arrayOf(context.packageName, "Recovered_%"), null,
        )!!.use { it.count }
        val before = copies()
        val huge = object : Mp4Repair.Source by copy {
            override fun size() = Long.MAX_VALUE
        }
        assertTrue(runCatching { saveRepair(context, huge) }.exceptionOrNull() is RepairSpaceError)
        assertEquals(before, copies())
        val failing = object : Mp4Repair.Source by copy {
            override fun size() = 600000L
            override fun read(position: Long, dest: ByteArray, offset: Int, length: Int) {
                if (position != 0L) throw IOException("Interrupted transfer")
                dest.fill(1)
            }
        }
        assertTrue(runCatching { saveRepair(context, failing) }.exceptionOrNull() is IOException)
        assertEquals(before, copies())
        val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
        val slow = object : Mp4Repair.Source by failing {
            override fun read(position: Long, dest: ByteArray, offset: Int, length: Int) {
                entered.complete(Unit)
                SystemClock.sleep(150)
                dest.fill(1)
            }
        }
        val saving = launch { saveRepair(context, slow) }
        kotlinx.coroutines.withTimeout(5_000) { entered.await() }
        saving.cancel()
        saving.join()
        assertTrue(saving.isCancelled)
        assertEquals(before, copies())
    }

    @Test fun interruptedReadOffersRetryInsteadOfBlamingTheRecording() {
        var connected = false
        val server = object : android.content.ContextWrapper(context), OwnVideos {
            override fun getApplicationContext() = this
            override fun ownVideo(uri: Uri) = object : android.media.MediaDataSource() {
                override fun getSize() = 1L
                override fun close() = Unit
                override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                    if (!connected) throw IOException("connection lost")
                    buffer[offset] = 42
                    return 1
                }
            }
        }
        fun readByte(): Byte = RepairInput(server, Uri.EMPTY) {}.use {
            val bytes = ByteArray(1)
            it.read(0, bytes, 0, 1)
            bytes.single()
        }
        val error = runCatching { readByte() }.exceptionOrNull()
        assertTrue(error is RepairConnectionError)
        compose.setContent { LightforgeTheme { RepairPrompt(false, { connected = true }) {} } }
        compose.onNodeWithText(context.getString(R.string.repair_connection)).assertExists()
        compose.onNodeWithText(context.getString(R.string.repair_failed)).assertDoesNotExist()
        capture("connection")
        compose.onNodeWithText(context.getString(R.string.repair_retry)).performClick()
        compose.runOnIdle { assertEquals(42, readByte().toInt()) }
    }

    /** The pictures of the asset many times over, so that the player has to read the server again after a seek. */
    private fun longVideo(target: File) {
        val short = File.createTempFile("short", ".mp4", context.cacheDir)
        short.writeBytes(instrumentation.context.assets.open("h264.mp4").use { it.readBytes() })
        val extractor = MediaExtractor().apply { setDataSource(short.path) }
        val muxer = MediaMuxer(target.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val video = (0 until extractor.trackCount).first {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("video/")
            }
            extractor.selectTrack(video)
            val track = muxer.addTrack(extractor.getTrackFormat(video))
            muxer.start()
            val buffer = ByteBuffer.allocate(512 * 1024)
            val info = MediaCodec.BufferInfo()
            repeat(12) { pass ->
                extractor.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                while (true) {
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    val key = extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                    info.set(0, size, pass * 3_000_000L + extractor.sampleTime,
                        if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    muxer.writeSampleData(track, buffer, info)
                    extractor.advance()
                }
            }
            muxer.stop()
        } finally {
            muxer.release()
            extractor.release()
            short.delete()
        }
    }

    @Test fun lostConnectionKeepsTheRepairAndResumesWhereItWas() {
        val good = File.createTempFile("long", ".mp4", context.cacheDir)
        longVideo(good)
        val source = good.readBytes()
        val tag = source.toString(Charsets.ISO_8859_1).indexOf("avcC")
        check(tag > 4 && source.size > 512 * 1024)
        val bad = source.clone().apply {
            fill(0, tag + 4, tag - 4 + ByteBuffer.wrap(source, tag - 4, 4).int)
            this[tag + 8] = 0xfe.toByte()
        }
        val damaged = Uri.parse("content://lightforge.test/damaged.mp4")
        val connected = AtomicBoolean(true)
        fun serverFile() = object : android.media.MediaDataSource(), ServerReads {
            override var serverBytes = 0L
            override var serverNanos = 0L
            override fun getSize() = bad.size.toLong()
            override fun close() = Unit
            override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                if (!connected.get()) throw IOException("connection lost")
                if (position >= bad.size) return -1
                val count = minOf(size, bad.size - position.toInt())
                bad.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
                serverBytes += count
                serverNanos += 1_000
                return count
            }
        }
        fun onServer(base: android.content.Context) = object : android.content.ContextWrapper(base), OwnVideos {
            override fun getApplicationContext() = this
            override fun ownVideo(uri: Uri) = if (uri == damaged) serverFile() else null
        }
        val media = object : ViewerMedia {
            override val viewerId = "damaged.mp4"
            override val mediaKey: MediaKey? = null
            override val kind = MediaKind.Video
            override val generationModified = 0L
            override val timelineSortMillis = 0L
            override val width = 320
            override val height = 240
            override val durationMillis = 36_000L
            override val isFavorite = false
            override val displayName = "damaged.mp4"
        }
        lateinit var player: VideoViewerController
        instrumentation.runOnMainSync {
            player = VideoViewerController(onServer(context))
            player.select(damaged, autoplay = true)
        }
        fun playing() = (player.state.value as? VideoViewerState.Ready)?.firstFrameRendered == true
        fun shown(id: Int) =
            runCatching { compose.onNodeWithText(context.getString(id)).fetchSemanticsNode() }.isSuccess
        try {
            compose.setContent {
                val activity = LocalContext.current
                val server = remember(activity) { onServer(activity) }
                CompositionLocalProvider(LocalContext provides server) {
                    LightforgeTheme {
                        RepairVideoHost(player, { _, choose, _ ->
                            LaunchedEffect(Unit) { choose(Uri.fromFile(good)) }
                        }) {
                            ViewerContent(media = media, mediaItems = listOf(media), photoState = null,
                                videoController = player, thumbnailLoader = null, isFavorite = false,
                                onBack = {}, onToggleFavorite = null, onShare = {}, onShareSanitized = null,
                                onDetails = null, onEdit = null, onRename = null, onCopy = null, onMove = null,
                                onOpenWith = null, onSetAs = null, onPrint = null, onRepairDate = null,
                                onTrash = null, onSelectMedia = {})
                        }
                    }
                }
            }
            compose.waitUntil(15_000) { shown(R.string.repair_choose) }
            compose.onNodeWithText(context.getString(R.string.repair_choose)).performClick()
            compose.waitUntil(15_000) { playing() }
            instrumentation.runOnMainSync { player.pause(); player.seekTo(30_000) }
            SystemClock.sleep(1_000)
            connected.set(false)
            instrumentation.runOnMainSync { player.seekTo(4_000); player.play() }
            compose.waitUntil(30_000) { shown(R.string.repair_connection) || shown(R.string.repair_failed) }
            compose.onNodeWithText(context.getString(R.string.repair_failed)).assertDoesNotExist()
            connected.set(true)
            compose.onNodeWithText(context.getString(R.string.repair_retry)).performClick()
            compose.waitUntil(15_000) { playing() }
            compose.onNodeWithText(context.getString(R.string.repair_choose)).assertDoesNotExist()
            var position = 0L
            instrumentation.runOnMainSync { player.pause(); position = player.currentPositionMillis() }
            assertTrue("resumed at $position", position in 3_000L..12_000L)
        } finally {
            instrumentation.runOnMainSync { player.close() }
            good.delete()
        }
    }

    @Test fun badSampleLengthsDoNotPreventLaterFramesFromRendering() {
        val damaged = File.createTempFile("broken-gop", ".mp4", context.cacheDir)
        val bytes = instrumentation.context.assets.open("h264.mp4").use { it.readBytes() }
        // Sample offsets from ffprobe for this test asset. Verify before corrupting the NAL lengths.
        for ((offset, length) in listOf(31026 to 784, 32199 to 1928, 34291 to 1025)) {
            assertEquals(length - 4, ByteBuffer.wrap(bytes, offset, 4).int)
            bytes.fill(0xff.toByte(), offset, offset + 4)
        }
        damaged.writeBytes(bytes)
        lateinit var player: VideoViewerController
        instrumentation.runOnMainSync { player = VideoViewerController(context) }
        try {
            compose.setContent {
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { android.view.SurfaceView(it).also(player::attachSurface) },
                    modifier = androidx.compose.ui.Modifier.fillMaxSize(),
                )
            }
            instrumentation.runOnMainSync { player.select(Uri.fromFile(damaged), autoplay = true, startMuted = true) }
            compose.waitUntil(15_000) {
                var frame: Long? = null
                instrumentation.runOnMainSync { frame = player.renderedPositionMillis() }
                (frame ?: -1L) > 2000
            }
            assertTrue(player.state.value is VideoViewerState.Ready)
            capture("continued")
        } finally {
            instrumentation.runOnMainSync { player.close() }
            damaged.delete()
        }
    }

    @Test fun grayFramesWarnWithoutBlockingSave() {
        val gray = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        gray.eraseColor(android.graphics.Color.GRAY)
        assertTrue(suspiciousFrame(gray))
        val fixture = File(context.cacheDir, "mismatch.mp4")
        val file = if (InstrumentationRegistry.getArguments().getString("repairMismatch") == "true") fixture
            else File(context.cacheDir, "test-review.mp4").apply {
                writeBytes(instrumentation.context.assets.open("h264.mp4").use { it.readBytes() })
            }
        var changed = false
        RepairInput(context, Uri.fromFile(file)) {}.use { source ->
            val frames = runBlocking { reviewFrames(source) }
            assertEquals(3, frames.size)
            if (file == fixture) frames.forEachIndexed { index, frame ->
                File(context.cacheDir, "repair-sample-$index.png").outputStream().use {
                    check(frame.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            }
            assertEquals(file == fixture, frames.any(::suspiciousFrame))
            compose.setContent { LightforgeTheme { RepairReview(source, {}, { changed = true }, {}) } }
            val save = compose.onNode(hasText(context.getString(R.string.repair_save)) and hasAnyAncestor(isDialog()))
            compose.waitUntil(15_000) { runCatching { save.fetchSemanticsNode() }.isSuccess }
            if (file == fixture) {
                compose.onNodeWithText(context.getString(R.string.repair_warning)).assertExists()
                capture("mismatch")
            }
            compose.onNodeWithText(context.getString(R.string.repair_change)).performClick()
            compose.runOnIdle { assertTrue(changed) }
        }
        if (file != fixture) file.delete()
    }

    @Test fun repairedVideoPlaysInSameViewerAndSeeks() = playDamaged(missingIndex = false)

    @Test fun missingMovieIndexStillPlaysAndSeeks() = playDamaged(missingIndex = true)

    private fun playDamaged(missingIndex: Boolean) {
        val prefix = if (missingIndex) "lost-" else ""
        val dir = File(context.cacheDir, "repair-${UUID.randomUUID()}")
        check(dir.mkdir())
        val good = File(dir, "other.mp4")
        val damaged = File(dir, "damaged.mp4")
        val source = instrumentation.context.assets.open("h264.mp4").use { it.readBytes() }
        good.writeBytes(source)
        val tag = source.toString(Charsets.ISO_8859_1).indexOf("avcC")
        check(tag > 4)
        val end = tag - 4 + ByteBuffer.wrap(source, tag - 4, 4).int
        val bad = source.clone().apply {
            if (missingIndex) {
                val movie = source.toString(Charsets.ISO_8859_1).indexOf("moov")
                val movieEnd = movie - 4 + ByteBuffer.wrap(source, movie - 4, 4).int
                "free".toByteArray().copyInto(this, movie)
                fill(0, movie + 4, movieEnd)
            } else {
                fill(0, tag + 4, end)
                this[tag + 8] = 0xfe.toByte()
            }
        }
        damaged.writeBytes(bad)
        val media = object : ViewerMedia {
            override val viewerId = damaged.name
            override val mediaKey: MediaKey? = null
            override val kind = MediaKind.Video
            override val generationModified = 0L
            override val timelineSortMillis = 0L
            override val width = 320
            override val height = 240
            override val durationMillis = 3000L
            override val isFavorite = false
            override val displayName = damaged.name
        }
        lateinit var player: VideoViewerController
        instrumentation.runOnMainSync {
            player = VideoViewerController(context)
            player.select(Uri.fromFile(damaged), autoplay = true)
        }
        try {
            compose.setContent {
                LightforgeTheme {
                    RepairVideoHost(player, { _, choose, _ ->
                        LaunchedEffect(Unit) { choose(Uri.fromFile(good)) }
                    }) {
                        ViewerContent(media = media, mediaItems = listOf(media), photoState = null,
                            videoController = player, thumbnailLoader = null, isFavorite = false,
                            onBack = {}, onToggleFavorite = null, onShare = {}, onShareSanitized = null,
                            onDetails = null, onEdit = null, onRename = null, onCopy = null, onMove = null,
                            onOpenWith = null, onSetAs = null, onPrint = null, onRepairDate = null,
                            onTrash = null, onSelectMedia = {})
                    }
                }
            }
            val choose = compose.onNodeWithText(context.getString(R.string.repair_choose))
            compose.waitUntil(15_000) { runCatching { choose.fetchSemanticsNode() }.isSuccess }
            capture(prefix + "before")
            choose.performClick()
            compose.waitUntil(15_000) {
                (player.state.value as? VideoViewerState.Ready)?.firstFrameRendered == true
            }
            instrumentation.runOnMainSync { player.pause() }
            for (position in listOf(400L, 2400L, 1200L)) {
                instrumentation.runOnMainSync { player.seekTo(position) }
                SystemClock.sleep(500)
                val state = player.state.value as VideoViewerState.Ready
                assertEquals(Uri.fromFile(damaged), state.uri)
                assertTrue(state.firstFrameRendered)
                instrumentation.runOnMainSync {
                    assertTrue(kotlin.math.abs(player.currentPositionMillis() - position) < 100)
                    assertTrue(kotlin.math.abs(checkNotNull(player.renderedPositionMillis()) - position) < 100)
                }
                capture(prefix + position)
            }
            if (missingIndex) {
                compose.onNodeWithText(context.getString(R.string.repair_silent)).assertExists()
                compose.onNodeWithText(context.getString(R.string.repair_save)).assertDoesNotExist()
            }
            val action = if (missingIndex) R.string.repair_review else R.string.repair_save
            compose.onNodeWithText(context.getString(action)).performClick()
            val save = compose.onNode(hasText(context.getString(R.string.repair_save)) and hasAnyAncestor(isDialog()))
            compose.waitUntil(15_000) { runCatching { save.fetchSemanticsNode() }.isSuccess }
            compose.onNodeWithText(context.getString(R.string.repair_unchecked)).assertDoesNotExist()
            compose.onNodeWithText(context.getString(R.string.repair_warning)).assertDoesNotExist()
            capture(prefix + "review")
            compose.onNodeWithText(context.getString(android.R.string.cancel)).performClick()
            assertArrayEquals(bad, damaged.readBytes())
            assertArrayEquals(source, good.readBytes())
        } finally {
            instrumentation.runOnMainSync { player.close() }
            damaged.delete()
            good.delete()
            dir.delete()
        }
    }
}
