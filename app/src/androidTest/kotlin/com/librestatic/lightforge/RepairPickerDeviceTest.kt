package com.librestatic.lightforge

import android.content.ContentValues
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.ViewerMedia
import com.librestatic.lightforge.core.remotestorage.AndroidRemoteCredentialVault
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsHost
import com.librestatic.lightforge.feature.remotealbums.RemoteMediaProvider
import com.librestatic.lightforge.feature.viewer.RepairVideoHost
import com.librestatic.lightforge.feature.viewer.VideoViewerController
import com.librestatic.lightforge.feature.viewer.VideoViewerState
import com.librestatic.lightforge.feature.viewer.ViewerContent
import com.librestatic.lightforge.feature.viewer.R as ViewerR
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

/** Run only in the isolated acceptance install, with the read-only MP4 fixture on host port 23947. */
class RepairPickerDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    private fun capture(name: String) {
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        android.os.SystemClock.sleep(320)
        val shot = instrumentation.uiAutomation.takeScreenshot()
        File(context.cacheDir, "repair-$name.png").outputStream().use {
            check(shot.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        shot.recycle()
    }

    private fun choose(text: String, shot: String) {
        val node = compose.onNodeWithText(text)
        compose.waitUntil(15_000) { runCatching { node.fetchSemanticsNode() }.isSuccess }
        compose.waitForIdle()
        capture(shot)
        node.performClick()
    }

    @Test fun localVideoWithServerReference() = runCase(false)
    @Test fun serverVideoWithLocalReference() = runCase(true)

    private fun runCase(remote: Boolean) {
        check(context.packageName == "com.librestatic.lightforge.pdfacceptance")
        check(InstrumentationRegistry.getArguments().getString("mp4Fixture") == "loopback")
        val engine = (context.applicationContext as RemoteAlbumsHost).remoteAlbums
        val profile = RemoteProfile(name = if (remote) "Source camera" else "Reference camera", protocol = RemoteProtocol.WEBDAV,
            host = "10.0.2.2", port = 23947, username = "fixture", root = "/Camera", tls = false)
        val bytes = instrumentation.context.assets.open("motion_fixture.mp4").use { it.readBytes() }
        if (!remote) {
            val tag = bytes.toString(Charsets.ISO_8859_1).indexOf("avcC")
            val end = tag - 4 + ByteBuffer.wrap(bytes, tag - 4, 4).int
            bytes.fill(0, tag + 4, end)
            bytes[tag + 8] = 0xfe.toByte()
        }
        val resolver = context.contentResolver
        val path = "Movies/RepairTest"
        val name = if (remote) "Control.mp4" else "Broken.mp4"
        val local = checkNotNull(resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, path)
        }))
        var controller: VideoViewerController? = null
        try {
            checkNotNull(resolver.openOutputStream(local)).use { it.write(bytes) }
            engine.store.update { it.copy(ownConnections = it.ownConnections + profile) }
            engine.saveSecret(profile.id, RemoteCredentials.Password(profile.id.toCharArray()))
            val source = if (!remote) local else runBlocking {
                val root = firstFolderForPicker(engine, profile.id)
                val broken = readRemoteFolderForPicker(engine, profile.id, root, local, context).videos.single { it.name == "broken.mp4" }
                engine.show(broken)
                RemoteMediaProvider.uri(context, broken)
            }
            val media = object : ViewerMedia {
                override val viewerId = profile.id
                override val mediaKey: MediaKey? = null
                override val kind = MediaKind.Video
                override val generationModified = 0L
                override val timelineSortMillis = 0L
                override val width = 320
                override val height = 240
                override val durationMillis = 3000L
                override val isFavorite = false
                override val displayName = "Broken.mp4"
            }
            instrumentation.runOnMainSync {
                controller = VideoViewerController(context).also { it.select(source, autoplay = true) }
            }
            val player = checkNotNull(controller)
            compose.setContent {
                LightforgeTheme(darkTheme = !remote, dynamicColor = true) {
                    RepairVideoHost(player, { original, pick, dismiss -> RepairVideoPicker(original, pick, dismiss) }) {
                        ViewerContent(media = media, mediaItems = listOf(media), photoState = null,
                            videoController = player, thumbnailLoader = null, isFavorite = false,
                            onBack = {}, onToggleFavorite = null, onShare = {}, onShareSanitized = null,
                            onDetails = null, onEdit = null, onRename = null, onCopy = null, onMove = null,
                            onOpenWith = null, onSetAs = null, onPrint = null, onRepairDate = null,
                            onTrash = null, onSelectMedia = {})
                    }
                }
            }
            val id = if (remote) "server" else "local"
            choose(context.getString(ViewerR.string.repair_choose), "$id-before")
            if (remote) {
                choose(context.getString(R.string.repair_picker_local), "$id-sources")
                choose(path, "$id-folders")
                choose(name, "$id-files")
            } else {
                choose(profile.name, "$id-sources")
                choose("other.mp4", "$id-files")
            }
            compose.waitUntil(15_000) { (player.state.value as? VideoViewerState.Ready)?.firstFrameRendered == true }
            instrumentation.runOnMainSync { player.pause(); player.seekTo(1500) }
            compose.waitForIdle()
            android.os.SystemClock.sleep(500)
            compose.onNodeWithText(context.getString(ViewerR.string.repair_save)).assertExists()
            capture("$id-after")
            check((player.state.value as VideoViewerState.Ready).uri == source)
            check(resolver.openInputStream(local)!!.use { it.readBytes() }.contentEquals(bytes))
        } finally {
            instrumentation.runOnMainSync { controller?.close() }
            resolver.delete(local, null, null)
            runBlocking { engine.removeServer(profile.id) }
            engine.store.update { it.copy(ownConnections = it.ownConnections - profile) }
            AndroidRemoteCredentialVault(context).delete(profile.id)
        }
    }
}
