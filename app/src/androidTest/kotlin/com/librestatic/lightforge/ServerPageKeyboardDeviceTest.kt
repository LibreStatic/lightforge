package com.librestatic.lightforge

import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithText
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.feature.scheduledbackup.ServerConnectContent
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** With the keyboard up, the top bar of the server screens stays below the status bar. */
@RunWith(AndroidJUnit4::class)
class ServerPageKeyboardDeviceTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun insets(view: View) = ViewCompat.getRootWindowInsets(view)!!

    @Test
    fun theTitleStaysPutWhileTypingInALowField() {
        compose.runOnUiThread {
            compose.activity.enableEdgeToEdge()
            compose.activity.setContent {
                MaterialTheme {
                    Box(Modifier.safeDrawingPadding()) {
                        ServerConnectContent(
                            // A tall form, so that the field typed in is where the keyboard comes up.
                            protocols = listOf(RemoteProtocol.SMB, RemoteProtocol.SFTP),
                            editing = null,
                            draft = null,
                            keyName = null,
                            busy = false,
                            problem = null,
                            onPickKey = {},
                            onConnect = { _, _ -> },
                            onBack = {},
                            title = "Server title",
                        )
                    }
                }
            }
        }
        val before = compose.onNodeWithText("Server title").getBoundsInRoot().top
        compose.onNodeWithTag("server-connect").performScrollToNode(hasTestTag("server-share"))
        compose.onNodeWithTag("server-share").performClick()
        val decor = compose.activity.window.decorView
        compose.waitUntil(10_000) { insets(decor).isVisible(WindowInsetsCompat.Type.ime()) }
        Thread.sleep(1_000)
        compose.waitForIdle()
        val location = IntArray(2)
        compose.activity.findViewById<View>(android.R.id.content).getLocationOnScreen(location)
        assertTrue("The window slid up: ${location[1]} mode=${compose.activity.window.attributes.softInputMode}", location[1] >= 0)
        val after = compose.onNodeWithText("Server title").getBoundsInRoot().top
        assertTrue("The title moved from $before to $after", after == before)
        val next = compose.onNodeWithTag("server-next").getBoundsInRoot().bottom
        val keyboard = insets(decor).getInsets(WindowInsetsCompat.Type.ime()).bottom
        val limit = with(compose.density) { (decor.height - keyboard).toDp() }
        assertTrue("The button is behind the keyboard: $next > $limit", next <= limit)
    }
}
