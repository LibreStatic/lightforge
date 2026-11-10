package com.librestatic.lightforge.feature.photos

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.librestatic.lightforge.core.designsystem.LightforgeTheme

// Debug-only entry points for tools/compose-driver: the real batch "Tags and rating" sheet content over fake tags.

private val SampleTags = listOf("Family", "Holiday", "Food", "Friends", "Buenos Aires", "Beach")
private val Suggestions = listOf("Family", "Friends", "Food", "Holiday", "Beach", "Buenos Aires", "Birthday")

@Composable
private fun TagsRatingFrame(content: @Composable () -> Unit) {
    LightforgeTheme { Surface(Modifier.fillMaxSize()) { content() } }
}

/** Twelve photos selected, nothing chosen yet: Apply is disabled and the rating is "Unchanged". */
@Preview
@Composable
fun TagsRatingEmptyPreview() = TagsRatingFrame {
    TagsRatingSheetContent(12, SampleTags, Suggestions, onApply = {}, onDismiss = {})
}

/** Tags queued to add, two existing tags marked for removal and a rating of 4. */
@Preview
@Composable
fun TagsRatingFilledPreview() = TagsRatingFrame {
    TagsRatingSheetContent(
        12, SampleTags, Suggestions, onApply = {}, onDismiss = {},
        initialAdd = listOf("Summer", "Beach"), initialRemove = setOf("Food", "Friends"), initialRating = 4,
        onWriteToFiles = {},
    )
}

/** Selected items carry no tags: the remove section explains it. */
@Preview
@Composable
fun TagsRatingNoExistingTagsPreview() = TagsRatingFrame {
    TagsRatingSheetContent(1, emptyList(), Suggestions, onApply = {}, onDismiss = {}, initialRating = 0)
}
