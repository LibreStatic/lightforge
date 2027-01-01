package com.librestatic.lightforge.feature.collections

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.text.format.DateUtils
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import java.time.LocalDate
import java.time.ZoneId
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import com.librestatic.lightforge.core.designsystem.GalleryShapeIllustration
import com.librestatic.lightforge.core.designsystem.galleryFadeRise
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.material3.TextButton
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import com.librestatic.lightforge.core.data.GalleryActivityEvent
import com.librestatic.lightforge.core.data.GalleryActivityType
import com.librestatic.lightforge.core.designsystem.GalleryContentWidths
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryWindowClass
import com.librestatic.lightforge.core.designsystem.galleryWindowClass

/** Rebucket events even when the history itself has not changed. */
@Composable
private fun rememberUpdatesDay(): Pair<LocalDate, ZoneId> {
    val context = LocalContext.current
    fun currentDay() = ZoneId.systemDefault().let { LocalDate.now(it) to it }
    val day = remember { mutableStateOf(currentDay()) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                day.value = currentDay()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        day.value = currentDay()
        onDispose { context.unregisterReceiver(receiver) }
    }
    return day.value
}

/**
 * @param showTitle draw the screen title in the content, like the other rail destinations
 *   (Collections): in rail layouts Updates is a rail destination with no top app bar.
 */
@Composable
fun UpdatesContent(
    events: List<GalleryActivityEvent>,
    modifier: Modifier = Modifier,
    showTitle: Boolean = false,
    interruptedSaves: Int = 0,
    onOpenInterruptedSaves: () -> Unit = {},
    onEventAction: (UpdatesAction) -> Unit = {},
) {
    val (today, zone) = rememberUpdatesDay()
    val groups = remember(events, today, zone) { groupActivityEvents(events, today, zone) }
    val interrupted: (@Composable () -> Unit)? = if (interruptedSaves > 0) {
        { InterruptedSavesCard(interruptedSaves, onOpenInterruptedSaves) }
    } else null
    val title: @Composable () -> Unit = {
        Text(
            stringResource(R.string.updates_title),
            style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier
                .padding(top = GallerySpacing.Xl, bottom = GallerySpacing.Sm)
                .semantics { heading() },
        )
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        if (galleryWindowClass(maxWidth) != GalleryWindowClass.Compact) {
            UpdatesTwoPane(events, groups, showTitle, title, interrupted, onEventAction)
        } else {
            UpdatesSinglePane(events, groups, showTitle, title, interrupted, onEventAction)
        }
    }
}

@Composable
private fun UpdatesTwoPane(
    events: List<GalleryActivityEvent>,
    groups: List<Pair<UpdatesGroup, List<GalleryActivityEvent>>>,
    showTitle: Boolean,
    title: @Composable () -> Unit,
    interrupted: (@Composable () -> Unit)?,
    onEventAction: (UpdatesAction) -> Unit,
) {
    Row(
        Modifier.fillMaxSize().padding(horizontal = GallerySpacing.Xl),
        horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Xl),
    ) {
        Column(Modifier.width(340.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
            if (showTitle) title() else Spacer(Modifier.height(GallerySpacing.Xl))
            Text(
                stringResource(R.string.updates_local_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (interrupted != null) {
                Spacer(Modifier.height(GallerySpacing.Lg))
                interrupted()
            }
        }
        if (events.isEmpty()) {
            val updatesTitle = stringResource(R.string.updates_title)
            Column(
                Modifier.weight(1f).fillMaxHeight().padding(GallerySpacing.Xl),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                GalleryShapeIllustration(
                    GalleryIcons.Notifications,
                    size = 168.dp,
                    animateEntrance = true,
                    modifier = Modifier.semantics { contentDescription = updatesTitle },
                )
                Spacer(Modifier.height(GallerySpacing.Xl))
                Text(
                    stringResource(R.string.updates_empty),
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.galleryFadeRise(delayMillis = 180),
                )
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxHeight().widthIn(max = GalleryContentWidths.Reading),
                contentPadding = PaddingValues(vertical = GallerySpacing.Xl),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                activityGroupItems(groups, onEventAction)
            }
        }
    }
}

@Composable
private fun UpdatesSinglePane(
    events: List<GalleryActivityEvent>,
    groups: List<Pair<UpdatesGroup, List<GalleryActivityEvent>>>,
    showTitle: Boolean,
    title: @Composable () -> Unit,
    interrupted: (@Composable () -> Unit)?,
    onEventAction: (UpdatesAction) -> Unit,
) {
    val modifier = Modifier
    if (events.isEmpty()) {
        val updatesTitle = stringResource(R.string.updates_title)
        Column(modifier.fillMaxSize().padding(horizontal = if (showTitle) GallerySpacing.Lg else 0.dp)) {
            if (showTitle) title()
            if (interrupted != null) Box(Modifier.padding(horizontal = if (showTitle) 0.dp else GallerySpacing.Lg)) { interrupted() }
            // The whole screen is this state, so it gets real art instead of the small default icon.
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(GallerySpacing.Xxl),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                GalleryShapeIllustration(
                    GalleryIcons.Notifications,
                    size = 168.dp,
                    animateEntrance = true,
                    modifier = Modifier.semantics { contentDescription = updatesTitle },
                )
                Spacer(Modifier.height(GallerySpacing.Xl))
                Text(
                    stringResource(R.string.updates_empty),
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.galleryFadeRise(delayMillis = 180),
                )
                Spacer(Modifier.height(GallerySpacing.Sm))
                Text(
                    stringResource(R.string.updates_local_body),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 480.dp).galleryFadeRise(delayMillis = 260),
                )
            }
        }
        return
    }
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (showTitle) item { title() }
        if (interrupted != null) item { interrupted() }
        item {
            Text(stringResource(R.string.updates_local_body), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
        }
        activityGroupItems(groups, onEventAction)
    }
}

