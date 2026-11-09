package com.librestatic.lightforge.feature.photos

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.MediaKey
import java.time.LocalDateTime
import java.time.ZoneOffset

// Debug-only entry points for tools/compose-driver: the real date edit sheet content over fake items.

private val Zone = ZoneOffset.UTC
private fun at(day: Int, hour: Int, minute: Int) =
    LocalDateTime.of(2026, 8, day, hour, minute).atZone(Zone).toInstant().toEpochMilli()

private val SampleItems = listOf(
    DateEditSheetItem(MediaKey("external", 1), "IMG_2041.jpg", at(12, 14, 5), DateEditItemNote.Normal),
    DateEditSheetItem(MediaKey("external", 2), "IMG_2042.jpg", at(12, 14, 9), DateEditItemNote.Normal),
    DateEditSheetItem(MediaKey("external", 3), "VID_2043.mp4", at(12, 15, 30), DateEditItemNote.IndexOnly),
    DateEditSheetItem(MediaKey("external", 4), "IMG_2044.heic", at(13, 9, 0), DateEditItemNote.WillSkip),
    DateEditSheetItem(MediaKey("external", 5), "IMG_2045.jpg", at(13, 10, 20), DateEditItemNote.Normal),
)

@Composable
private fun DateEditFrame(tab: Int) {
    LightforgeTheme {
        Surface(Modifier.fillMaxSize()) {
            DateEditSheetContent(SampleItems, Zone, onApply = {}, onDismiss = {}, initialTab = tab)
        }
    }
}

/** Shift tab with five mixed items: a video (index only) and a HEIC that is skipped. */
@Preview
@Composable
fun DateEditShiftPreview() = DateEditFrame(tab = 0)

/** Set date tab with several items: date button, time input and the keep-order switch. */
@Preview
@Composable
fun DateEditSetDatePreview() = DateEditFrame(tab = 1)
