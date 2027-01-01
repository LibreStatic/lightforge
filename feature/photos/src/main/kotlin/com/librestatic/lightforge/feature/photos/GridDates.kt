package com.librestatic.lightforge.feature.photos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.librestatic.lightforge.core.model.TimelineDayBucket
import com.librestatic.lightforge.core.model.TimelineMedia
import kotlinx.coroutines.launch

/** The dates of the photos of an album or folder of the device, for the titles among them. */
class GridDates(
    /** How many photos each day has, in the order of the grid; none while that is not known or not by a date. */
    val days: List<TimelineDayBucket>,
    val grouping: PhotosGrouping,
    val onGroupingChange: (PhotosGrouping) -> Unit,
    /** The photos at some places of the grid, for the ones that are not read yet. */
    val photosAt: suspend (places: IntRange) -> List<TimelineMedia>,
)

/** Null when there is nothing to divide the photos by. */
@Composable
fun GridDates?.rememberGridDays(): GridDays? = remember(this?.days, this?.grouping) {
    this?.takeIf { it.days.isNotEmpty() }?.let { GridDays.of(it.days, it.grouping) }
}

/** What the titles do where the photos are read by pages: a title is about all of its photos, also the ones not read. */
@Composable
fun GridDates?.rememberDayActions(
    selecting: Boolean,
    /** The photo at a place of the grid, null when it is not read yet. */
    photoAt: (Int) -> TimelineMedia?,
    isSelected: (TimelineMedia) -> Boolean,
    onSelect: (TimelineMedia, Boolean) -> Unit,
): GridDayActions? {
    val scope = rememberCoroutineScope()
    val select = rememberUpdatedState(onSelect)
    val chosen = rememberUpdatedState(isSelected)
    val dates = this ?: return null
    return GridDayActions(
        selecting = selecting,
        isSelected = { places -> places.all { at -> photoAt(at)?.let(isSelected) != false } },
        onSelect = { places, on ->
            val read = places.map(photoAt)
            val set = { photos: List<TimelineMedia> -> photos.forEach { if (chosen.value(it) != on) select.value(it, on) } }
            if (null !in read) set(read.filterNotNull()) else scope.launch { set(dates.photosAt(places)) }
        },
    )
}
