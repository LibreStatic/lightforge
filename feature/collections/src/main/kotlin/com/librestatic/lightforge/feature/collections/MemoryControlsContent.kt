package com.librestatic.lightforge.feature.collections

import com.librestatic.lightforge.core.designsystem.BrokenMediaPlate
import com.librestatic.lightforge.core.designsystem.MediaTilePicture
import java.time.format.FormatStyle
import java.time.format.DateTimeFormatter
import java.time.ZoneId
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.shape.CircleShape
import com.librestatic.lightforge.core.designsystem.GalleryInlineEmpty
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.librestatic.lightforge.core.data.*
import com.librestatic.lightforge.core.database.*
import com.librestatic.lightforge.core.designsystem.GalleryLoadErrorRow
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.*
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import com.librestatic.lightforge.core.designsystem.GalleryIndeterminateProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryProgressSlot
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar

private enum class MemoryControlPage {
    Home,
    Dates,
    People,
    ReviewDate,
    ReviewPerson,
}

/**
 * These rules affect Memories only. Originals, albums and local analysis settings are untouched.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun MemoryControlsContent(
    repository: MemoryExclusionRepository,
    peopleRepository: GallerySmartAlbumRepository,
    thumbnailLoader: ThumbnailLoader?,
    onBack: () -> Unit,
    onAnalysis: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var page by rememberSaveable { mutableStateOf(MemoryControlPage.Home) }
    var draft by
        rememberSaveable(stateSaver = MemoryControlsDraft.Saver) {
            mutableStateOf(MemoryControlsDraft())
        }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    // What "Allow again" on the list is about: the rule, and whether it hides a person.
    var allowing by rememberSaveable { mutableStateOf<String?>(null) }
    var allowingPerson by rememberSaveable { mutableStateOf(false) }
    var personId by rememberSaveable { mutableStateOf<String?>(null) }
    var personVersion by rememberSaveable { mutableStateOf<String?>(null) }
    // Only an exact immutable receipt from a newly created rule can be undone.
    var undoId by rememberSaveable { mutableStateOf<String?>(null) }
    var undoPerson by rememberSaveable { mutableStateOf(false) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    var discard by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    var notice by remember { mutableStateOf<Int?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val listState = remember(page) { LazyListState() }
    val dates =
        memoryValue(remember(repository) { repository.dates() }, retry) {
            error = R.string.memory_controls_error
        }
    val people =
        memoryValue(remember(repository) { repository.people() }, retry) {
            error = R.string.memory_controls_error
        }
    val loaded = dates.loaded && people.loaded
    val count = dates.value.orEmpty().size + people.value.orEmpty().size
    val date = dates.value?.firstOrNull { it.ruleId == selected }
    val person = people.value?.firstOrNull { it.ruleId == selected }
    val atLimit = count >= MemoryExclusionRepository.MaximumRules
    fun home() {
        page = MemoryControlPage.Home
        allowing = null
        selected = null
        confirming = false
        personId = null
        personVersion = null
    }
    fun back() {
        if (busy) return
        if (page == MemoryControlPage.Home) onBack()
        else if (
            page == MemoryControlPage.Dates && (draft.start.isNotEmpty() || draft.end.isNotEmpty())
        )
            discard = true
        else home()
    }
    fun mutate(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        notice = null
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: MemoryRuleLimitReached) {
                error = R.string.memory_controls_limit
            } catch (_: MemoryPersonUnavailable) {
                error = R.string.memory_controls_person_changed
            } catch (_: Exception) {
                error = R.string.memory_controls_error
            } finally {
                busy = false
            }
        }
    }
    BackHandler { back() }
    if (discard)
        MemoryControlConfirm(
            R.string.memory_controls_discard,
            stringResource(R.string.memory_controls_discard_body),
            { discard = false },
        ) {
            discard = false
            draft = MemoryControlsDraft()
            home()
        }
    allowing?.let { id ->
        val summary = if (allowingPerson) people.value?.firstOrNull { it.ruleId == id }?.let { it.displayName ?: stringResource(R.string.memory_controls_unnamed) }
            else dates.value?.firstOrNull { it.ruleId == id }?.let { dateSummary(it) }
        MemoryControlConfirm(
            R.string.memories_hide_allow,
            listOfNotNull(summary, stringResource(R.string.memory_controls_include_body)).joinToString("\n\n"),
            { allowing = null },
        ) {
            val person = allowingPerson
            allowing = null
            mutate {
                val removed = if (person) repository.removePerson(id) else repository.removeDate(id)
                notice = if (removed) R.string.memory_controls_included else R.string.memory_controls_gone
                if (undoId == id) undoId = null
            }
        }
    }
    if (confirming) {
        val removing =
            page == MemoryControlPage.ReviewDate || page == MemoryControlPage.ReviewPerson
        val summary =
            when (page) {
                MemoryControlPage.Dates -> "${draft.start} – ${draft.end}\n${draft.zone}"
                MemoryControlPage.People ->
                    personId
                        ?.let { id ->
                            val identity =
                                memoryValue(
                                    remember(peopleRepository, id, personVersion) {
                                        peopleRepository.person(id, personVersion.orEmpty())
                                    },
                                    retry,
                                ) {
                                    error = R.string.memory_controls_error
                                }
                            identity.value?.displayName
                                ?: stringResource(R.string.memory_controls_unnamed)
                        }
                        .orEmpty()
                MemoryControlPage.ReviewDate -> date?.let { dateSummary(it) }.orEmpty()
                MemoryControlPage.ReviewPerson ->
                    person?.displayName ?: stringResource(R.string.memory_controls_unnamed)
                else -> ""
            }
        MemoryControlConfirm(
            if (removing) R.string.memory_controls_include else R.string.memory_controls_hide,
            summary +
                "\n\n" +
                stringResource(
                    if (removing) R.string.memory_controls_include_body
                    else R.string.memory_controls_confirm_body
                ),
            { confirming = false },
        ) {
            confirming = false
            mutate {
                when (page) {
                    MemoryControlPage.Dates -> {
                        val range = draft.range() ?: return@mutate
                        val receipt = repository.addDate(range)
                        undoId = if (receipt.created) receipt.rule.ruleId else null
                        undoPerson = false
                        notice =
                            if (receipt.created) R.string.memory_controls_added
                            else R.string.memory_controls_duplicate
                        draft = MemoryControlsDraft()
                        home()
                    }
                    MemoryControlPage.People -> {
                        val id = personId ?: return@mutate
                        val version = personVersion ?: return@mutate
                        val receipt = repository.addPerson(id, version)
                        undoId = if (receipt.created) receipt.rule.ruleId else null
                        undoPerson = true
                        notice =
                            if (receipt.created) R.string.memory_controls_added
                            else R.string.memory_controls_duplicate
                        home()
                    }
                    MemoryControlPage.ReviewDate,
                    MemoryControlPage.ReviewPerson -> {
                        val id = selected ?: return@mutate
                        val removed =
                            if (page == MemoryControlPage.ReviewPerson) repository.removePerson(id)
                            else repository.removeDate(id)
                        notice =
                            if (removed) R.string.memory_controls_included
                            else R.string.memory_controls_gone
                        if (undoId == id) undoId = null
                        home()
                    }
                    else -> Unit
                }
            }
        }
    }
    Scaffold(
        modifier =
            modifier.testTag("memory-controls-screen").semantics { testTagsAsResourceId = true },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            GalleryTopAppBar(
                title =
                    stringResource(
                        when (page) {
                            MemoryControlPage.Dates -> R.string.memory_controls_add_dates
                            MemoryControlPage.People -> R.string.memory_controls_add_person
                            MemoryControlPage.ReviewDate,
                            MemoryControlPage.ReviewPerson -> R.string.memory_controls_review
                            else -> R.string.memory_controls_title
                        }
                    ),
                onBack = { back() },
                backEnabled = !busy,
                backModifier = Modifier.testTag("memory-controls-back"),
                navigationContentDescription = stringResource(R.string.memory_controls_back),
            )
        },
    ) { padding ->
        Box(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                Modifier.widthIn(max = 800.dp).fillMaxSize().testTag("memory-controls-list"),
                state = listState,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (busy || !loaded)
                    item {
                        GalleryIndeterminateProgressIndicator(
                            Modifier.fillMaxWidth().testTag("memory-controls-loading")
                        )
                    }
                error?.let { message ->
                    item {
                        MemoryControlPanel(error = true) {
                            Text(stringResource(message), Modifier.testTag("memory-controls-error"))
                            TextButton(
                                {
                                    error = null
                                    retry++
                                },
                                enabled = !busy,
                                colors =
                                    ButtonDefaults.textButtonColors(
                                        contentColor = LocalContentColor.current
                                    ),
                            ) {
                                Text(stringResource(R.string.memory_controls_retry))
                            }
                        }
                    }
                }
                notice?.let { message ->
                    item {
                        MemoryControlPanel {
                            Text(
                                stringResource(message),
                                Modifier.testTag("memory-controls-notice"),
                            )
                            if (undoId != null)
                                TextButton(
                                    {
                                        val id = undoId ?: return@TextButton
                                        val isPerson = undoPerson
                                        mutate {
                                            val removed =
                                                if (isPerson) repository.removePerson(id)
                                                else repository.removeDate(id)
                                            undoId = null
                                            notice =
                                                if (removed) R.string.memory_controls_included
                                                else R.string.memory_controls_gone
                                        }
                                    },
                                    enabled = !busy,
                                    modifier = Modifier.testTag("memory-controls-undo"),
                                    colors =
                                        ButtonDefaults.textButtonColors(
                                            contentColor = LocalContentColor.current
                                        ),
                                ) {
                                    Text(stringResource(R.string.memory_controls_undo))
                                }
                        }
                    }
                }
                // Keep the receipt actionable after process/saved-state restoration even without a
                // transient notice.
                if (notice == null && undoId != null)
                    item {
                        TextButton(
                            {
                                val id = undoId ?: return@TextButton
                                val isPerson = undoPerson
                                mutate {
                                    val removed =
                                        if (isPerson) repository.removePerson(id)
                                        else repository.removeDate(id)
                                    undoId = null
                                    notice =
                                        if (removed) R.string.memory_controls_included
                                        else R.string.memory_controls_gone
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.testTag("memory-controls-undo"),
                            colors =
                                ButtonDefaults.textButtonColors(
                                    contentColor = LocalContentColor.current
                                ),
                        ) {
                            Text(stringResource(R.string.memory_controls_undo))
                        }
                    }
                when (page) {
                    MemoryControlPage.Home -> {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(stringResource(R.string.memories_hide_intro), style = MaterialTheme.typography.bodyLarge)
                                Text(stringResource(R.string.memories_hide_originals), style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (atLimit) item { Text(stringResource(R.string.memory_controls_limit), Modifier.testTag("memory-controls-limit")) }
                        item("dates") {
                            MemoryControlHeader(stringResource(R.string.memory_controls_dates), stringResource(R.string.memories_hide_add_date),
                                loaded && !busy && !atLimit, "memory-controls-add-dates") {
                                draft = MemoryControlsDraft()
                                page = MemoryControlPage.Dates
                                notice = null
                            }
                        }
                        if (loaded && dates.value.orEmpty().isEmpty()) item("no-dates") {
                            MemoryControlNone(stringResource(R.string.memories_hide_no_dates), "memory-controls-no-dates")
                        }
                        items(dates.value.orEmpty(), key = { "date-${it.ruleId}" }) { row ->
                            MemoryControlRule(
                                GalleryIcons.CalendarMonth, dateLabel(row), dateKind(row),
                                "memory-controls-date-${row.ruleId}", "memory-controls-allow-${row.ruleId}", !busy,
                                onAllow = { allowingPerson = false; allowing = row.ruleId; notice = null },
                            ) {
                                selected = row.ruleId
                                page = MemoryControlPage.ReviewDate
                                notice = null
                            }
                        }
                        item("people") {
                            MemoryControlHeader(stringResource(R.string.memory_controls_people), stringResource(R.string.memories_hide_add_person),
                                loaded && !busy && !atLimit, "memory-controls-add-person") {
                                page = MemoryControlPage.People
                                notice = null
                            }
                        }
                        if (loaded && people.value.orEmpty().isEmpty()) item("no-people") {
                            MemoryControlNone(stringResource(R.string.memories_hide_no_people), "memory-controls-no-hidden-people")
                        }
                        items(people.value.orEmpty(), key = { "person-${it.ruleId}" }) { row ->
                            MemoryControlRule(
                                GalleryIcons.User, row.displayName ?: stringResource(R.string.memory_controls_unnamed),
                                stringResource(R.string.memories_hide_person),
                                "memory-controls-person-${row.ruleId}", "memory-controls-allow-${row.ruleId}", !busy,
                                onAllow = { allowingPerson = true; allowing = row.ruleId; notice = null },
                            ) {
                                selected = row.ruleId
                                page = MemoryControlPage.ReviewPerson
                                notice = null
                            }
                        }
                        item("local") {
                            Surface(color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                shape = MaterialTheme.shapes.large, modifier = Modifier.padding(top = 8.dp)) {
                                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    Icon(GalleryIcons.Lock, contentDescription = null)
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(stringResource(R.string.memories_hide_local), style = MaterialTheme.typography.titleSmall)
                                        Text(stringResource(R.string.memories_hide_local_body), style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                    }
                    MemoryControlPage.Dates -> {
                        item { Text(stringResource(R.string.memory_controls_date_hint)) }
                        item {
                            OutlinedTextField(
                                draft.start,
                                { value -> draft = draft.copy(start = value.take(10)) },
                                label = { Text(stringResource(R.string.memory_controls_start)) },
                                singleLine = true,
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth().testTag("memory-controls-start"),
                            )
                        }
                        item {
                            OutlinedTextField(
                                draft.end,
                                { value -> draft = draft.copy(end = value.take(10)) },
                                label = { Text(stringResource(R.string.memory_controls_end)) },
                                singleLine = true,
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth().testTag("memory-controls-end"),
                            )
                        }
                        item {
                            OutlinedTextField(
                                draft.zone,
                                { value -> draft = draft.copy(zone = value.take(100)) },
                                label = { Text(stringResource(R.string.memory_controls_zone)) },
                                supportingText = {
                                    Text(stringResource(R.string.memory_controls_zone_hint))
                                },
                                singleLine = true,
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth().testTag("memory-controls-zone"),
                            )
                        }
                        if (
                            draft.range() == null &&
                                (draft.start.isNotEmpty() || draft.end.isNotEmpty())
                        )
                            item {
                                Text(
                                    stringResource(R.string.memory_controls_invalid),
                                    Modifier.testTag("memory-controls-invalid"),
                                )
                            }
                        item {
                            Button(
                                { confirming = true },
                                enabled = loaded && !busy && draft.range() != null,
                                modifier = Modifier.fillMaxWidth().testTag("memory-controls-save"),
                            ) {
                                Text(stringResource(R.string.memory_controls_review))
                            }
                        }
                    }
                    MemoryControlPage.People ->
                        item {
                            MemoryControlPeople(
                                peopleRepository,
                                thumbnailLoader,
                                !busy,
                                onAnalysis,
                            ) { option ->
                                personId = option.clusterId
                                personVersion = option.algorithmVersion
                                confirming = true
                            }
                        }
                    MemoryControlPage.ReviewDate -> {
                        if (loaded && date == null)
                            item { Text(stringResource(R.string.memory_controls_gone)) }
                        date?.let { row ->
                            item {
                                MemoryControlPanel {
                                    Text(dateSummary(row))
                                    Text(stringResource(R.string.memory_controls_date_review))
                                }
                            }
                            item { Text(stringResource(R.string.memory_controls_scope)) }
                            item {
                                OutlinedButton(
                                    { confirming = true },
                                    enabled = !busy,
                                    modifier =
                                        Modifier.fillMaxWidth().testTag("memory-controls-include"),
                                ) {
                                    Text(stringResource(R.string.memory_controls_include))
                                }
                            }
                        }
                    }
                    MemoryControlPage.ReviewPerson -> {
                        if (loaded && person == null)
                            item { Text(stringResource(R.string.memory_controls_gone)) }
                        person?.let { row ->
                            item {
                                MemoryControlPersonReview(
                                    row,
                                    repository,
                                    peopleRepository,
                                    retry,
                                ) {
                                    error = R.string.memory_controls_error
                                }
                            }
                            item { Text(stringResource(R.string.memory_controls_scope)) }
                            item {
                                OutlinedButton(
                                    { confirming = true },
                                    enabled = !busy,
                                    modifier =
                                        Modifier.fillMaxWidth().testTag("memory-controls-include"),
                                ) {
                                    Text(stringResource(R.string.memory_controls_include))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun dateSummary(row: MemoryDateExclusionEntity) = dateLabel(row) + "\n" + row.zoneId

/** One day, or the first and the last, as the phone writes dates. */
private fun dateLabel(row: MemoryDateExclusionEntity): String {
    val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    val start = LocalDate.ofEpochDay(row.startDay).format(format)
    val end = LocalDate.ofEpochDay(row.endDay).format(format)
    return if (start == end) start else "$start – $end"
}

