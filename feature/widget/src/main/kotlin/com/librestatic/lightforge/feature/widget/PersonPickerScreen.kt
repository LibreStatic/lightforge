package com.librestatic.lightforge.feature.widget

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.database.WidgetPersonChoiceRow
import com.librestatic.lightforge.core.designsystem.BrokenMediaIcon
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryErrorState
import com.librestatic.lightforge.core.designsystem.GalleryExpressiveIconButton
import com.librestatic.lightforge.core.designsystem.GalleryIconClose
import com.librestatic.lightforge.core.designsystem.GalleryIconUser
import com.librestatic.lightforge.core.designsystem.GalleryLoadingState
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.ReservedLinesText
import kotlinx.coroutines.CancellationException

internal sealed interface PersonPickerState {
    data object Loading : PersonPickerState
    data object Failed : PersonPickerState
    data class People(val people: List<WidgetPersonChoiceRow>) : PersonPickerState
}

/** Whose photos should the widget show? Faces in a grid like the People screen; a name is not required. */
@Composable
internal fun PersonPickerScreen(
    state: PersonPickerState,
    loadPortrait: suspend (clusterId: String) -> ImageBitmap?,
    onPick: (WidgetPersonChoiceRow) -> Unit,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    onOpenPeople: () -> Unit,
) {
    Scaffold(
        topBar = {
            GalleryTopAppBar(
                title = stringResource(R.string.widget_person_config_title),
                navigation = {
                    GalleryExpressiveIconButton(onClick = onClose) {
                        Icon(GalleryIconClose, contentDescription = stringResource(R.string.widget_person_config_close))
                    }
                },
            )
        },
    ) { padding ->
        when {
            state is PersonPickerState.People && state.people.isNotEmpty() ->
                PersonGrid(state.people, loadPortrait, onPick, padding)
            else -> Box(
                Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
                contentAlignment = Alignment.Center,
            ) {
                when (state) {
                    PersonPickerState.Loading -> GalleryLoadingState(
                        title = stringResource(R.string.widget_person_config_loading_title),
                        body = stringResource(R.string.widget_person_config_loading_body),
                    )
                    PersonPickerState.Failed -> GalleryErrorState(
                        title = stringResource(R.string.widget_person_config_error_title),
                        body = stringResource(R.string.widget_person_config_error_body),
                        retryLabel = stringResource(R.string.widget_person_config_retry),
                        onRetry = onRetry,
                    )
                    is PersonPickerState.People -> GalleryEmptyState(
                        title = stringResource(R.string.widget_person_config_empty_title),
                        body = stringResource(R.string.widget_person_config_empty_body),
                        icon = GalleryIconUser,
                        actionLabel = stringResource(R.string.widget_person_config_open_people),
                        onAction = onOpenPeople,
                        hero = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun PersonGrid(
    people: List<WidgetPersonChoiceRow>,
    loadPortrait: suspend (String) -> ImageBitmap?,
    onPick: (WidgetPersonChoiceRow) -> Unit,
    padding: PaddingValues,
) {
    // Large text turns the grid into a list so names never collapse to a letter a line.
    val largeText = LocalDensity.current.fontScale > 1.5f
    LazyVerticalGrid(
        columns = if (largeText) GridCells.Fixed(1) else GridCells.Adaptive(104.dp),
        modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).testTag("widget_people"),
        contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp + padding.calculateBottomPadding()),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(people, key = { it.clusterId }) { person ->
            if (largeText) PersonRow(person, loadPortrait) { onPick(person) }
            else PersonTile(person, loadPortrait) { onPick(person) }
        }
    }
}

@Composable
private fun PersonTile(person: WidgetPersonChoiceRow, loadPortrait: suspend (String) -> ImageBitmap?, onClick: () -> Unit) {
    val title = person.title()
    val count = person.count()
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick, role = Role.Button)
            .semantics(mergeDescendants = true) { contentDescription = "$title. $count" }
            .testTag("widget_person_${person.clusterId}")
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Portrait(person.clusterId, loadPortrait, Modifier.fillMaxWidth().aspectRatio(1f))
        ReservedLinesText(title, style = MaterialTheme.typography.titleSmall, lines = 1, textAlign = TextAlign.Center)
        ReservedLinesText(
            count,
            style = MaterialTheme.typography.bodySmall,
            lines = 1,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun PersonRow(person: WidgetPersonChoiceRow, loadPortrait: suspend (String) -> ImageBitmap?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).clickable(onClick = onClick, role = Role.Button)
            .testTag("widget_person_${person.clusterId}").padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Portrait(person.clusterId, loadPortrait, Modifier.size(72.dp))
        Column(Modifier.weight(1f)) {
            Text(person.title(), style = MaterialTheme.typography.titleMedium)
            Text(
                person.count(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Portrait(clusterId: String, load: suspend (String) -> ImageBitmap?, modifier: Modifier) {
    var failed by remember(clusterId) { mutableStateOf(false) }
    val portrait by produceState<ImageBitmap?>(null, clusterId) {
        try { value = load(clusterId) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true }
    }
    val shaped = modifier.clip(MaterialShapes.Cookie9Sided.toShape())
    val face = portrait
    if (face != null) {
        Image(face, contentDescription = null, modifier = shaped, contentScale = ContentScale.Crop)
    } else {
        Box(shaped.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            if (failed) BrokenMediaIcon(isVideo = false)
            else Icon(GalleryIconUser, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun WidgetPersonChoiceRow.title() = displayName ?: stringResource(R.string.widget_person_config_unnamed)

@Composable
private fun WidgetPersonChoiceRow.count() =
    pluralStringResource(R.plurals.widget_person_config_photos, photoCount, photoCount)
