package com.librestatic.lightforge.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints

/**
 * The checkbox at the start and the buttons at the end of one row. When they do not fit, as on a phone, the buttons
 * go below, still at the end. The back button takes its room on every page, also where [showBack] hides it, so that
 * the first page is laid out like the others.
 */
@Composable
internal fun NewsFooterRow(
    never: @Composable () -> Unit,
    back: @Composable () -> Unit,
    showBack: Boolean,
    next: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(contents = listOf(never, back, next), modifier = modifier) { (neverBox, backBox, nextBox), constraints ->
        val width = constraints.maxWidth
        val forward = nextBox.single().measure(Constraints(maxWidth = width))
        val backward = backBox.single().measure(Constraints(maxWidth = width))
        val actionsWidth = backward.width + forward.width
        val actionsHeight = maxOf(backward.height, forward.height)
        val check = neverBox.single()
        val oneRow = check.maxIntrinsicWidth(Constraints.Infinity) + actionsWidth <= width
        val choice = check.measure(Constraints(maxWidth = if (oneRow) width - actionsWidth else width))
        val height = if (oneRow) maxOf(choice.height, actionsHeight) else choice.height + actionsHeight
        val top = if (oneRow) (height - actionsHeight) / 2 else choice.height
        layout(width, height) {
            choice.place(0, if (oneRow) (height - choice.height) / 2 else 0)
            forward.place(width - forward.width, top + (actionsHeight - forward.height) / 2)
            if (showBack) {
                // Beside the next button in one row; at the start of their own row otherwise.
                backward.place(if (oneRow) width - actionsWidth else 0, top + (actionsHeight - backward.height) / 2)
            }
        }
    }
}
