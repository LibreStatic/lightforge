package com.librestatic.lightforge.feature.scheduledbackup

import android.app.Activity
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryLoadingIndicator
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.designsystem.GalleryStepProgress
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import kotlin.math.roundToInt

private val PageWidth = 640.dp

/** Every screen of the backups on a server: bar, one readable column and, at most, one main button. */
@Composable
internal fun ServerPage(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    menu: @Composable RowScope.() -> Unit = {},
    action: ServerPageAction? = null,
    body: @Composable (PaddingValues) -> Unit,
) {
    Column(modifier.fillMaxSize().keepClearOfKeyboard(), horizontalAlignment = Alignment.CenterHorizontally) {
        GalleryTopAppBar(
            title = title,
            onBack = onBack,
            navigationContentDescription = stringResource(R.string.server_back),
            actions = menu,
            // The shell scaffold already keeps these screens clear of the system bars.
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        Box(Modifier.weight(1f).widthIn(max = PageWidth).fillMaxWidth()) {
            body(PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp))
        }
        if (action != null) {
            HorizontalDivider(Modifier.widthIn(max = PageWidth).padding(horizontal = 16.dp))
            Column(
                Modifier.widthIn(max = PageWidth).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                action.note?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Button(
                    onClick = action.onClick,
                    enabled = action.enabled && !action.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("server-next"),
                ) {
                    if (action.busy) {
                        GalleryLoadingIndicator(Modifier.size(24.dp).padding(end = 8.dp), color = MaterialTheme.colorScheme.onSurface)
                    } else if (action.icon != null) {
                        Icon(action.icon, null, Modifier.padding(end = 8.dp).size(20.dp))
                    }
                    Text(action.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * Gives the keyboard its room at the bottom of the page. Left to itself the window slides up to show the field
 * being typed in, and takes the top bar under the status bar with it.
 */
@Composable
private fun Modifier.keepClearOfKeyboard(): Modifier {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = generateSequence(view.context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>().firstOrNull()?.window
        if (window != null && pagesResizing++ == 0) {
            @Suppress("DEPRECATION")
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        // A window that did not ask for either mode picks one again whenever a view is shown or hidden, from
        // whether it holds anything that scrolls: without this it goes back to sliding up.
        view.isScrollContainer = true
        onDispose {
            if (window != null && --pagesResizing == 0) {
                view.isScrollContainer = false
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_UNSPECIFIED)
            }
        }
    }
    // The navigation bar below the page is already left out of it, so only what the keyboard covers is given up.
    var below by remember { mutableIntStateOf(0) }
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current)
    return onGloballyPositioned {
        below = (it.findRootCoordinates().size.height - it.positionInRoot().y - it.size.height).roundToInt()
            .coerceAtLeast(0)
    }.padding(bottom = with(LocalDensity.current) { (keyboard - below).coerceAtLeast(0).toDp() })
}

/** Pages can overlap while one slides over the other. */
private var pagesResizing = 0

internal class ServerPageAction(
    val label: String,
    val icon: ImageVector? = null,
    val enabled: Boolean = true,
    val busy: Boolean = false,
    val note: String? = null,
    val onClick: () -> Unit,
)

@Composable
internal fun ServerList(padding: PaddingValues, tag: String, state: LazyListState = rememberLazyListState(), content: LazyListScope.() -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().testTag(tag),
        state = state,
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
internal fun ServerStep(step: Int, title: String, body: String, steps: Int = ServerSetupSteps) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GalleryStepProgress(stringResource(R.string.server_step, step, steps), step, steps)
        ServerTitle(title, body, Modifier.padding(top = 12.dp))
    }
}

/** Connect, confirm, where the copies go and which photos. */
const val ServerSetupSteps = 4

@Composable
internal fun ServerTitle(title: String, body: String?, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (body != null) {
            Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun ServerSection(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(top = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/** Two or more answers side by side; they go one under the other when the text does not fit. */
@Composable
internal fun ServerChoices(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, tag: String) {
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().selectableGroup().testTag(tag),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        maxItemsInEachRow = 2,
    ) {
        labels.forEachIndexed { index, label ->
            val colors = MaterialTheme.colorScheme
            Surface(
                Modifier.weight(1f)
                    .testTag("$tag-$index")
                    .selectable(index == selected, role = Role.RadioButton) { onSelect(index) },
                shape = GalleryShapes.Card,
                color = if (index == selected) colors.secondaryContainer else colors.surfaceContainerHigh,
                contentColor = if (index == selected) colors.onSecondaryContainer else colors.onSurface,
            ) {
                Row(
                    Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RadioButton(selected = index == selected, onClick = null)
                    Text(label, style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}

/** A row that opens something. */
@Composable
internal fun ServerRow(
    title: String,
    icon: ImageVector,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    detail: String? = null,
    trailing: ImageVector? = GalleryIcons.ChevronForward,
) {
    val shape = GalleryShapes.Card
    val color = MaterialTheme.colorScheme.surfaceContainerHigh
    val onColor = MaterialTheme.colorScheme.onSurface
    val body: @Composable () -> Unit = {
        Row(
            Modifier.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ServerIcon(icon)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (detail != null) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailing != null && onClick != null) Icon(trailing, null)
        }
    }
    if (onClick == null) Surface(modifier.fillMaxWidth(), shape, color, onColor, content = body)
    else Surface(onClick, modifier.fillMaxWidth(), shape = shape, color = color, contentColor = onColor, content = body)
}

@Composable
internal fun ServerIcon(icon: ImageVector) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Icon(icon, null, Modifier.padding(8.dp).size(20.dp))
    }
}

/** A calm box for something worth knowing. */
@Composable
internal fun ServerNote(title: String?, body: String, icon: ImageVector, error: Boolean = false, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier.fillMaxWidth(),
        shape = GalleryShapes.Card,
        color = if (error) colors.errorContainer else colors.secondaryContainer,
        contentColor = if (error) colors.onErrorContainer else colors.onSecondaryContainer,
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, Modifier.size(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (title != null) Text(title, style = MaterialTheme.typography.titleSmall)
                Text(body, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
