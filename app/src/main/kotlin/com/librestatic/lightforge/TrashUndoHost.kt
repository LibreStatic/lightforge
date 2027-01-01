package com.librestatic.lightforge

import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.flow.StateFlow

private class TrashUndoVisuals(
    val offerId: Long,
    override val message: String,
    override val actionLabel: String,
) : SnackbarVisuals {
    override val duration = SnackbarDuration.Indefinite
    override val withDismissAction = false
}

/**
 * Shows the "Moved N items to trash" snackbar with an Undo action for the offer in [offers].
 *
 * The controller owns the window (it ends the offer after a few seconds), so the snackbar is
 * Indefinite: an action label would force that anyway, and the offer leaving composition dismisses
 * it, which also lets a newer offer replace an older one.
 */
@Composable
internal fun TrashUndoHost(
    offers: StateFlow<TrashUndoOffer?>,
    snackbarHostState: SnackbarHostState,
    onUndo: (offerId: Long) -> Unit,
) {
    val offer by offers.collectAsState()
    val current = offer ?: return
    val message = pluralStringResource(R.plurals.trash_undo_message, current.count, current.count)
    val actionLabel = stringResource(R.string.trash_undo_action)
    val undo by rememberUpdatedState(onUndo)
    LaunchedEffect(current.id) {
        // Cancelling this effect (offer expired or replaced) removes the snackbar from the host.
        val result = snackbarHostState.showSnackbar(
            TrashUndoVisuals(current.id, message, actionLabel),
        )
        if (result == SnackbarResult.ActionPerformed) undo(current.id)
    }
}

@Composable
internal fun GallerySnackbarHost(state: SnackbarHostState, onUndoShown: (Long) -> Unit) {
    SnackbarHost(state) { data ->
        val visuals = data.visuals
        if (visuals is TrashUndoVisuals) {
            LaunchedEffect(visuals.offerId) { onUndoShown(visuals.offerId) }
        }
        Snackbar(data)
    }
}
