package com.librestatic.lightforge.feature.photoeditor

import android.content.Context
import android.view.ContextThemeWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.emoji2.emojipicker.EmojiPickerView
import androidx.emoji2.emojipicker.RecentEmojiProvider
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySpacing

/**
 * The emoji the person placed last, most recent first, kept in a small SharedPreferences file. The panel's
 * row and the full picker's "recent" section both read it.
 */
internal class PhotoDrawEmojiRecents(context: Context) : RecentEmojiProvider {
    private val prefs = context.applicationContext.getSharedPreferences("photo_editor_emoji", Context.MODE_PRIVATE)

    var recent: List<String> by mutableStateOf(
        prefs.getString(KEY, null)?.split(SEPARATOR)?.filter(String::isNotEmpty).orEmpty(),
    )
        private set

    override fun recordSelection(emoji: String) {
        recent = recentEmojiAfterPick(recent, emoji)
        prefs.edit().putString(KEY, recent.joinToString(SEPARATOR)).apply()
    }

    override suspend fun getRecentEmojiList(): List<String> = recent

    private companion object {
        const val KEY = "recent"
        const val SEPARATOR = "\n"
    }
}

/** The emoji tool's controls: the way into the full picker, and a row of recent and common stickers. */
@Composable
internal fun DrawEmojiStickers(onPick: (String) -> Unit) {
    val context = LocalContext.current
    val recents = remember(context) { PhotoDrawEmojiRecents(context) }
    var pickerOpen by remember { mutableStateOf(false) }

    DrawActionRow(
        icon = GalleryIcons.Emoji,
        label = stringResource(R.string.photo_editor_draw_all_emoji),
        enabled = true,
        testTag = "photo-draw-all-emoji",
        onClick = { pickerOpen = true },
    )
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Xs),
        modifier = Modifier.fillMaxWidth().testTag("photo-draw-emoji-grid"),
    ) {
        items(emojiShortlist(recents.recent), key = { it }) { emoji ->
            Surface(
                onClick = {
                    recents.recordSelection(emoji)
                    onPick(emoji)
                },
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(48.dp).animateItem(),
            ) {
                Box(contentAlignment = Alignment.Center) { Text(emoji, style = MaterialTheme.typography.titleLarge) }
            }
        }
    }

    if (pickerOpen) {
        DrawEmojiPickerSheet(
            recents = recents,
            onDismiss = { pickerOpen = false },
            onPick = { emoji ->
                pickerOpen = false
                onPick(emoji)
            },
        )
    }
}

/** Every emoji, by category and with skin-tone variants, in the platform's picker. It records the pick in [recents]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DrawEmojiPickerSheet(recents: PhotoDrawEmojiRecents, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    // The picker is a View and takes its text and icon colours from its context's theme, not from Compose,
    // so it gets the platform theme that matches the sheet it is drawn on.
    val dark = MaterialTheme.colorScheme.surfaceContainerLow.luminance() < 0.5f
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag("photo-draw-emoji-picker"),
    ) {
        AndroidView(
            factory = { context ->
                val theme = if (dark) android.R.style.Theme_DeviceDefault else android.R.style.Theme_DeviceDefault_Light
                EmojiPickerView(ContextThemeWrapper(context, theme)).apply {
                    emojiGridColumns = 8
                    setRecentEmojiProvider(recents)
                    setOnEmojiPickedListener { item -> onPick(item.emoji) }
                }
            },
            modifier = Modifier.fillMaxWidth().height(420.dp).padding(horizontal = GallerySpacing.Sm),
        )
    }
}
