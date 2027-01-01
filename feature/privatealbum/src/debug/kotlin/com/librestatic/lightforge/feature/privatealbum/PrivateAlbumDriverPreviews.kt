package com.librestatic.lightforge.feature.privatealbum

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.designsystem.LocalMediaTileDetailsChange
import com.librestatic.lightforge.core.designsystem.LocalThumbnailTileSettings
import com.librestatic.lightforge.core.designsystem.ThumbnailTileSettings

// Debug-only, zero-argument entry points for tools/compose-driver and Android Studio previews.
// Each one feeds fake state into the real production composable.

/** The warning shown before a portable export that would carry one RAW photo with a virtual crop. */
@Preview
@Composable
fun PrivatePortableVirtualCropDialogPreview() = PrivateFrame {
    PrivatePortableVirtualCropDialog(count = 1, onContinue = {}, onCancel = {})
}

/** The same warning for several photos. */
@Preview
@Composable
fun PrivatePortableVirtualCropDialogManyPreview() = PrivateFrame {
    PrivatePortableVirtualCropDialog(count = 14, onContinue = {}, onCancel = {})
}

/** The open album: squares like the ones in Photos, with short and long names left to TalkBack. */
@Preview
@Composable
fun PrivateAlbumGridPreview() = OpenAlbumFrame(details = false)

/** The same album in the detailed view: name and size below each tile, in equal cards. */
@Preview
@Composable
fun PrivateAlbumGridDetailsPreview() = OpenAlbumFrame(details = true)

/** An album whose key is gone for good, which still holds files. */
@Preview
@Composable
fun PrivateAlbumLostPreview() = PrivateFrame {
    PrivateAlbumUnavailable(lost = true, onRetry = {}, onStartOver = {}, modifier = Modifier.fillMaxSize())
}

/** An album whose key is gone, which the recovery code still opens. */
@Preview
@Composable
fun PrivateAlbumRecoverablePreview() = PrivateFrame {
    PrivateAlbumUnavailable(lost = false, onRetry = {}, onStartOver = {}, modifier = Modifier.fillMaxSize(), onRecover = {})
}

/** Where to keep the recovery code; "Show the code" reveals it. */
@Preview
@Composable
fun PrivateRecoverySavePreview() = PrivateFrame {
    PrivateRecoverySaveDialog(PreviewCode, saved = false, places = emptySet(), savingTo = null, message = null, onSaveToManager = {}, onSaveToFile = {}, onCopy = {}, onRetry = null, onClose = {})
}

/** The same dialog once the code is kept somewhere. */
@Preview
@Composable
fun PrivateRecoverySavedPreview() = PrivateFrame {
    PrivateRecoverySaveDialog(PreviewCode, saved = true, places = setOf(PrivateRecoveryPlace.Manager), savingTo = null, message = null, onSaveToManager = {}, onSaveToFile = {}, onCopy = {}, onRetry = null, onClose = {})
}

/** The same dialog while Google or the password manager answers. */
@Preview
@Composable
fun PrivateRecoverySavingPreview() = PrivateFrame {
    PrivateRecoverySaveDialog(PreviewCode, saved = false, places = emptySet(), savingTo = PrivateRecoveryPlace.Manager, message = null, onSaveToManager = {}, onSaveToFile = {}, onCopy = {}, onRetry = null, onClose = {})
}

/** The album between the fingerprint and its contents. */
@Preview
@Composable
fun PrivateAlbumBusyPreview() = PrivateFrame { PrivateAlbumBusy("Opening private album…", Modifier.fillMaxSize()) }

/** A copy on its way out of the album. */
@Preview
@Composable
fun PrivateAlbumBusyDialogPreview() = PrivateFrame { PrivateAlbumBusyDialog("Exporting a copy…") }

/** How to bring the code back; "Type the code" opens the text field. */
@Preview
@Composable
fun PrivateRecoveryOpenPreview() = PrivateFrame {
    var typing by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    PrivateRecoveryOpenDialog(message = null, typing = typing, text = text, onTyping = { typing = it }, onText = { text = it }, onFindInManager = {}, onChooseFile = {}, onCode = {}, onClose = {})
}

/** The open album with the reminder to keep the code. */
@Preview
@Composable
fun PrivateRecoveryReminderPreview() = PrivateFrame {
    Column {
        GalleryTopAppBar(
            title = "Private album (${previewItems.size})",
            onBack = {},
            actions = { PrivateAlbumActions(hasMedia = true, onAdd = {}, onProtectKeys = null, onPortable = {}, onRecovery = {}) },
        )
        PrivateRecoveryReminder(onOpen = {}, onDismiss = {})
        PrivateAlbumGrid(previewItems, onOpen = {})
    }
}

/** The setup of a new album, with the warning about the screen lock. */
@Preview
@Composable
fun PrivateAlbumSetupPreview() = PrivateFrame {
    PrivateKeyProtectionContent(PrivateKeyProtectionPhase.Confirmation, onConfirm = {}, onDismiss = {}, newAlbum = true)
}

/** The real actions and grid of the open album; the menu switches the detailed view. */
@Composable
private fun OpenAlbumFrame(details: Boolean) = PrivateFrame {
    var showDetails by remember { mutableStateOf(details) }
    CompositionLocalProvider(
        LocalThumbnailTileSettings provides ThumbnailTileSettings(showDetails = showDetails),
        LocalMediaTileDetailsChange provides { showDetails = it },
    ) {
        Column {
            GalleryTopAppBar(
                title = "Private album (${previewItems.size})",
                onBack = {},
                actions = { PrivateAlbumActions(hasMedia = true, onAdd = {}, onProtectKeys = {}, onPortable = {}) },
            )
            PrivateAlbumGrid(previewItems, onOpen = {})
        }
    }
}

private const val PreviewCode = "7K2M-Q9XD-4HTB-W0RN-58ZC-JE3V-G1PA-S6YF"

private val previewItems = List(14) { index ->
    val video = index % 4 == 1
    val name = if (index % 3 == 0) "Holiday in Bariloche with the whole family and both dogs, day $index" else "IMG_$index"
    PrivateMediaEntity(
        id = index + 1L,
        originalMediaKey = "external_primary:$index",
        originalMimeType = if (video) "video/mp4" else "image/jpeg",
        originalDisplayName = name + if (video) ".mp4" else ".jpg",
        containerPath = "",
        containerSizeBytes = 2_400_000L + index * 310_000L,
        encryptedDataKey = ByteArray(0),
        dataKeyIv = ByteArray(0),
        chunkSize = 1,
        totalChunks = 1,
        ivBase = ByteArray(0),
        sha256 = ByteArray(0),
        addedAtMillis = 0L,
        mediaKind = if (video) "video" else "image",
        durationMillis = if (video) 72_000L else 0L,
    )
}

@Composable
private fun PrivateFrame(content: @Composable () -> Unit) {
    LightforgeTheme {
        Surface(
            Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) { content() }
    }
}
