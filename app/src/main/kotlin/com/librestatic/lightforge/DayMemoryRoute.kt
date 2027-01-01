package com.librestatic.lightforge

import android.content.Context
import androidx.compose.material3.SnackbarHostState
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.feature.collections.R as CollectionsR

/** Opens the memory review with the photos of [day], or says why there is nothing to review. */
internal suspend fun openDayMemory(
    viewModel: GalleryViewModel,
    day: Long,
    snackbar: SnackbarHostState,
    context: Context,
    open: (List<MediaKey>) -> Unit,
) {
    val photos = viewModel.memoryPhotosForDay(day)
    if (photos.isEmpty()) snackbar.showSnackbar(context.getString(CollectionsR.string.manual_moment_day_no_photos))
    else open(photos)
}
