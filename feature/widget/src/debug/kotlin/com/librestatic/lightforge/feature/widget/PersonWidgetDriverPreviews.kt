package com.librestatic.lightforge.feature.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.librestatic.lightforge.core.database.WidgetPersonChoiceRow
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.FakeThumbnailSource
import com.librestatic.lightforge.core.thumbnail.ThumbnailRequest

// Debug-only, zero-argument entry points for tools/compose-driver: the real picker on fake people.
// "u3" has no usable photo and the photo of "u1" is damaged.

private val people = listOf(
    WidgetPersonChoiceRow("a", "Ana", 214),
    WidgetPersonChoiceRow("b", "Maximiliano Fernández de la Vega", 87),
) + (1..12).map { WidgetPersonChoiceRow("u$it", null, 40 - it * 3) }

private fun fakePortrait(clusterId: String): ImageBitmap? = if (clusterId == "u3") null else if (clusterId == "u1") throw java.io.IOException("damaged") else FakeThumbnailSource.load(
    ThumbnailRequest(MediaKey("external_primary", clusterId.hashCode().toLong()), 0, 160, 160),
    android.os.CancellationSignal(),
).asImageBitmap()

@Composable
private fun Picker(state: PersonPickerState) = LightforgeTheme {
    PersonPickerScreen(state, ::fakePortrait, onPick = {}, onClose = {}, onRetry = {}, onOpenPeople = {})
}

@androidx.compose.ui.tooling.preview.Preview
@Composable
fun PersonWidgetPickerPreview() = Picker(PersonPickerState.People(people))

@androidx.compose.ui.tooling.preview.Preview
@Composable
fun PersonWidgetPickerEmptyPreview() = Picker(PersonPickerState.People(emptyList()))

@androidx.compose.ui.tooling.preview.Preview
@Composable
fun PersonWidgetPickerFailedPreview() = Picker(PersonPickerState.Failed)
