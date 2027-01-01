package com.librestatic.lightforge

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.feature.remotealbums.RemoteAlbumsHost
import com.librestatic.lightforge.feature.remotealbums.RemoteScreen
import com.librestatic.lightforge.feature.remotebackup.RemoteBackupProfiles
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/**
 * One Back gesture leaves the viewer of a server, also while the pages are still moving.
 *
 * Needs gesture navigation and a slow WebDAV server on the host with at least 12 photos in its root, user and
 * password "fixture", e.g. `rclone serve webdav <dir> --addr 127.0.0.1:18080 --user fixture --pass fixture
 * --bwlimit 1M`, and `-e webdavPort 18080`.
 */
class RemoteViewerBackAppDeviceTest {
    // In real time: the clock of a compose rule stands still while the swipes come from outside.
    @get:Rule val activity = ActivityScenarioRule(MainActivity::class.java)

    @Test fun oneBackGestureLeavesTheViewerWhileSwipingThroughServerPhotos() {
        val port = InstrumentationRegistry.getArguments().getString("webdavPort")?.toInt()
        assumeTrue("needs the WebDAV fixture", port != null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val profile = RemoteProfile(
            id = "6f1c0b1e-0a2b-4c3d-8e4f-5a6b7c8d9e0f", name = "Back fixture", protocol = RemoteProtocol.WEBDAV,
            host = "10.0.2.2", port = port!!, username = "fixture", root = "/", tls = false,
        )
        RemoteBackupProfiles.add(context, profile)
        val engine = (context.applicationContext as RemoteAlbumsHost).remoteAlbums
        engine.saveSecret(profile.id, RemoteCredentials.Password("fixture".toCharArray()))
        lateinit var model: RemoteAlbumsViewModel
        activity.scenario.onActivity {
            model = ViewModelProvider(it)[RemoteAlbumsViewModel::class.java]
            model.controller.refreshConnections()
            model.controller.open(RemoteScreen.Folder(profile.id, RemotePath.Root))
            it.setContent { LightforgeTheme { RemoteAlbumsRoute(onClose = {}) } }
        }
        val controller = model.controller
        fun await(what: String, condition: () -> Boolean) {
            val end = SystemClock.uptimeMillis() + 30_000
            while (!condition()) {
                check(SystemClock.uptimeMillis() < end) { "timed out: $what" }
                SystemClock.sleep(100)
            }
        }
        await("the photos of the folder") { controller.visibleMedia().size >= 12 }
        val media = controller.visibleMedia()
        fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command),
        ).use { it.readBytes() }
        val metrics = context.resources.displayMetrics
        val width = metrics.widthPixels
        val middle = metrics.heightPixels / 2
        val viewerOpen = { controller.screens.value.lastOrNull() is RemoteScreen.Viewer }

        val failed = mutableListOf<String>()
        repeat(Rounds) { round ->
            instrumentation.runOnMainSync { controller.show(media[1 + round % 4]) }
            await("the viewer") { viewerOpen() }
            SystemClock.sleep(700)
            val swipes = 1 + round % 3
            repeat(swipes) { shell("input swipe ${width * 8 / 10} $middle ${width * 2 / 10} $middle 50") }
            SystemClock.sleep((round % 5) * 40L)
            // From the very edge: the system's Back gesture. With -e backKey true the Back key, to compare.
            if (InstrumentationRegistry.getArguments().getString("backKey") == "true") shell("input keyevent 4")
            else shell("input swipe 1 $middle ${width / 2} $middle 120")
            var closed = false
            var reopened = false
            val end = SystemClock.uptimeMillis() + 2_500
            while (SystemClock.uptimeMillis() < end) {
                if (!viewerOpen()) closed = true else if (closed) reopened = true
                SystemClock.sleep(10)
            }
            if (viewerOpen()) {
                failed += "round $round, $swipes swipes: " + if (reopened) "closed and opened again" else "never closed"
                instrumentation.runOnMainSync { while (viewerOpen()) controller.back() }
                SystemClock.sleep(1_000)
            }
            check(controller.screens.value.isNotEmpty()) { "Back went past the folder in round $round" }
        }
        Log.i("BackFixture", "${failed.size} of $Rounds: $failed")
        assertEquals("Back gestures that left the viewer open: $failed", 0, failed.size)
    }

    private companion object {
        const val Rounds = 30
    }
}
