package com.librestatic.lightforge.core.designsystem

import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.first
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp

/** One of the choices of [GalleryConnectedChoice]: a short [label], and the [description] that is read aloud. */
class GalleryChoice(val label: String, val icon: ImageVector, val description: String = label)

/**
 * Buttons joined in one row to change what the screen shows, as tall as the filter chips that go under them. It never
 * takes a second row: where it does not fit the pictures go first, and then it scrolls sideways.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GalleryConnectedChoice(
    choices: List<GalleryChoice>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** Buttons apart from each other, each with its own round shape, in the middle of the width. */
    apart: Boolean = false,
) =
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val style = MaterialTheme.typography.labelLarge
        val measurer = rememberTextMeasurer()
        val gap = if (apart) ApartGap else ButtonGroupDefaults.ConnectedSpaceBetween
        val gaps = gap * (choices.size - 1)
        val names = with(LocalDensity.current) { choices.sumOf { measurer.measure(it.label, style, maxLines = 1).size.width }.toDp() }
        // A little less inside each one makes up for the room between them, so the pictures stay.
        val side = if (apart) ApartSide else Side
        // The names say more than the pictures.
        val withIcons = names + gaps + (side * 2 + IconSize + IconGap) * choices.size <= maxWidth
        val scroll = rememberScrollState()
        var place by remember { mutableStateOf<IntRange?>(null) }
        // Only this row moves, and not the list it may be in.
        LaunchedEffect(selected, withIcons, maxWidth) {
            val (at, room) = snapshotFlow { place to scroll.viewportSize }.first { it.first != null && it.second > 0 }
            // Never while the row is being laid out.
            withFrameNanos {}
            if (at!!.first < scroll.value) scroll.scrollTo(at.first)
            else if (at.last > scroll.value + room) scroll.scrollTo(at.last - room)
        }
        Row(
            // At least as wide as the room, so that there is a middle to be in; wider than it, it scrolls.
            Modifier.fadingHorizontalScroll(scroll).then(if (apart) Modifier.widthIn(min = maxWidth) else Modifier).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(gap, if (apart) Alignment.CenterHorizontally else Alignment.Start),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            choices.forEachIndexed { index, choice ->
                ToggleButton(
                    checked = index == selected,
                    onCheckedChange = { onSelect(index) },
                    shapes =
                        when (if (apart) Apart else index) {
                            Apart -> ToggleButtonShapes(CircleShape, ToggleButtonDefaults.pressedShape, CircleShape)
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            choices.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                    contentPadding = PaddingValues(horizontal = side),
                    modifier =
                        Modifier.then(
                            if (index != selected) Modifier
                            else Modifier.onPlaced { it.positionInParent().x.toInt().let { x -> place = x..x + it.size.width } }
                        )
                            .heightIn(min = ChipHeight)
                            .semantics {
                                role = Role.RadioButton
                                contentDescription = choice.description
                            },
                ) {
                    if (withIcons) {
                        Icon(choice.icon, null, Modifier.size(IconSize))
                        Spacer(Modifier.width(IconGap))
                    }
                    Text(choice.label, Modifier.clearAndSetSemantics {}, style = style, maxLines = 1, softWrap = false)
                }
            }
        }
    }

private val Side = 14.dp
private val ApartGap = 8.dp
private val ApartSide = 12.dp
private const val Apart = -1
private val IconSize = 18.dp
private val IconGap = 6.dp

/** The one of a filter chip; the part that answers to touch is taller. */
private val ChipHeight = 32.dp
