package com.librestatic.lightforge.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * The app's snackbar host. Snackbars also show over the viewer, which is black in every theme, so a
 * light theme's dark snackbar had no visible edge there. The outline is drawn in the snackbar's own
 * content colour, which always contrasts with its container and therefore with a backdrop like it.
 */
@Composable
fun GallerySnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(hostState, modifier) { data ->
        Snackbar(
            snackbarData = data,
            modifier = Modifier.border(
                BorderStroke(1.dp, MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = SnackbarOutlineAlpha)),
                SnackbarDefaults.shape,
            ),
        )
    }
}

private const val SnackbarOutlineAlpha = 0.38f
