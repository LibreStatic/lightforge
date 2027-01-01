package com.librestatic.lightforge.feature.privatealbum

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.librestatic.lightforge.core.designsystem.GalleryLoadingIndicator

/** Takes the place of the album while it cannot be used yet. */
@Composable
internal fun PrivateAlbumBusy(text: String, modifier: Modifier = Modifier) {
    Column(
        modifier.testTag("private-index-loading"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        GalleryLoadingIndicator(Modifier.size(56.dp))
        Text(
            text,
            Modifier.padding(horizontal = 32.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
    }
}

/** Something started from the open album that has to end before anything else. */
@Composable
internal fun PrivateAlbumBusyDialog(text: String) = AlertDialog(
    onDismissRequest = {},
    modifier = Modifier.testTag("private-busy-dialog"),
    properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, securePolicy = SecureFlagPolicy.SecureOn),
    text = {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            GalleryLoadingIndicator(Modifier.size(32.dp))
            Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    },
    confirmButton = {},
)
