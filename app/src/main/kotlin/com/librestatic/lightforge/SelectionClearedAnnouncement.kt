package com.librestatic.lightforge

import android.view.accessibility.AccessibilityManager
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource

/**
 * Tells screen-reader users that the selection ended. When it ended because its photos became a
 * memory, which [takeMemorySaved] reports once, it says that instead of "0 selected".
 */
@Composable
internal fun SelectionClearedAnnouncement(
    selectionCount: Long,
    takeMemorySaved: () -> Boolean,
    snackbarHostState: SnackbarHostState,
) {
    val context = LocalContext.current
    val clearedMessage = stringResource(R.string.selection_count, 0L)
    val memorySavedMessage = stringResource(R.string.memory_saved)
    var previousSelectionCount by remember { mutableStateOf(selectionCount) }
    LaunchedEffect(selectionCount) {
        val previous = previousSelectionCount
        previousSelectionCount = selectionCount
        if (previous <= 0L || selectionCount != 0L) return@LaunchedEffect
        val message = if (takeMemorySaved()) memorySavedMessage else clearedMessage
        // The live count leaves composition at zero. A visible, polite Snackbar covers that
        // terminal transition without a hidden focus target or an initial "0 selected" announcement.
        // A new selection cancels a queued clear message through this effect's count key.
        // Only screen-reader users need it; for everyone else it delays the action's own Snackbar.
        val screenReaderOn = context.getSystemService(AccessibilityManager::class.java)
            ?.isTouchExplorationEnabled == true
        if (screenReaderOn) snackbarHostState.showSnackbar(message)
    }
}