/** Surfaces saves that were interrupted; only composed while some are pending. */
@Composable
private fun InterruptedSavesCard(count: Int, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().testTag("interrupted-saves-card"),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(GalleryIcons.History, contentDescription = null)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.updates_interrupted_saves_title), style = MaterialTheme.typography.titleMedium)
                Text(pluralStringResource(R.plurals.updates_interrupted_saves_body, count, count), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** A header per non-empty day group, then its events; keys are unique across headers and rows. */
private fun LazyListScope.activityGroupItems(
    groups: List<Pair<UpdatesGroup, List<GalleryActivityEvent>>>,
    onEventAction: (UpdatesAction) -> Unit,
) {
    groups.forEach { (group, events) ->
        item(key = "group-${group.name}", contentType = "group-header") {
            Text(
                stringResource(groupTitle(group)),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = GallerySpacing.Sm).semantics { heading() },
            )
        }
        items(events, key = GalleryActivityEvent::id, contentType = { "event" }) { event ->
            ActivityCard(event, onEventAction)
        }
    }
}

private fun groupTitle(group: UpdatesGroup): Int = when (group) {
    UpdatesGroup.Today -> R.string.updates_group_today
    UpdatesGroup.Yesterday -> R.string.updates_group_yesterday
    UpdatesGroup.ThisWeek -> R.string.updates_group_this_week
    UpdatesGroup.Earlier -> R.string.updates_group_earlier
}

private fun actionLabel(action: UpdatesAction): Int = when (action) {
    UpdatesAction.OpenArchive -> R.string.updates_action_archive
    UpdatesAction.OpenTrash -> R.string.updates_action_trash
    UpdatesAction.OpenPhotos -> R.string.updates_action_photos
    UpdatesAction.OpenCleanup -> R.string.updates_action_review
    UpdatesAction.OpenSettings -> R.string.updates_action_settings
}

@Composable
private fun ActivityCard(event: GalleryActivityEvent, onAction: (UpdatesAction) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(activityIcon(event.type), contentDescription = null)
            Column(Modifier.weight(1f)) {
                Text(activityLabel(event), style = MaterialTheme.typography.titleMedium)
                Text(
                    DateUtils.getRelativeTimeSpanString(event.occurredAtMillis).toString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val action = updatesActionFor(event.type)
                TextButton(
                    onClick = { onAction(action) },
                    modifier = Modifier.align(Alignment.End).testTag("updates-action-${action.name}"),
                ) {
                    Text(stringResource(actionLabel(action)), textAlign = TextAlign.End)
                }
            }
        }
    }
}

@Composable
private fun activityLabel(event: GalleryActivityEvent): String = when (event.type) {
    GalleryActivityType.Archived -> pluralStringResource(R.plurals.activity_archived, event.itemCount.toInt(), event.itemCount)
    GalleryActivityType.Unarchived -> pluralStringResource(R.plurals.activity_unarchived, event.itemCount.toInt(), event.itemCount)
    GalleryActivityType.Trashed -> pluralStringResource(R.plurals.activity_trashed, event.itemCount.toInt(), event.itemCount)
    GalleryActivityType.Restored -> pluralStringResource(R.plurals.activity_restored, event.itemCount.toInt(), event.itemCount)
    GalleryActivityType.Deleted -> pluralStringResource(R.plurals.activity_deleted, event.itemCount.toInt(), event.itemCount)
    GalleryActivityType.Exported -> pluralStringResource(R.plurals.activity_exported, event.itemCount.toInt(), event.itemCount)
    GalleryActivityType.Imported -> pluralStringResource(R.plurals.activity_imported, event.itemCount.toInt(), event.itemCount)
    GalleryActivityType.AnalysisCompleted -> stringResource(R.string.activity_analysis_complete)
    GalleryActivityType.AnalysisFailed -> stringResource(R.string.activity_analysis_failed)
}

private fun activityIcon(type: GalleryActivityType) = when (type) {
    GalleryActivityType.Archived -> GalleryIcons.Archive
    GalleryActivityType.Unarchived, GalleryActivityType.Restored -> GalleryIcons.Download
    GalleryActivityType.Trashed, GalleryActivityType.Deleted -> GalleryIcons.Trash
    GalleryActivityType.Exported -> GalleryIcons.Share
    GalleryActivityType.Imported -> GalleryIcons.Plus
    GalleryActivityType.AnalysisCompleted, GalleryActivityType.AnalysisFailed -> GalleryIcons.Analyze
}
