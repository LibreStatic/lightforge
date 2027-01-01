package com.librestatic.lightforge.feature.scheduledbackup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryNoticePage
import com.librestatic.lightforge.core.designsystem.GalleryProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryShapes

/** Photos on their way from the server to the phone. */
data class ServerRestoring(
    val running: Boolean,
    val done: Int = 0,
    val total: Int = 0,
    /** Brought back, already there, and not possible; they add up to [done]. */
    val restored: Int = 0,
    val alreadyThere: Int = 0,
    val failed: Int = 0,
    val stopped: Boolean = false,
    val toFolder: Boolean = false,
    /** Waits for the network. */
    val waiting: Boolean = false,
)

/** How the photos are coming back, and what happened once it ends. It can always be left. */
@Composable
fun ServerRestoringContent(state: ServerRestoring, onStop: () -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onBack)
    ServerPage(
        title = stringResource(R.string.server_restore),
        onBack = onBack,
        modifier = modifier,
        action =
            ServerPageAction(
                stringResource(if (state.running) R.string.server_restore_background else R.string.server_done),
                onClick = onBack,
            ),
    ) {
        GalleryNoticePage(Modifier.testTag("server-restoring-page"), PaddingValues(16.dp)) {
            val colors = MaterialTheme.colorScheme
            val bad = !state.running && (state.failed > 0 || state.stopped || state.done == 0)
            Surface(
                Modifier.fillMaxWidth(),
                shape = GalleryShapes.Sheet,
                color =
                    when {
                        state.running -> colors.secondaryContainer
                        bad -> colors.surfaceContainerHighest
                        else -> colors.tertiaryContainer
                    },
                contentColor =
                    when {
                        state.running -> colors.onSecondaryContainer
                        bad -> colors.onSurface
                        else -> colors.onTertiaryContainer
                    },
            ) {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Column(
                        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (state.running) Progress(state) else Ending(state)
                    }
                    if (state.running) StopButton(onStop)
                }
            }
        }
    }
}

/** Part of the notice it stops, so it is never on its own under the card. */
@Composable
private fun StopButton(onStop: () -> Unit) {
    val content = LocalContentColor.current
    OutlinedButton(
        onClick = onStop,
        modifier = Modifier.padding(top = 16.dp).heightIn(min = 48.dp).testTag("server-restore-stop"),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = content),
        border = BorderStroke(1.dp, content),
        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
    ) {
        Icon(GalleryIcons.Close, null, Modifier.padding(end = 8.dp).size(ButtonDefaults.IconSize))
        Text(stringResource(R.string.server_restore_stop))
    }
}

@Composable
private fun Progress(state: ServerRestoring) {
    PlateIcon(if (state.waiting) GalleryIcons.History else GalleryIcons.Download)
    PlateTitle(stringResource(if (state.waiting) R.string.server_waiting else R.string.server_restoring))
    if (state.waiting) return PlateText(stringResource(R.string.server_waiting_body))
    if (state.total == 0) return PlateText(stringResource(R.string.server_reading))
    PlateText(stringResource(R.string.server_restoring_count, state.done, state.total), strong = true)
    val content = LocalContentColor.current
    GalleryProgressIndicator(
        { state.done.toFloat() / state.total },
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        color = content,
        trackColor = content.copy(alpha = 0.24f),
    )
}

@Composable
private fun Ending(state: ServerRestoring) {
    val some = state.restored > 0
    PlateIcon(if (some || state.alreadyThere > 0) GalleryIcons.CheckCircle else GalleryIcons.Warning)
    PlateTitle(
        stringResource(
            when {
                state.stopped -> R.string.server_restore_stopped
                some -> R.string.server_restored
                else -> R.string.server_restored_none
            }
        )
    )
    if (some) {
        PlateText(pluralStringResource(R.plurals.server_restored_count, state.restored, state.restored), strong = true)
        PlateText(stringResource(if (state.toFolder) R.string.server_restored_folder else R.string.server_restored_gallery))
    }
    if (state.alreadyThere > 0) PlateText(pluralStringResource(R.plurals.server_restored_already, state.alreadyThere, state.alreadyThere))
    if (state.failed > 0) PlateText(pluralStringResource(R.plurals.server_restored_failed, state.failed, state.failed))
    if (state.done == 0 && !state.stopped) PlateText(stringResource(R.string.server_failed))
}
