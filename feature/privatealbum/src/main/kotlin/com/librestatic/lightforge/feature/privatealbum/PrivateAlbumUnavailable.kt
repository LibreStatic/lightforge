package com.librestatic.lightforge.feature.privatealbum

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.librestatic.lightforge.core.designsystem.GalleryExpressiveButton
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryStateContent
import androidx.compose.ui.unit.dp

/**
 * An album that did not open: try again, use the recovery code when only the key of the phone is gone
 * ([onRecover]), or start over once it is certain that it never will.
 */
@Composable
internal fun PrivateAlbumUnavailable(
    lost: Boolean,
    onRetry: () -> Unit,
    onStartOver: () -> Unit,
    modifier: Modifier = Modifier,
    onRecover: (() -> Unit)? = null,
) {
    var confirming by remember(lost) { mutableStateOf(false) }
    if (onRecover != null) {
        val recoverTitle = stringResource(R.string.private_recoverable_title)
        GalleryStateContent(
            title = recoverTitle,
            body = stringResource(R.string.private_recoverable_body),
            illustrationDescription = recoverTitle,
            modifier = modifier.testTag("private-index-recoverable"),
            illustration = { Icon(GalleryIcons.Lock, contentDescription = null) },
            action = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GalleryExpressiveButton(onClick = onRecover, modifier = Modifier.testTag("private-recover")) {
                        Text(stringResource(R.string.private_recovery_use), textAlign = TextAlign.Center)
                    }
                    TextButton(onClick = { confirming = true }, modifier = Modifier.testTag("private-start-over")) {
                        Text(stringResource(R.string.private_start_over))
                    }
                }
            },
        )
        if (confirming) PrivateStartOverDialog(
            onConfirm = { confirming = false; onStartOver() },
            onDismiss = { confirming = false },
            recoverable = true,
        )
        return
    }
    val title = stringResource(if (lost) R.string.private_lost_title else R.string.private_index_unavailable_title)
    GalleryStateContent(
        title = title,
        body = stringResource(if (lost) R.string.private_lost_body else R.string.private_index_unavailable_body),
        illustrationDescription = title,
        modifier = modifier.testTag(if (lost) "private-index-lost" else "private-index-unavailable"),
        illustration = { Icon(GalleryIcons.Lock, contentDescription = null) },
        action = {
            GalleryExpressiveButton(
                onClick = { if (lost) confirming = true else onRetry() },
                modifier = Modifier.testTag(if (lost) "private-start-over" else "private-index-retry"),
            ) {
                Text(stringResource(if (lost) R.string.private_start_over else R.string.private_index_retry))
            }
        },
    )
    if (confirming) PrivateStartOverDialog(
        onConfirm = { confirming = false; onStartOver() },
        onDismiss = { confirming = false },
    )
}

@Composable
internal fun PrivateStartOverDialog(onConfirm: () -> Unit, onDismiss: () -> Unit, recoverable: Boolean = false) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.private_start_over_title)) },
        text = { Text(stringResource(if (recoverable) R.string.private_start_over_body_recoverable else R.string.private_start_over_body)) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag("private-start-over-confirm"),
            ) { Text(stringResource(R.string.private_start_over_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.private_cancel)) }
        },
    )
}