/** The time zone only matters, and is only named, when it is not the one of the phone. */
@Composable
private fun dateKind(row: MemoryDateExclusionEntity): String {
    val kind = stringResource(R.string.memories_hide_date)
    return if (row.zoneId == ZoneId.systemDefault().id) kind else "$kind · ${row.zoneId}"
}

@Composable
private fun MemoryControlPanel(
    error: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        color =
            if (error) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.secondaryContainer,
        contentColor =
            if (error) MaterialTheme.colorScheme.onErrorContainer
            else MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

@Composable
private fun MemoryControlHeader(title: String, action: String, enabled: Boolean, tag: String, onAdd: () -> Unit) {
    FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.padding(end = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        FilledTonalButton(onAdd, enabled = enabled, contentPadding = ButtonDefaults.ButtonWithIconContentPadding, modifier = Modifier.testTag(tag)) {
            Icon(GalleryIcons.Plus, contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(action)
        }
    }
}

@Composable
private fun MemoryControlNone(text: String, tag: String) =
    Text(text, Modifier.testTag(tag), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Something hidden: the card opens its details, and the button stops hiding it. */
@Composable
private fun MemoryControlRule(
    icon: ImageVector,
    label: String,
    kind: String,
    tag: String,
    allowTag: String,
    enabled: Boolean,
    onAllow: () -> Unit,
    onClick: () -> Unit,
) {
    Card(onClick, enabled = enabled, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().testTag(tag),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface)) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
                Icon(icon, contentDescription = null, Modifier.padding(12.dp).size(24.dp))
            }
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(label, style = MaterialTheme.typography.titleMedium)
                    Text(kind, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onAllow, enabled = enabled, modifier = Modifier.testTag(allowTag)) { Text(stringResource(R.string.memories_hide_allow)) }
            }
        }
    }
}

