package com.librestatic.lightforge.core.designsystem

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

// Debug-only, zero-argument entry points for tools/compose-driver: pages with a single notice.

/** The notice alone, in the middle. */
@Composable
fun GalleryNoticePagePreview() = Page { Notice() }

/** Under what stays on top: the notice takes the middle of the rest. */
@Composable
fun GalleryNoticePageHeaderPreview() = Page(header = true) { Notice() }

/** More text than fits: it starts at the top and scrolls to the end. */
@Composable
fun GalleryNoticePageLongPreview() = Page(header = true) { repeat(6) { Notice(if (it == 5) "notice-last" else "notice-$it") } }

@Composable
private fun Page(header: Boolean = false, notice: @Composable () -> Unit) = LightforgeTheme(dynamicColor = false) {
    Surface(Modifier.fillMaxSize()) {
        GalleryNoticePage(
            Modifier.testTag("notice-page"),
            PaddingValues(16.dp),
            header = if (header) ({ Text("Server at home", Modifier.testTag("notice-header"), style = MaterialTheme.typography.titleMedium) }) else null,
        ) { notice() }
    }
}

@Composable
private fun Notice(tag: String = "notice") = Surface(
    Modifier.fillMaxWidth().testTag(tag), GalleryShapes.Sheet, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer,
) {
    Text("Bringing your photos back. You can keep using the phone while it finishes.", Modifier.padding(24.dp))
}