private data class MemoryLoaded<T>(val loaded: Boolean = false, val value: T? = null)

@Composable
private fun <T> memoryValue(flow: Flow<T>, retry: Int, onError: () -> Unit): MemoryLoaded<T> {
    val report by rememberUpdatedState(onError)
    return produceState(MemoryLoaded<T>(), flow, retry) {
            value = MemoryLoaded()
            try {
                flow.collect { value = MemoryLoaded(true, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                report()
            }
        }
        .value
}

@Composable
private fun MemoryControlPersonReview(
    row: MemoryPersonExclusionEntity,
    repository: MemoryExclusionRepository,
    peopleRepository: GallerySmartAlbumRepository,
    retry: Int,
    onError: () -> Unit,
) {
    val person =
        memoryValue(
            remember(peopleRepository, row.ruleId) {
                peopleRepository.person(row.clusterId, row.algorithmVersion)
            },
            retry,
            onError,
        )
    val known =
        memoryValue(
            remember(repository, row.ruleId) { repository.knownSourceCount(row.ruleId) },
            retry,
            onError,
        )
    MemoryControlPanel {
        Text(
            person.value?.displayName
                ?: row.displayName
                ?: stringResource(R.string.memory_controls_unnamed),
            style = MaterialTheme.typography.titleLarge,
        )
        GalleryProgressSlot(!person.loaded || !known.loaded)
        if (person.loaded && person.value == null)
            Text(
                stringResource(R.string.memory_controls_missing),
                Modifier.testTag("memory-controls-missing-person"),
            )
        known.value?.let {
            Text(
                stringResource(R.string.memory_controls_known, it),
                Modifier.testTag("memory-controls-known"),
            )
        }
        Text(
            stringResource(R.string.memory_controls_analysis_hint),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun MemoryControlPeople(
    repository: GallerySmartAlbumRepository,
    loader: ThumbnailLoader?,
    enabled: Boolean,
    onAnalysis: () -> Unit,
    onSelect: (SmartAlbumPersonOption) -> Unit,
) {
    val people = remember(repository) { repository.people() }.collectAsLazyPagingItems()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.memory_controls_analysis_hint))
        OutlinedButton(
            onAnalysis,
            enabled = enabled,
            modifier = Modifier.testTag("memory-controls-analysis"),
        ) {
            Text(stringResource(R.string.memory_controls_analysis))
        }
        when (people.loadState.refresh) {
            is LoadState.Loading -> if (people.itemCount == 0) GalleryIndeterminateProgressIndicator(Modifier.fillMaxWidth())
            is LoadState.Error -> {
                Text(stringResource(R.string.memory_controls_error))
                TextButton({ people.retry() }) {
                    Text(stringResource(R.string.memory_controls_retry))
                }
            }
            else ->
                if (people.itemCount == 0)
                    GalleryInlineEmpty(
                        stringResource(R.string.memory_controls_no_people),
                        modifier = Modifier.testTag("memory-controls-no-people"),
                        icon = GalleryIcons.User,
                    )
        }
        // Independent bounded viewport avoids composing an entire local people library.
        LazyColumn(
            Modifier.fillMaxWidth()
                .heightIn(min = 120.dp, max = 480.dp)
                .testTag("memory-controls-people-list"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(
                people.itemCount,
                key =
                    people.itemKey {
                        "${it.clusterId.length}:${it.clusterId}${it.algorithmVersion}"
                    },
            ) { index ->
                people[index]?.let { person ->
                    val cover =
                        memoryValue(
                            remember(repository, person.clusterId, person.algorithmVersion) {
                                repository.personCover(person.clusterId, person.algorithmVersion)
                            },
                            0,
                        ) {}
                    OutlinedCard(
                        { onSelect(person) },
                        enabled = enabled,
                        modifier =
                            Modifier.fillMaxWidth()
                                .testTag("memory-controls-pick-${person.clusterId}"),
                    ) {
                        Row(
                            Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MemoryControlImage(cover.value, loader)
                            Text(
                                person.displayName
                                    ?: stringResource(R.string.memory_controls_unnamed),
                                Modifier.weight(1f).padding(start = 16.dp),
                            )
                        }
                    }
                }
            }
            if (people.loadState.append is LoadState.Loading)
                item { GalleryIndeterminateProgressIndicator(Modifier.fillMaxWidth()) }
            if (people.loadState.append is LoadState.Error)
                item { GalleryLoadErrorRow({ people.retry() }) }
        }
    }
}

@Composable
private fun MemoryControlImage(photo: MediaItemEntity?, loader: ThumbnailLoader?) {
    val request =
        remember(photo?.volumeName, photo?.mediaStoreId, photo?.generationModified) {
            photo?.let {
                ThumbnailRequest(
                    MediaKey(it.volumeName, it.mediaStoreId),
                    it.generationModified,
                    256,
                    256,
                )
            }
        }
    key(request, loader) {
        val picture by
            produceState(MediaTilePicture(null), request, loader) {
                try {
                    value = MediaTilePicture(request?.let { loader?.load(it) })
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    value = MediaTilePicture(null, failed = true)
                }
            }
        Surface(
            Modifier.size(64.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            shape = MaterialTheme.shapes.medium,
        ) {
            Box(contentAlignment = Alignment.Center) {
                picture.bitmap?.let {
                    Image(
                        it.asImageBitmap(),
                        null,
                        Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } ?: if (picture.failed) BrokenMediaPlate(isVideo = false) else Icon(GalleryIcons.Image, null)
            }
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun MemoryControlConfirm(
    title: Int,
    body: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        onDismissRequest = onCancel,
        title = { Text(stringResource(title)) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onConfirm, modifier = Modifier.testTag("memory-controls-confirm")) {
                Text(stringResource(title))
            }
        },
        dismissButton = {
            TextButton(onCancel, modifier = Modifier.testTag("memory-controls-cancel")) {
                Text(stringResource(R.string.memory_controls_cancel))
            }
        },
    )
}
