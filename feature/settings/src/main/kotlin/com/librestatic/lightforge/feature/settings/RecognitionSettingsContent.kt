package com.librestatic.lightforge.feature.settings

import com.librestatic.lightforge.core.model.folders.FolderNode
import com.librestatic.lightforge.core.model.folders.buildFolderForest
import com.librestatic.lightforge.core.model.folders.find
import android.app.LocaleManager
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import android.os.Build
import android.os.LocaleList
import androidx.biometric.BiometricManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.testTagsAsResourceId

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Language
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.foundation.border
import androidx.compose.ui.platform.testTag
import androidx.annotation.StringRes
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import androidx.compose.ui.state.ToggleableState
import com.librestatic.lightforge.core.preferences.AppearanceSettings
import com.librestatic.lightforge.core.preferences.AutoGridColumns
import com.librestatic.lightforge.core.preferences.GridSpacing
import com.librestatic.lightforge.core.preferences.withColumnsPerScreen
import com.librestatic.lightforge.core.preferences.withColumnsOn
import com.librestatic.lightforge.core.preferences.columnsOn
import com.librestatic.lightforge.core.preferences.ThumbnailSettings
import com.librestatic.lightforge.core.designsystem.LocalGridScreen
import android.content.pm.PackageManager
import com.librestatic.lightforge.core.preferences.MaxGridColumns
import com.librestatic.lightforge.core.preferences.MinGridColumns
import com.librestatic.lightforge.core.preferences.DismissibleWarning
import com.librestatic.lightforge.core.preferences.StartScreen
import com.librestatic.lightforge.core.preferences.GallerySettings
import com.librestatic.lightforge.core.preferences.TrackLanguages
import com.librestatic.lightforge.core.preferences.FolderSelectionMode
import com.librestatic.lightforge.core.preferences.FolderSelectionPolicy
import com.librestatic.lightforge.core.preferences.FolderSelectionTarget
import com.librestatic.lightforge.core.preferences.LibraryFilter
import com.librestatic.lightforge.core.preferences.LibraryGrouping
import com.librestatic.lightforge.core.preferences.LibrarySort
import com.librestatic.lightforge.core.preferences.withSort
import com.librestatic.lightforge.core.preferences.ThemeMode
import com.librestatic.lightforge.core.preferences.ThemePalette
import com.librestatic.lightforge.core.preferences.FrameInterpolationEngine
import com.librestatic.lightforge.core.preferences.GestureSettings
import com.librestatic.lightforge.core.preferences.SlowMotionDragMode
import com.librestatic.lightforge.core.preferences.VideoDoubleTapAction
import com.librestatic.lightforge.core.preferences.VideoHoldAction
import com.librestatic.lightforge.core.preferences.VideoScrubbingMode
import java.text.NumberFormat
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryShapeIllustration
import com.librestatic.lightforge.core.designsystem.GalleryWindowClass
import com.librestatic.lightforge.core.designsystem.GalleryAdaptiveLayoutInfo
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.designsystem.GalleryExpressiveButton
import com.librestatic.lightforge.core.designsystem.GalleryIndeterminateProgressIndicator
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import com.librestatic.lightforge.core.designsystem.GalleryPaneMetrics
import com.librestatic.lightforge.core.designsystem.ReadableContentMaxWidth
import com.librestatic.lightforge.core.designsystem.galleryBottomContentPadding
import com.librestatic.lightforge.core.designsystem.galleryMasterPaneWidth

data class GalleryFolderOption(
    val volumeName: String,
    val bucketId: Long,
    val relativePath: String?,
    val displayName: String,
    val itemCount: Long,
)

enum class AnalysisStatus { Ready, Running, Paused, Complete }

data class FaceAnalysisUiState(
    val consentGranted: Boolean = false,
    val paused: Boolean = false,
    val completedItems: Long = 0,
    val status: AnalysisStatus? = null,
    /** Distinct photos analyzed of those eligible; null until the first count arrives. */
    val progress: com.librestatic.lightforge.core.model.AnalysisProgress? = null,
)

enum class SemanticModelCompatibilityUi { Recommended, Supported, Unsupported }

data class SemanticModelSettingsItemUi(
    val id: String,
    val name: String,
    val version: String,
    val sizeBytes: Long,
    val quality: String,
    val languages: String,
    val compatibility: SemanticModelCompatibilityUi,
    val installed: Boolean,
    val active: Boolean,
    val downloading: Boolean,
    val downloadedBytes: Long = 0,
    val waiting: ModelDownloadWaitUi? = null,
    val error: String? = null,
)

/** Why a queued model download is paused. */
enum class ModelDownloadWaitUi { Network, WiFi, Battery }

@Composable
fun modelDownloadWaitText(wait: ModelDownloadWaitUi): String = stringResource(
    when (wait) {
        ModelDownloadWaitUi.Network -> R.string.model_download_waiting_network
        ModelDownloadWaitUi.WiFi -> R.string.model_download_waiting_wifi
        ModelDownloadWaitUi.Battery -> R.string.model_download_waiting_battery
    },
)

data class SemanticModelSettingsUiState(
    val enabled: Boolean = false,
    val automaticSelection: Boolean = true,
    val activeModelId: String? = null,
    val buildingModelId: String? = null,
    val indexError: String? = null,
    val models: List<SemanticModelSettingsItemUi> = emptyList(),
)

/** Nested settings destinations. [Root] lists categories; every other value is a detail page. */
internal enum class SettingsPage { Root, Library, LibraryFolders, Playback, Gestures, Thumbnails, Appearance, NavigationPanel, Operations, Security, Backup, AiAnalysis, Warnings, StorageAccess }

/** How many cards above Photos were hidden one by one; the row that brings them back shows only while there are some. */
data class HiddenMemoryCardsRow(val count: Int, val onShowAgain: () -> Unit)

/** The QR codes analysis switch and its state; the row is omitted where the host passes none. */
data class QrCodeSwitch(val enabled: Boolean, val onChange: (Boolean) -> Unit)

@Composable
fun RecognitionSettingsContent(
    state: FaceAnalysisUiState,
    onEnable: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onAnalyzeAll: () -> Unit,
    onDelete: () -> Unit,
    petCollectionsEnabled: Boolean,
    petAnalysisState: FaceAnalysisUiState = FaceAnalysisUiState(),
    onPetCollectionsEnabledChange: (Boolean) -> Unit,
    onHideDogResults: () -> Unit,
    onHideCatResults: () -> Unit,
    onRestorePetResults: () -> Unit,
    settings: GallerySettings = GallerySettings(),
    hiddenMemoryCards: HiddenMemoryCardsRow? = null,
    dspAvailable: Boolean = false,
    folderOptions: List<GalleryFolderOption> = emptyList(),
    onSettingsChange: ((GallerySettings) -> GallerySettings) -> Unit = {},
    onExportSettings: () -> Unit = {},
    onLocalBackup: (() -> Unit)? = null,
    onRemoteBackup: (() -> Unit)? = null,
    onRemoteAlbums: (() -> Unit)? = null,
    onLocalSharing: (() -> Unit)? = null,
    onPetIdentity: (() -> Unit)? = null,
    petIdentity: PetIdentitySettingsUi = PetIdentitySettingsUi(),
    onOwnSync: (() -> Unit)? = null,
    onOfflinePlaces: (() -> Unit)? = null,
    onImportSettings: () -> Unit = {},
    onResetSettings: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    onBack: () -> Unit = {},
    peopleAnalysisEnabled: Boolean = state.consentGranted,
    contentAnalysisEnabled: Boolean = petAnalysisState.consentGranted,
    localAnalysisEnabled: Boolean = peopleAnalysisEnabled && contentAnalysisEnabled && petCollectionsEnabled,
    onAllAnalysisEnabledChange: (Boolean) -> Unit = {},
    onPeopleAnalysisEnabledChange: (Boolean) -> Unit = {},
    onContentAnalysisEnabledChange: (Boolean) -> Unit = {},
    cleanupAnalysisEnabled: Boolean = false,
    onCleanupAnalysisEnabledChange: (Boolean) -> Unit = {},
    qrCodeSwitch: QrCodeSwitch? = null,
    semanticModels: SemanticModelSettingsUiState = SemanticModelSettingsUiState(),
    onSemanticEnabledChange: (Boolean) -> Unit = {},
    onSemanticDownload: (String) -> Unit = {},
    onSemanticCancelDownload: (String) -> Unit = {},
    onSemanticActivate: (String, Boolean) -> Unit = { _, _ -> },
    onSemanticDelete: (String) -> Unit = {},
    onSemanticDeleteAll: () -> Unit = {},
    onSemanticAutomaticSelection: () -> Unit = {},
    /** State and actions of the "Storage access" page; null (or no content) hides the page. */
    storageAccess: StorageAccessSettings? = null,
    /** Opens the "Storage access" page once (a deep link from the folder explorer); [onStorageAccessOpened] clears the request. */
    openStorageAccess: Boolean = false,
    onStorageAccessOpened: () -> Unit = {},
    showHeader: Boolean = true,
    adaptiveInfo: GalleryAdaptiveLayoutInfo? = null,
    /** Opens on the viewer gestures page instead of the list; for previews and tests. */
    startOnGestures: Boolean = false,
    startOnAiAnalysis: Boolean = false,
    openAnalysis: Boolean = false,
    onAnalysisOpened: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    // The master grows from 300 to 360 dp out of the detail's spare room; below 660 dp of content
    // the two panes do not fit and settings shows one page at a time.
    val masterWidth = adaptiveInfo?.let { galleryMasterPaneWidth(it.contentWidth) }
    val twoPane = adaptiveInfo != null && adaptiveInfo.windowClass != GalleryWindowClass.Compact && masterWidth != null
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable { mutableStateOf(if (startOnGestures) SettingsPage.Gestures else if (startOnAiAnalysis) SettingsPage.AiAnalysis else SettingsPage.Root) }
    LaunchedEffect(openAnalysis) {
        if (openAnalysis) {
            page = SettingsPage.AiAnalysis
            onAnalysisOpened()
        }
    }
    LaunchedEffect(openStorageAccess, storageAccess != null) {
        if (openStorageAccess && storageAccess != null) {
            page = SettingsPage.StorageAccess
            onStorageAccessOpened()
        }
    }
    var query by rememberSaveable { mutableStateOf("") }
    // Label of the row a search result opened a page for.
    var searchTarget by remember { mutableStateOf<String?>(null) }
    val resources = LocalResources.current
    // A page opened from the results covers them; going back returns to the search.
    val searching = page == SettingsPage.Root && query.isNotBlank()
    val unavailable = unavailableStorageSettings(storageAccess?.state) +
        unavailableGridSettings(hasSeveralGridScreens(settings.thumbnails), settings.thumbnails.gridColumnsPerScreen) + buildSet {
        if (!settings.navigationPanel.dimWhenIdle) add(R.string.navigation_panel_idle_after)
        if (storageAccess?.state?.advancedSupported != true || !settings.security.appLockEnabled) add(R.string.settings_protect_hidden_items)
        if (onLocalSharing == null) add(R.string.local_sharing_entry)
        if (onOwnSync == null) add(R.string.own_sync_entry)
        if (onOfflinePlaces == null) add(R.string.offline_places_entry)
        if (onRemoteBackup == null) add(R.string.remote_backup_entry)
        if (onRemoteAlbums == null) add(R.string.remote_albums_entry)
        if (onLocalBackup == null) add(R.string.local_backup_title)
        if (qrCodeSwitch == null) add(R.string.local_analysis_qr)
        if (!peopleAnalysisEnabled) addAll(listOf(R.string.face_analysis_all, R.string.face_analysis_delete))
        if (!petCollectionsEnabled) addAll(listOf(R.string.pet_hide_dog, R.string.pet_hide_cat, R.string.pet_restore))
        if (!petCollectionsEnabled || onPetIdentity == null) add(R.string.pet_identity_entry)
    }
    val matches = rememberSettingsMatches(if (searching) query else "", unavailable)
    var folderVolume by rememberSaveable { mutableStateOf<String?>(null) }
    var folderPath by rememberSaveable { mutableStateOf<String?>(null) }

    fun leaveFolderLevel() {
        val current = folderPath
        if (current == null) {
            page = SettingsPage.Library
        } else {
            val segments = current.trimEnd('/').split('/')
            if (segments.size == 1) {
                folderVolume = null
                folderPath = null
            } else {
                folderPath = segments.dropLast(1).joinToString(separator = "/", postfix = "/")
            }
        }
    }

    // Two panes always show a category, so Root falls back to the first one.
    val visiblePage = if (twoPane && page == SettingsPage.Root && !searching) SettingsPage.Library else page

    BackHandler {
        when {
            visiblePage == SettingsPage.LibraryFolders -> leaveFolderLevel()
            page != SettingsPage.Root && (!twoPane || query.isNotBlank()) -> page = SettingsPage.Root
            query.isNotEmpty() -> query = ""
            else -> onBack()
        }
    }

    val detail: @Composable (SettingsPage) -> Unit = { shownPage ->
        // Root is only reachable in single-pane mode, where it is rendered by the caller.
        when (shownPage) {
            SettingsPage.Root -> Unit
            SettingsPage.Library -> SettingsSubPage(embedded = twoPane, illustration = GalleryIcons.Collections, title = stringResource(R.string.settings_library), onBack = { page = SettingsPage.Root }) {
                LibrarySection(settings, folderOptions, onSettingsChange) {
                    folderVolume = null
                    folderPath = null
                    page = SettingsPage.LibraryFolders
                }
                AudioSection(settings.audio, { change -> onSettingsChange { it.copy(audio = change(it.audio)) } })
            }
            SettingsPage.LibraryFolders -> FolderSelectionPage(
                settings = settings,
                folderOptions = folderOptions,
                currentVolume = folderVolume,
                currentPath = folderPath,
                onOpenFolder = { volume, path -> folderVolume = volume; folderPath = path },
                onBack = ::leaveFolderLevel,
                onSettingsChange = onSettingsChange,
            )
            SettingsPage.Playback -> SettingsSubPage(embedded = twoPane, illustration = GalleryIcons.Play, title = stringResource(R.string.settings_playback), onBack = { page = SettingsPage.Root }) {
                PlaybackSection(settings, onSettingsChange, dspAvailable)
            }
            SettingsPage.Gestures -> SettingsSubPage(embedded = twoPane, illustration = GalleryIcons.Tune, title = stringResource(R.string.settings_viewer), onBack = { page = SettingsPage.Root }) {
                GesturesSection(settings, onSettingsChange)
            }
            SettingsPage.Thumbnails -> SettingsSubPage(embedded = twoPane, illustration = GalleryIcons.Image, title = stringResource(R.string.settings_thumbnails), onBack = { page = SettingsPage.Root }) {
                ThumbnailsSection(settings, hiddenMemoryCards, onSettingsChange)
            }
            SettingsPage.NavigationPanel -> SettingsSubPage(embedded = twoPane, illustration = GalleryIcons.Collections, title = stringResource(R.string.navigation_panel_title), onBack = { page = SettingsPage.Root }) {
                NavigationPanelSection(settings.navigationPanel) { change ->
                    onSettingsChange { it.copy(navigationPanel = change(it.navigationPanel)) }
                }
            }
            SettingsPage.Appearance -> SettingsSubPage(embedded = twoPane, illustration = GalleryIcons.Palette, title = stringResource(R.string.settings_appearance), onBack = { page = SettingsPage.Root }) {
                AppearanceSection(settings, onSettingsChange)
            }
            SettingsPage.Operations -> SettingsSubPage(embedded = twoPane, illustration = GalleryIcons.Folder, title = stringResource(R.string.settings_operations), onBack = { page = SettingsPage.Root }) {
                OperationsSection(settings, onSettingsChange)
            }
            SettingsPage.Warnings -> SettingsSubPage(embedded = twoPane, illustration = GalleryIcons.Warning, title = stringResource(R.string.settings_warnings), onBack = { page = SettingsPage.Root }) {
                WarningsSection(settings, onSettingsChange)
            }
            SettingsPage.Security -> SettingsSubPage(embedded = twoPane, illustration = GalleryIcons.Lock, title = stringResource(R.string.settings_security), onBack = { page = SettingsPage.Root }) {
                SecuritySection(settings, onSettingsChange, protectHiddenItemsAvailable = storageAccess?.state?.advancedSupported == true && settings.security.appLockEnabled)
            }
            SettingsPage.StorageAccess -> SettingsSubPage(embedded = twoPane, illustration = GalleryIcons.Folder, title = stringResource(R.string.settings_storage_access), onBack = { page = SettingsPage.Root }) {
                storageAccess?.let { StorageAccessSettingsContent(it.state, it.actions) }
            }
            SettingsPage.Backup -> SettingsSubPage(embedded = twoPane, illustration = GalleryIcons.Download, title = stringResource(R.string.settings_backup), onBack = { page = SettingsPage.Root }) {
                BackupSection(onExportSettings, onImportSettings, onResetSettings, onLocalBackup, onRemoteBackup, onRemoteAlbums, onOwnSync, onOfflinePlaces, onLocalSharing)
            }
            SettingsPage.AiAnalysis -> SettingsSubPage(embedded = twoPane, illustration = GalleryIcons.AutoAwesome, title = stringResource(R.string.settings_page_ai), onBack = { page = SettingsPage.Root }) {
                AiAnalysisSection(
                    settings = settings,
                    onSettingsChange = onSettingsChange,
                    state = state,
                    onEnable = onEnable,
                    onPause = onPause,
                    onResume = onResume,
                    onAnalyzeAll = onAnalyzeAll,
                    onDelete = onDelete,
                    onDeleteRequested = { confirmDelete = true },
                    petCollectionsEnabled = petCollectionsEnabled,
                    petAnalysisState = petAnalysisState,
                    onPetIdentity = onPetIdentity,
                    petIdentity = petIdentity,
                    onPetCollectionsEnabledChange = onPetCollectionsEnabledChange,
                    onHideDogResults = onHideDogResults,
                    onHideCatResults = onHideCatResults,
                    onRestorePetResults = onRestorePetResults,
                    peopleAnalysisEnabled = peopleAnalysisEnabled,
                    contentAnalysisEnabled = contentAnalysisEnabled,
                    localAnalysisEnabled = localAnalysisEnabled,
                    onAllAnalysisEnabledChange = onAllAnalysisEnabledChange,
                    onPeopleAnalysisEnabledChange = onPeopleAnalysisEnabledChange,
                    onContentAnalysisEnabledChange = onContentAnalysisEnabledChange,
                    cleanupAnalysisEnabled = cleanupAnalysisEnabled,
                    onCleanupAnalysisEnabledChange = onCleanupAnalysisEnabledChange,
                    qrCodeSwitch = qrCodeSwitch,
                    semanticModels = semanticModels,
                    onSemanticEnabledChange = onSemanticEnabledChange,
                    onSemanticDownload = onSemanticDownload,
                    onSemanticCancelDownload = onSemanticCancelDownload,
                    onSemanticActivate = onSemanticActivate,
                    onSemanticDelete = onSemanticDelete,
                    onSemanticDeleteAll = onSemanticDeleteAll,
                    onSemanticAutomaticSelection = onSemanticAutomaticSelection,
                    showHeader = showHeader,
                )
            }
        }
    }

    val categoryList: @Composable (Modifier) -> Unit = { listModifier ->
        SettingsCategoryList(
            settings = settings,
            aiConsentGranted = peopleAnalysisEnabled || contentAnalysisEnabled || petCollectionsEnabled,
            onOpen = {
                query = ""
                searchTarget = null
                page = it
            },
            matches = matches,
            onOpenAbout = onOpenAbout,
            storageAccessSummary = storageAccess?.state?.takeIf { it.hasContent }?.categorySummary(),
            selectedPage = if (twoPane) visiblePage else null,
            modifier = listModifier,
        )
    }

    val results: @Composable () -> Unit = {
        SettingsSearchResults(
            matches = matches,
            onOpen = {
                searchTarget = resources.getString(it.title)
                page = it.page
            },
            onOpenAbout = onOpenAbout,
            page = detail,
        )
    }
    val openPage: @Composable () -> Unit = {
        CompositionLocalProvider(LocalSettingsTarget provides searchTarget) { detail(visiblePage) }
    }
    val searchField: @Composable () -> Unit = {
        SettingsSearchField(
            query = query,
            onQueryChange = {
                query = it
                searchTarget = null
                // Typing over an open page (two panes) goes back to the results.
                if (it.isNotBlank()) page = SettingsPage.Root
            },
            modifier = Modifier.padding(horizontal = GallerySpacing.Xl),
        )
    }
    val leaveRoot = { if (query.isNotEmpty()) query = "" else onBack() }

    Box(modifier.fillMaxSize().semantics { testTagsAsResourceId = true }, contentAlignment = Alignment.TopCenter) {
        if (twoPane) {
            val density = LocalDensity.current
            // Window-space x of this pane, so a hinge measured in window coordinates lines up even
            // when the navigation rail sits to its left.
            var originX by remember { mutableStateOf(0.dp) }
            val hinge = adaptiveInfo?.foldInfo?.takeIf { it.enablesSideBySide }
            val hingeListWidth = hinge?.let { it.left - originX }?.takeIf { it >= GalleryPaneMetrics.MasterMinWidth }
            val listWidth = hingeListWidth ?: masterWidth ?: GalleryPaneMetrics.MasterMinWidth
            Row(
                Modifier.fillMaxSize().onGloballyPositioned { originX = with(density) { it.positionInWindow().x.toDp() } },
            ) {
                SettingsRootPage(leaveRoot, searchField, Modifier.width(listWidth).fillMaxHeight()) { categoryList(Modifier) }
                if (hingeListWidth != null && hinge != null) Spacer(Modifier.width(hinge.hingeWidth))
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                    Column(Modifier.fillMaxSize().widthIn(max = ReadableContentMaxWidth)) {
                        CompositionLocalProvider(LocalSettingsCards provides true) { if (searching) results() else openPage() }
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize().widthIn(max = ReadableContentMaxWidth)) {
                if (visiblePage == SettingsPage.Root) {
                    SettingsRootPage(leaveRoot, searchField) {
                        if (searching) results() else categoryList(Modifier.widthIn(max = ReadableContentMaxWidth))
                    }
                } else {
                    openPage()
                }
            }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.face_analysis_delete_title)) },
        text = { Text(stringResource(R.string.face_analysis_delete_body)) },
        confirmButton = {
            TextButton(onClick = { confirmDelete = false; onDelete() }) {
                Text(stringResource(R.string.face_analysis_delete_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.face_analysis_cancel)) }
        },
    )
}

@Composable
private fun SettingsRootPage(onBack: () -> Unit, searchField: @Composable () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxSize()) {
        SettingsHeader(stringResource(R.string.settings_title), onBack)
        searchField()
        content()
    }
}

@Composable
private fun SettingsCategoryList(
    settings: GallerySettings,
    aiConsentGranted: Boolean,
    onOpen: (SettingsPage) -> Unit,
    onOpenAbout: () -> Unit,
    storageAccessSummary: String? = null,
    selectedPage: SettingsPage? = null,
    /** Search results by page; the rows of a two-pane list say how many each page holds. */
    matches: Map<SettingsPage, List<SettingsSearchEntry>> = emptyMap(),
    modifier: Modifier = Modifier,
) {
    val sortLabel = stringResource(when (settings.library.sort) {
        LibrarySort.DateTaken -> R.string.settings_sort_date_taken
        LibrarySort.DateModified -> R.string.settings_sort_date_modified
        LibrarySort.Name -> R.string.settings_sort_name
        LibrarySort.NameExact -> R.string.settings_sort_name_exact
        LibrarySort.Path -> R.string.settings_sort_folder
        LibrarySort.Random -> R.string.settings_sort_random
        LibrarySort.Size -> R.string.settings_sort_size
    })
    val filterLabel = stringResource(when (settings.library.filter) {
        LibraryFilter.All -> R.string.settings_filter_all
        LibraryFilter.Images -> R.string.settings_filter_images
        LibraryFilter.Videos -> R.string.settings_filter_videos
        LibraryFilter.Animated -> R.string.settings_filter_animated
        LibraryFilter.Raw -> R.string.settings_filter_raw
    })
    val playbackSummary = playbackSummary(settings.playback).text()
    val gesturesSummary = gesturesSummary(settings.gestures, settings.playback).text()
    val thumbnailsSummary = thumbnailsSummary(settings.thumbnails, LocalGridScreen.current).text()
    val operationsSummary = operationsSummary(settings.operations).text()
    val warningsSummary = warningsSummary(settings.operations.dismissedWarnings.size).text()
    val securityOn = settings.security.appLockEnabled || settings.security.destructiveActionLockEnabled
    val onLabel = stringResource(R.string.settings_summary_on)
    val offLabel = stringResource(R.string.settings_summary_off)

    val twoPane = selectedPage != null
    val managementRows = if (storageAccessSummary != null) 5 else 4
    // The list of a two-pane layout keeps the folder browser under "Library".
    fun selected(page: SettingsPage) = selectedPage == page ||
        (page == SettingsPage.Library && selectedPage == SettingsPage.LibraryFolders)
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(GallerySpacing.Xl),
        verticalArrangement = Arrangement.spacedBy(GallerySpacing.Xl),
    ) {
        SettingsCategoryGroup(stringResource(R.string.settings_group_viewing)) {
            SettingsCategoryRow(GalleryIcons.Collections, stringResource(R.string.settings_library), "$sortLabel · $filterLabel", 0, 4, selected = selected(SettingsPage.Library), chevron = !twoPane, matches = matches[SettingsPage.Library]?.size ?: 0) { onOpen(SettingsPage.Library) }
            SettingsCategoryRow(
                GalleryIcons.Play,
                stringResource(R.string.settings_playback),
                playbackSummary,
                1,
                4,
                Modifier.testTag("settings_playback_row"),
                selected = selected(SettingsPage.Playback),
                chevron = !twoPane,
                matches = matches[SettingsPage.Playback]?.size ?: 0,
            ) { onOpen(SettingsPage.Playback) }
            SettingsCategoryRow(GalleryIcons.Tune, stringResource(R.string.settings_viewer), gesturesSummary, 2, 4, selected = selected(SettingsPage.Gestures), chevron = !twoPane, matches = matches[SettingsPage.Gestures]?.size ?: 0) { onOpen(SettingsPage.Gestures) }
            SettingsCategoryRow(GalleryIcons.Image, stringResource(R.string.settings_thumbnails), thumbnailsSummary, 3, 4, selected = selected(SettingsPage.Thumbnails), chevron = !twoPane, matches = matches[SettingsPage.Thumbnails]?.size ?: 0) { onOpen(SettingsPage.Thumbnails) }
        }
        SettingsCategoryGroup(stringResource(R.string.settings_group_management)) {
            SettingsCategoryRow(GalleryIcons.Folder, stringResource(R.string.settings_operations), operationsSummary, 0, managementRows, selected = selected(SettingsPage.Operations), chevron = !twoPane, matches = matches[SettingsPage.Operations]?.size ?: 0) { onOpen(SettingsPage.Operations) }
            SettingsCategoryRow(GalleryIcons.Lock, stringResource(R.string.settings_security), stringResource(if (securityOn) R.string.settings_summary_lock_on else R.string.settings_summary_lock_off), 1, managementRows, selected = selected(SettingsPage.Security), chevron = !twoPane, matches = matches[SettingsPage.Security]?.size ?: 0) { onOpen(SettingsPage.Security) }
            SettingsCategoryRow(GalleryIcons.Warning, stringResource(R.string.settings_warnings), warningsSummary, 2, managementRows, selected = selected(SettingsPage.Warnings), chevron = !twoPane, matches = matches[SettingsPage.Warnings]?.size ?: 0) { onOpen(SettingsPage.Warnings) }
            SettingsCategoryRow(GalleryIcons.Download, stringResource(R.string.settings_backup), null, 3, managementRows, selected = selected(SettingsPage.Backup), chevron = !twoPane, matches = matches[SettingsPage.Backup]?.size ?: 0) { onOpen(SettingsPage.Backup) }
            if (storageAccessSummary != null) {
                SettingsCategoryRow(GalleryIcons.Folder, stringResource(R.string.settings_storage_access), storageAccessSummary, 4, managementRows, Modifier.testTag("settings_storage_access_row"), selected = selected(SettingsPage.StorageAccess), chevron = !twoPane, matches = matches[SettingsPage.StorageAccess]?.size ?: 0) { onOpen(SettingsPage.StorageAccess) }
            }
        }
        SettingsCategoryGroup(stringResource(R.string.settings_appearance)) {
            SettingsCategoryRow(
                GalleryIcons.Palette,
                stringResource(R.string.settings_theme),
                appearanceSummary(settings.appearance),
                0,
                2,
                Modifier.testTag("settings_appearance_row"),
                selected = selected(SettingsPage.Appearance),
                chevron = !twoPane,
                matches = matches[SettingsPage.Appearance]?.size ?: 0,
            ) { onOpen(SettingsPage.Appearance) }
            SettingsCategoryRow(
                GalleryIcons.Collections,
                stringResource(R.string.navigation_panel_title),
                stringResource(settings.navigationPanel.side.label()),
                1,
                2,
                Modifier.testTag("settings_navigation_panel_row"),
                selected = selected(SettingsPage.NavigationPanel),
                chevron = !twoPane,
                matches = matches[SettingsPage.NavigationPanel]?.size ?: 0,
            ) { onOpen(SettingsPage.NavigationPanel) }
        }
        AppLanguageGroup(chevron = !twoPane)
        SettingsCategoryGroup(stringResource(R.string.settings_group_intelligence)) {
            SettingsCategoryRow(GalleryIcons.AutoAwesome, stringResource(R.string.settings_page_ai), if (aiConsentGranted) onLabel else offLabel, 0, 1, selected = selected(SettingsPage.AiAnalysis), chevron = !twoPane, matches = matches[SettingsPage.AiAnalysis]?.size ?: 0) { onOpen(SettingsPage.AiAnalysis) }
        }
        SettingsAboutGroup(chevron = !twoPane, onOpenAbout)
        SettingsListEnd()
    }
}

@Composable
internal fun SettingsAboutGroup(chevron: Boolean, onOpenAbout: () -> Unit) {
    SettingsCategoryGroup(stringResource(R.string.settings_group_about)) {
        SettingsCategoryRow(
            GalleryIcons.Info,
            stringResource(R.string.settings_about),
            stringResource(R.string.settings_about_summary),
            0,
            1,
            Modifier.testTag("settings_about_row"),
            chevron = chevron,
            onClick = onOpenAbout,
        )
    }
}

/**
 * Last item of a settings scroll column: the content scrolls under a launcher taskbar or gesture
 * bar, and its last row can still be scrolled clear of it and of any floating bottom controls.
 */
@Composable
internal fun SettingsListEnd() {
    Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
    Spacer(Modifier.height(galleryBottomContentPadding()))
}

/** Per-app language tags; keep in sync with app/src/main/res/xml/locales_config.xml. */
private val AppLanguageTags = listOf("", "en", "es", "fr", "pt", "it", "de")
private val AppLanguageLabels = listOf(
    R.string.settings_language_system,
    R.string.settings_language_en,
    R.string.settings_language_es,
    R.string.settings_language_fr,
    R.string.settings_language_pt,
    R.string.settings_language_it,
    R.string.settings_language_de,
)

/**
 * App language picker. Android 13+ applies it per app through `LocaleManager`; older releases
 * store it in [LegacyAppLanguage], which `MainActivity` applies in `attachBaseContext`.
 */
@Composable
internal fun AppLanguageGroup(chevron: Boolean = true) {
    val context = LocalContext.current
    val current = remember(context) {
        val language = if (LegacyAppLanguage.isNeeded) {
            LegacyAppLanguage.tag(context)
        } else {
            context.getSystemService(LocaleManager::class.java).applicationLocales.get(0)?.language.orEmpty()
        }
        AppLanguageTags.indexOf(language).coerceAtLeast(0)
    }
    var dialogVisible by rememberSaveable { mutableStateOf(false) }
    SettingsCategoryGroup(stringResource(R.string.settings_group_general)) {
        SettingsCategoryRow(
            Icons.Rounded.Language,
            stringResource(R.string.settings_language),
            stringResource(AppLanguageLabels[current]),
            0,
            1,
            Modifier.testTag("settings_language_row"),
            chevron = chevron,
        ) { dialogVisible = true }
    }
    if (dialogVisible) SettingsSingleChoiceDialog(
        title = stringResource(R.string.settings_language),
        options = AppLanguageLabels,
        selectedOption = current,
        optionTestTags = AppLanguageTags.map { "settings_language_" + it.ifEmpty { "system" } },
        onDismiss = { dialogVisible = false },
    ) { index ->
        dialogVisible = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java).applicationLocales =
                if (index == 0) LocaleList.getEmptyLocaleList()
                else LocaleList.forLanguageTags(AppLanguageTags[index])
        } else if (index != current) {
            LegacyAppLanguage.setTag(context.applicationContext, AppLanguageTags[index])
            LegacyAppLanguage.activity(context)?.recreate()
        }
    }
}

@Composable
internal fun SettingsCategoryGroup(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(GallerySpacing.Xs)) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = GallerySpacing.Md),
        )
        Column(verticalArrangement = Arrangement.spacedBy(GallerySpacing.Xs)) { content() }
    }
}

@Composable
private fun SettingsCategoryRow(
    icon: ImageVector,
    title: String,
    summary: String?,
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    chevron: Boolean = true,
    matches: Int = 0,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val leading: @Composable () -> Unit = {
        // The active row is filled with secondaryContainer, so its icon chip flips to the
        // primary pair to stay distinguishable in every theme.
        Box(
            Modifier.size(48.dp).background(
                if (selected) colors.primary else colors.secondaryContainer,
                MaterialTheme.shapes.extraLarge,
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = if (selected) colors.onPrimary else colors.onSecondaryContainer)
        }
    }
    val trailing: (@Composable () -> Unit)? = if (matches > 0) {
        {
            val description = pluralStringResource(R.plurals.settings_search_matches, matches, matches)
            Surface(color = colors.primaryContainer, contentColor = colors.onPrimaryContainer, shape = CircleShape) {
                Text(
                    NumberFormat.getInstance().format(matches),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = GallerySpacing.Sm, vertical = GallerySpacing.Xs)
                        .semantics { contentDescription = description },
                )
            }
        }
    } else if (chevron) {
        {
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else null
    val supporting: (@Composable () -> Unit)? = summary?.let { value ->
        // The summary is the current value, so it takes the accent to read apart from the title at a
        // glance. The selected row keeps the content color of its secondaryContainer fill.
        { Text(value, color = if (selected) LocalContentColor.current else colors.primary, maxLines = 4, overflow = TextOverflow.Ellipsis) }
    }
    if (selected) {
        SegmentedListItem(
            selected = true,
            onClick = onClick,
            shapes = ListItemDefaults.segmentedShapes(index, count),
            modifier = modifier.fillMaxWidth(),
            colors = ListItemDefaults.segmentedColors(
                selectedContainerColor = colors.secondaryContainer,
                selectedContentColor = colors.onSecondaryContainer,
                selectedSupportingContentColor = colors.onSecondaryContainer,
            ),
            leadingContent = leading,
            supportingContent = supporting,
            trailingContent = trailing,
        ) { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    } else {
        SegmentedListItem(
            onClick = onClick,
            shapes = ListItemDefaults.segmentedShapes(index, count),
            modifier = modifier.fillMaxWidth(),
            leadingContent = leading,
            supportingContent = supporting,
            trailingContent = trailing,
        ) { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
}

/** Detail width from which the embedded title gets the display style and its illustration. */
private val EmbeddedTitleRoomyWidth = 440.dp

/** True inside the detail pane of a two-pane layout, where sections are grouped into cards. */
private val LocalSettingsCards = compositionLocalOf { false }

@Composable
private fun settingsRowMinHeight() = if (LocalSettingsCards.current) 64.dp else 0.dp

@Composable
private fun SettingsSubPage(
    title: String,
    onBack: () -> Unit,
    embedded: Boolean = false,
    illustration: ImageVector? = null,
    content: @Composable () -> Unit,
) {
    // Search results draw only the page's matching rows, inside their own scroll container.
    if (LocalSettingsFilter.current != null) {
        content()
        return
    }
    Column(Modifier.fillMaxSize()) {
        // The category list already provides navigation in two panes, so the detail gets a large
        // title instead of a top bar with a back arrow.
        if (!embedded) SettingsHeader(title, onBack)
        Column(
            Modifier.fillMaxSize().then(if (embedded) Modifier else Modifier.widthIn(max = ReadableContentMaxWidth))
                .verticalScroll(rememberScrollState()).padding(if (embedded) GallerySpacing.Xxl else GallerySpacing.Xl),
            verticalArrangement = Arrangement.spacedBy(if (embedded) GallerySpacing.Xl else GallerySpacing.Lg),
        ) {
            if (embedded) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    // A narrow detail pane drops the decorative shape and uses a smaller title, so
                    // long words ("Reproducción", "Miniaturansicht") wrap between words or not at all.
                    val roomy = maxWidth >= EmbeddedTitleRoomyWidth
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            title,
                            style = (if (roomy) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium)
                                .copy(hyphens = Hyphens.None, lineBreak = LineBreak.Heading),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(horizontal = GallerySpacing.Md).semantics { heading() },
                        )
                        if (illustration != null && roomy) GalleryShapeIllustration(illustration, size = 96.dp)
                    }
                }
            }
            content()
            SettingsListEnd()
        }
    }
}

/**
 * Groups related rows into a tonal card in the two-pane detail. Outside it (phones) the rows are
 * emitted directly, so the single-pane layout is unchanged.
 */
@Composable
internal fun SettingsCard(title: String? = null, listHeader: Boolean = true, content: @Composable () -> Unit) {
    if (LocalSettingsFilter.current != null) {
        content()
        return
    }
    if (!LocalSettingsCards.current) {
        // Phones: no card, but keep the group name as a section header.
        if (title != null && listHeader) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth()
                    .padding(start = GallerySpacing.Lg, end = GallerySpacing.Lg, top = GallerySpacing.Md, bottom = GallerySpacing.Xs)
                    .semantics { heading() },
            )
        }
        content()
        return
    }
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(GallerySpacing.Md), verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm)) {
            if (title != null) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(start = GallerySpacing.Md, end = GallerySpacing.Md, top = GallerySpacing.Sm, bottom = GallerySpacing.Xs),
                )
            }
            content()
        }
    }
}

@Composable
private fun SettingsHeader(title: String, onBack: () -> Unit) {
    GalleryTopAppBar(
        title = title,
        onBack = onBack,
        navigationContentDescription = stringResource(R.string.settings_back),
    )
}

internal typealias FolderTreeNode = FolderNode<GalleryFolderOption>

internal val FolderTreeNode.directOption: GalleryFolderOption? get() = direct
internal val FolderTreeNode.options: List<GalleryFolderOption> get() = allDirect
internal val FolderTreeNode.itemCount: Long get() = options.sumOf(GalleryFolderOption::itemCount)

internal fun buildFolderHierarchy(options: List<GalleryFolderOption>): List<FolderTreeNode> = buildFolderForest(
    items = options,
    volumeOf = GalleryFolderOption::volumeName,
    relativePathOf = GalleryFolderOption::relativePath,
    fallbackKeyOf = { it.bucketId.toString() },
    fallbackNameOf = GalleryFolderOption::displayName,
    normalizeRelativePath = FolderSelectionPolicy::normalizeRelativePath,
)

private fun FolderTreeNode.selectionState(settings: GallerySettings): ToggleableState {
    val defaultSelected = settings.library.folderSelectionMode == FolderSelectionMode.AllExceptExcluded
    val selected = options.count { option ->
        FolderSelectionPolicy.isSelected(
            defaultSelected,
            settings.library.folderRules,
            option.volumeName,
            option.bucketId,
            option.relativePath,
        )
    }
    return when (selected) {
        0 -> ToggleableState.Off
        options.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
}

private fun GallerySettings.withFolderNodeSelected(node: FolderTreeNode, selected: Boolean): GallerySettings {
    val optionTargets = node.options.mapTo(hashSetOf()) {
        FolderSelectionTarget.Bucket(it.volumeName, it.bucketId)
    }
    val path = node.relativePath
    val retained = library.folderRules.filterKeys { target ->
        when (target) {
            is FolderSelectionTarget.Path -> path == null || target.volumeName != node.volumeName ||
                !target.relativePath.startsWith(path)
            is FolderSelectionTarget.Bucket -> target !in optionTargets
        }
    }
    val updated = retained.toMutableMap().apply {
        if (path != null) {
            put(FolderSelectionTarget.Path(node.volumeName, path), selected)
        } else {
            node.directOption?.let { put(FolderSelectionTarget.Bucket(it.volumeName, it.bucketId), selected) }
        }
    }
    return copy(library = library.copy(folderRules = updated))
}

private fun GallerySettings.withDirectFolderSelected(option: GalleryFolderOption, selected: Boolean): GallerySettings {
    val target = FolderSelectionTarget.Bucket(option.volumeName, option.bucketId)
    val withoutExact = library.folderRules - target
    val defaultSelected = library.folderSelectionMode == FolderSelectionMode.AllExceptExcluded
    val inherited = FolderSelectionPolicy.isSelected(
        defaultSelected,
        withoutExact,
        option.volumeName,
        option.bucketId,
        option.relativePath,
    )
    val updated = if (inherited == selected) withoutExact else withoutExact + (target to selected)
    return copy(library = library.copy(folderRules = updated))
}

@Composable
private fun FolderSelectionPage(
    settings: GallerySettings,
    folderOptions: List<GalleryFolderOption>,
    currentVolume: String?,
    currentPath: String?,
    onOpenFolder: (String, String) -> Unit,
    onBack: () -> Unit,
    onSettingsChange: ((GallerySettings) -> GallerySettings) -> Unit,
) {
    val roots = remember(folderOptions) { buildFolderHierarchy(folderOptions) }
    val currentNode = if (currentVolume != null && currentPath != null) {
        roots.firstNotNullOfOrNull { it.find(currentVolume, currentPath) }
    } else null
    val title = currentNode?.name ?: stringResource(R.string.settings_folders)

    Column(Modifier.fillMaxSize()) {
        SettingsHeader(title, onBack)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().widthIn(max = ReadableContentMaxWidth),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = GallerySpacing.Xl,
                    end = GallerySpacing.Xl,
                    top = GallerySpacing.Lg,
                    bottom = GallerySpacing.Lg + galleryBottomContentPadding() +
                        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                ),
                verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm),
            ) {
                if (currentNode == null) {
                    if (roots.isEmpty()) {
                        item {
                            GalleryEmptyState(
                                title = stringResource(R.string.settings_folders_empty),
                                body = stringResource(R.string.settings_folders_empty_body),
                                icon = GalleryIcons.Folder,
                                hero = true,
                                modifier = Modifier.fillParentMaxSize(),
                            )
                        }
                    } else {
                        roots.groupBy(FolderTreeNode::volumeName).forEach { (volume, nodes) ->
                            item(key = "volume:$volume") {
                                Text(
                                    if (volume == "external_primary") {
                                        stringResource(R.string.settings_internal_storage)
                                    } else {
                                        stringResource(R.string.settings_storage_volume, volume)
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = GallerySpacing.Md, vertical = GallerySpacing.Sm),
                                )
                            }
                            items(nodes, key = { "${it.volumeName}|${it.relativePath}|${it.name}" }) { node ->
                                FolderNodeRow(
                                    node = node,
                                    state = node.selectionState(settings),
                                    onToggle = { selected ->
                                        onSettingsChange { it.withFolderNodeSelected(node, selected) }
                                    },
                                    onOpen = node.relativePath?.let { path -> { onOpenFolder(node.volumeName, path) } },
                                )
                            }
                        }
                    }
                } else {
                    item(key = "path") {
                        Text(
                            currentNode.relativePath.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    item(key = "subtree") {
                        FolderSelectionRow(
                            label = stringResource(R.string.settings_folder_and_subfolders),
                            count = currentNode.itemCount,
                            state = currentNode.selectionState(settings),
                            onToggle = { selected ->
                                onSettingsChange { it.withFolderNodeSelected(currentNode, selected) }
                            },
                        )
                    }
                    currentNode.directOption?.let { direct ->
                        item(key = "direct") {
                            val selected = FolderSelectionPolicy.isSelected(
                                settings.library.folderSelectionMode == FolderSelectionMode.AllExceptExcluded,
                                settings.library.folderRules,
                                direct.volumeName,
                                direct.bucketId,
                                direct.relativePath,
                            )
                            DirectFolderSelectionRow(direct.itemCount, selected) { enabled ->
                                onSettingsChange { it.withDirectFolderSelected(direct, enabled) }
                            }
                        }
                    }
                    if (currentNode.children.isNotEmpty()) {
                        item(key = "subfolders-heading") {
                            Text(
                                stringResource(R.string.settings_subfolders),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = GallerySpacing.Md),
                            )
                        }
                        items(currentNode.children, key = { "${it.volumeName}|${it.relativePath}" }) { node ->
                            FolderNodeRow(
                                node = node,
                                state = node.selectionState(settings),
                                onToggle = { selected ->
                                    onSettingsChange { it.withFolderNodeSelected(node, selected) }
                                },
                                onOpen = node.relativePath?.let { path -> { onOpenFolder(node.volumeName, path) } },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderNodeRow(
    node: FolderTreeNode,
    state: ToggleableState,
    onToggle: (Boolean) -> Unit,
    onOpen: (() -> Unit)?,
) {
    val toggleLabel = stringResource(R.string.settings_toggle_folder, node.name)
    ListItem(
        supportingContent = { Text(pluralStringResource(R.plurals.settings_media_items, node.itemCount.toInt(), node.itemCount)) },
        leadingContent = { Icon(GalleryIcons.Folder, contentDescription = null) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TriStateCheckbox(
                    state = state,
                    onClick = { onToggle(state != ToggleableState.On) },
                    modifier = Modifier.semantics { contentDescription = toggleLabel },
                )
                if (onOpen != null) {
                    IconButton(onClick = onOpen) {
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = stringResource(R.string.settings_open_folder, node.name),
                        )
                    }
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).clickable {
            if (onOpen != null) onOpen() else onToggle(state != ToggleableState.On)
        },
    ) { Text(node.name) }
}

@Composable
private fun FolderSelectionRow(
    label: String,
    count: Long,
    state: ToggleableState,
    onToggle: (Boolean) -> Unit,
) {
    ListItem(
        supportingContent = { Text(pluralStringResource(R.plurals.settings_media_items, count.toInt(), count)) },
        trailingContent = {
            TriStateCheckbox(state = state, onClick = { onToggle(state != ToggleableState.On) })
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).clickable { onToggle(state != ToggleableState.On) },
    ) { Text(label) }
}

@Composable
private fun DirectFolderSelectionRow(count: Long, selected: Boolean, onToggle: (Boolean) -> Unit) {
    val label = stringResource(R.string.settings_folder_direct_items)
    ListItem(
        supportingContent = { Text(pluralStringResource(R.plurals.settings_media_items, count.toInt(), count)) },
        trailingContent = {
            Checkbox(
                checked = selected,
                onCheckedChange = null,
                modifier = Modifier.semantics { contentDescription = label },
            )
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).clickable { onToggle(!selected) },
    ) { Text(label) }
}

@Composable
private fun LibrarySection(
    settings: GallerySettings,
    folderOptions: List<GalleryFolderOption>,
    onSettingsChange: ((GallerySettings) -> GallerySettings) -> Unit,
    onOpenFolders: () -> Unit,
) {
    var sortDialogVisible by rememberSaveable { mutableStateOf(false) }
    var filterDialogVisible by rememberSaveable { mutableStateOf(false) }
    var groupDialogVisible by rememberSaveable { mutableStateOf(false) }
    var folderModeDialogVisible by rememberSaveable { mutableStateOf(false) }

    fun LibrarySort.labelRes(): Int = when (this) {
        LibrarySort.DateTaken -> R.string.settings_sort_date_taken
        LibrarySort.DateModified -> R.string.settings_sort_date_modified
        LibrarySort.Name -> R.string.settings_sort_name
        LibrarySort.NameExact -> R.string.settings_sort_name_exact
        LibrarySort.Path -> R.string.settings_sort_folder
        LibrarySort.Random -> R.string.settings_sort_random
        LibrarySort.Size -> R.string.settings_sort_size
    }

    fun LibraryFilter.labelRes(): Int = when (this) {
        LibraryFilter.All -> R.string.settings_filter_all
        LibraryFilter.Images -> R.string.settings_filter_images
        LibraryFilter.Videos -> R.string.settings_filter_videos
        LibraryFilter.Animated -> R.string.settings_filter_animated
        LibraryFilter.Raw -> R.string.settings_filter_raw
    }

    fun LibraryGrouping.labelRes(): Int = when (this) {
        LibraryGrouping.Day -> R.string.settings_group_day
        LibraryGrouping.Month -> R.string.settings_group_month
        LibraryGrouping.Year -> R.string.settings_group_year
        LibraryGrouping.None -> R.string.settings_group_none
    }

    SettingsCard(stringResource(R.string.settings_card_sorting)) {
        SettingsValueRow(
            stringResource(R.string.settings_library_sort),
            stringResource(settings.library.sort.labelRes()),
            modifier = Modifier.testTag("library_sort_row"),
            onClick = { sortDialogVisible = true },
        )
        SettingsSwitchRow(stringResource(R.string.settings_sort_ascending), settings.library.ascending) {
            onSettingsChange { current -> current.copy(library = current.library.copy(ascending = it)) }
        }
        SettingsValueRow(
            stringResource(R.string.settings_library_filter),
            stringResource(settings.library.filter.labelRes()) +
                settings.library.extraFilters.size.let { if (it > 0) " +$it" else "" },
            modifier = Modifier.testTag("library_filter_row"),
            onClick = { filterDialogVisible = true },
        )
        SettingsValueRow(
            stringResource(R.string.settings_library_group),
            stringResource(settings.library.grouping.labelRes()),
            modifier = Modifier.testTag("library_group_row"),
            onClick = { groupDialogVisible = true },
        )
    }
    SettingsCard(stringResource(R.string.settings_folders), listHeader = false) {
        SettingsValueRow(
            stringResource(R.string.settings_folder_mode),
            stringResource(
                if (settings.library.folderSelectionMode == FolderSelectionMode.AllExceptExcluded) {
                    R.string.settings_folder_exclude_mode
                } else R.string.settings_folder_include_mode,
            ),
            modifier = Modifier.testTag("folder_mode_row"),
            onClick = { folderModeDialogVisible = true },
        )
        val defaultSelected = settings.library.folderSelectionMode == FolderSelectionMode.AllExceptExcluded
        val selectedFolders = folderOptions.count { option ->
            FolderSelectionPolicy.isSelected(
                defaultSelected = defaultSelected,
                rules = settings.library.folderRules,
                volumeName = option.volumeName,
                bucketId = option.bucketId,
                relativePath = option.relativePath,
            )
        }
        val folderSummary = if (folderOptions.isEmpty()) {
            stringResource(R.string.settings_folders_empty)
        } else {
            stringResource(R.string.settings_folders_enabled_summary, selectedFolders, folderOptions.size)
        }
        SettingsValueRow(
            label = stringResource(R.string.settings_folders),
            value = folderSummary,
            modifier = Modifier.testTag("folder_browser_row"),
            kind = ValueRowKind.Navigate,
            onClick = onOpenFolders,
        )
    }
    SettingsCard(stringResource(R.string.settings_card_import)) {
        SettingsSwitchRow(
            label = stringResource(R.string.settings_import_offer_on_connect),
            checked = settings.library.offerImportOnCameraConnect,
            supporting = stringResource(R.string.settings_import_offer_on_connect_supporting),
            modifier = Modifier.testTag("settings-import-offer-on-connect"),
        ) { on -> onSettingsChange { current -> current.copy(library = current.library.copy(offerImportOnCameraConnect = on)) } }
    }
    if (sortDialogVisible) {
        SettingsSingleChoiceDialog(
            title = stringResource(R.string.settings_library_sort),
            options = LibrarySort.entries.map { it.labelRes() },
            selectedOption = LibrarySort.entries.indexOf(settings.library.sort),
            optionTestTags = LibrarySort.entries.map { "library_sort_" + it.name },
            onDismiss = { sortDialogVisible = false },
        ) { index ->
            onSettingsChange { current ->
                current.copy(library = current.library.withSort(LibrarySort.entries[index]))
            }
            sortDialogVisible = false
        }
    }
    if (filterDialogVisible) {
        SettingsSingleChoiceDialog(
            title = stringResource(R.string.settings_library_filter),
            options = LibraryFilter.entries.map { it.labelRes() },
            selectedOption = LibraryFilter.entries.indexOf(settings.library.filter),
            optionTestTags = LibraryFilter.entries.map { "library_filter_" + it.name },
            onDismiss = { filterDialogVisible = false },
        ) { index ->
            onSettingsChange { current ->
                current.copy(library = current.library.copy(filter = LibraryFilter.entries[index], extraFilters = emptySet()))
            }
            filterDialogVisible = false
        }
    }
    if (groupDialogVisible) {
        SettingsSingleChoiceDialog(
            title = stringResource(R.string.settings_library_group),
            options = LibraryGrouping.entries.map { it.labelRes() },
            selectedOption = LibraryGrouping.entries.indexOf(settings.library.grouping),
            optionTestTags = LibraryGrouping.entries.map { "library_group_" + it.name },
            onDismiss = { groupDialogVisible = false },
        ) { index ->
            onSettingsChange { current ->
                current.copy(library = current.library.copy(grouping = LibraryGrouping.entries[index]))
            }
            groupDialogVisible = false
        }
    }
    if (folderModeDialogVisible) {
        SettingsSingleChoiceDialog(
            title = stringResource(R.string.settings_folder_mode),
            options = listOf(R.string.settings_folder_exclude_mode, R.string.settings_folder_include_mode),
            selectedOption = if (settings.library.folderSelectionMode == FolderSelectionMode.AllExceptExcluded) 0 else 1,
            optionTestTags = listOf("folder_mode_exclude", "folder_mode_include"),
            onDismiss = { folderModeDialogVisible = false },
        ) { index ->
            onSettingsChange { current ->
                current.copy(
                    library = current.library.copy(
                        folderSelectionMode = if (index == 0) {
                            FolderSelectionMode.AllExceptExcluded
                        } else FolderSelectionMode.OnlyIncluded,
                    ),
                )
            }
            folderModeDialogVisible = false
        }
    }
}

@Composable
internal fun SettingsSingleChoiceDialog(
    title: String,
    options: List<Int>,
    selectedOption: Int,
    optionTestTags: List<String>,
    onDismiss: () -> Unit,
    onOptionSelected: (Int) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEachIndexed { index, labelRes ->
                    val label = stringResource(labelRes)
                    Row(
                        Modifier.fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onOptionSelected(index) }
                            .testTag(optionTestTags.getOrElse(index) { "option_" + index }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = index == selectedOption, onClick = null)
                        Text(label, modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}


/** Language name in the app's language, or [noneRes] when no language is set. */
@Composable
private fun trackLanguageLabel(tag: String, noneRes: Int): String =
    if (tag.isEmpty()) stringResource(noneRes)
    else TrackLanguages.displayName(tag, androidx.compose.ui.platform.LocalConfiguration.current.locales[0] ?: java.util.Locale.getDefault())

@Composable
private fun PlaybackSection(
    settings: GallerySettings,
    onSettingsChange: ((GallerySettings) -> GallerySettings) -> Unit,
    dspAvailable: Boolean = false,
) {
    var scrubbingModeDialogVisible by rememberSaveable { mutableStateOf(false) }
    var interpolationDialogVisible by rememberSaveable { mutableStateOf(false) }
    // 0 = closed, 1 = preferred audio language, 2 = preferred subtitle language.
    var languageDialog by rememberSaveable { mutableStateOf(0) }
    // A stored Dsp choice is kept but shown as Automatic where the DSP is not available.
    val effectiveEngine = settings.playback.frameInterpolationEngine
        .takeUnless { it == FrameInterpolationEngine.Dsp && !dspAvailable }
        ?: FrameInterpolationEngine.Automatic
    SettingsCard {
        SettingsValueRow(
            label = stringResource(R.string.settings_video_scrubbing_mode),
            value = stringResource(
                when (settings.playback.videoScrubbingMode) {
                    VideoScrubbingMode.LegacySeekBar -> R.string.settings_video_scrubbing_legacy
                    VideoScrubbingMode.Filmstrip -> R.string.settings_video_scrubbing_filmstrip
                },
            ),
            modifier = Modifier.testTag("video_scrubbing_mode_row"),
            onClick = { scrubbingModeDialogVisible = true },
        )
        SettingsValueRow(
            label = stringResource(R.string.settings_frame_interpolation),
            value = stringResource(effectiveEngine.labelRes()),
            modifier = Modifier.testTag("frame_interpolation_row"),
            onClick = { interpolationDialogVisible = true },
        )
        SettingsValueRow(
            label = stringResource(R.string.settings_preferred_audio_language),
            value = trackLanguageLabel(settings.playback.preferredAudioLanguage, R.string.settings_language_automatic),
            modifier = Modifier.testTag("preferred_audio_language_row"),
            onClick = { languageDialog = 1 },
        )
        SettingsValueRow(
            label = stringResource(R.string.settings_preferred_subtitle_language),
            value = trackLanguageLabel(settings.playback.preferredSubtitleLanguage, R.string.settings_language_off),
            modifier = Modifier.testTag("preferred_subtitle_language_row"),
            onClick = { languageDialog = 2 },
        )
        SettingsSwitchRow(stringResource(R.string.settings_autoplay_videos), settings.playback.autoplayVideos) {
            onSettingsChange { current -> current.copy(playback = current.playback.copy(autoplayVideos = it)) }
        }
        SettingsSwitchRow(stringResource(R.string.settings_start_muted), settings.playback.startVideosMuted) {
            onSettingsChange { current -> current.copy(playback = current.playback.copy(startVideosMuted = it)) }
        }
        SettingsSwitchRow(stringResource(R.string.settings_loop_videos), settings.playback.loopVideos) {
            onSettingsChange { current -> current.copy(playback = current.playback.copy(loopVideos = it)) }
        }
        SettingsSwitchRow(stringResource(R.string.settings_remember_video), settings.playback.rememberVideoPosition) {
            onSettingsChange { current -> current.copy(playback = current.playback.copy(rememberVideoPosition = it)) }
        }
        SettingsSwitchRow(stringResource(R.string.settings_auto_pip), settings.playback.autoPictureInPicture) {
            onSettingsChange { current -> current.copy(playback = current.playback.copy(autoPictureInPicture = it)) }
        }
        BackgroundAudioSwitchRow(settings.playback.backgroundAudio) { enabled ->
            onSettingsChange { current -> current.copy(playback = current.playback.copy(backgroundAudio = enabled)) }
        }
        SettingsSwitchRow(
            stringResource(R.string.settings_cast_to_tv),
            settings.playback.castToTv,
            supporting = stringResource(R.string.settings_cast_to_tv_summary),
        ) {
            onSettingsChange { current -> current.copy(playback = current.playback.copy(castToTv = it)) }
        }
    }
    if (languageDialog != 0) {
        val forAudio = languageDialog == 1
        val current = if (forAudio) settings.playback.preferredAudioLanguage else settings.playback.preferredSubtitleLanguage
        val choices = listOf(TrackLanguages.None) + (TrackLanguages.Offered + current).filter { it.isNotEmpty() }.distinct()
        AlertDialog(
            modifier = Modifier.testTag("preferred_language_dialog"),
            onDismissRequest = { languageDialog = 0 },
            title = {
                Text(stringResource(if (forAudio) R.string.settings_preferred_audio_language else R.string.settings_preferred_subtitle_language))
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    choices.forEach { tag ->
                        Row(
                            Modifier.fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable {
                                    onSettingsChange { settings ->
                                        settings.copy(
                                            playback = if (forAudio) settings.playback.copy(preferredAudioLanguage = tag)
                                            else settings.playback.copy(preferredSubtitleLanguage = tag),
                                        )
                                    }
                                    languageDialog = 0
                                }
                                .testTag("preferred_language_$tag"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = tag == current, onClick = null)
                            Text(
                                trackLanguageLabel(tag, if (forAudio) R.string.settings_language_automatic else R.string.settings_language_off),
                                Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { languageDialog = 0 }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
    if (interpolationDialogVisible) AlertDialog(
        modifier = Modifier.testTag("frame_interpolation_dialog"),
        onDismissRequest = { interpolationDialogVisible = false },
        title = { Text(stringResource(R.string.settings_frame_interpolation)) },
        text = {
            Column {
                listOf(FrameInterpolationEngine.Automatic, FrameInterpolationEngine.Gpu, FrameInterpolationEngine.Dsp)
                    .filter { it != FrameInterpolationEngine.Dsp || dspAvailable }
                    .forEach { engine ->
                        Row(
                            Modifier.fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable {
                                    onSettingsChange { current ->
                                        current.copy(playback = current.playback.copy(frameInterpolationEngine = engine))
                                    }
                                    interpolationDialogVisible = false
                                }
                                .testTag("frame_interpolation_${engine.name}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = effectiveEngine == engine, onClick = null)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(stringResource(engine.labelRes()))
                                Text(
                                    stringResource(engine.supportingRes()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = { interpolationDialogVisible = false }) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
    if (scrubbingModeDialogVisible) AlertDialog(
        modifier = Modifier.testTag("video_scrubbing_mode_dialog"),
        onDismissRequest = { scrubbingModeDialogVisible = false },
        title = { Text(stringResource(R.string.settings_video_scrubbing_mode)) },
        text = {
            Column {
                VideoScrubbingMode.entries.forEach { mode ->
                    val label = stringResource(
                        when (mode) {
                            VideoScrubbingMode.LegacySeekBar -> R.string.settings_video_scrubbing_legacy
                            VideoScrubbingMode.Filmstrip -> R.string.settings_video_scrubbing_filmstrip
                        },
                    )
                    Row(
                        Modifier.fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable {
                                onSettingsChange { current ->
                                    current.copy(playback = current.playback.copy(videoScrubbingMode = mode))
                                }
                                scrubbingModeDialogVisible = false
                            }
                            .testTag("video_scrubbing_mode_${mode.name}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = settings.playback.videoScrubbingMode == mode,
                            onClick = null,
                        )
                        Text(label, modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = { scrubbingModeDialogVisible = false }) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

private fun FrameInterpolationEngine.labelRes(): Int = when (this) {
    FrameInterpolationEngine.Automatic -> R.string.settings_frame_interpolation_automatic
    FrameInterpolationEngine.Gpu -> R.string.settings_frame_interpolation_gpu
    FrameInterpolationEngine.Dsp -> R.string.settings_frame_interpolation_dsp
}

private fun FrameInterpolationEngine.supportingRes(): Int = when (this) {
    FrameInterpolationEngine.Automatic -> R.string.settings_frame_interpolation_automatic_hint
    FrameInterpolationEngine.Gpu -> R.string.settings_frame_interpolation_gpu_hint
    FrameInterpolationEngine.Dsp -> R.string.settings_frame_interpolation_dsp_hint
}

@Composable
internal fun PlaybackSettingsTestContent(
    settings: GallerySettings,
    onSettingsChange: ((GallerySettings) -> GallerySettings) -> Unit,
    dspAvailable: Boolean = false,
) {
    Column { PlaybackSection(settings, onSettingsChange, dspAvailable) }
}

private val ThemePaletteLabels = mapOf(
    ThemePalette.MaterialYou to R.string.settings_theme_material_you,
    ThemePalette.Neutral to R.string.settings_theme_neutral,
    ThemePalette.Rounded to R.string.settings_theme_rounded,
    ThemePalette.Crisp to R.string.settings_theme_crisp,
    ThemePalette.Warm to R.string.settings_theme_warm,
    ThemePalette.MinimalistBlack to R.string.settings_theme_minimalist_black,
)

private val ThemeModeLabels = mapOf(
    ThemeMode.System to R.string.settings_theme_mode_system,
    ThemeMode.Light to R.string.settings_theme_mode_light,
    ThemeMode.Dark to R.string.settings_theme_mode_dark,
)

@Composable
private fun appearanceSummary(appearance: AppearanceSettings): String {
    val palette = stringResource(ThemePaletteLabels.getValue(appearance.palette))
    if (appearance.palette == ThemePalette.MinimalistBlack) return palette
    val mode = stringResource(ThemeModeLabels.getValue(appearance.mode))
    return if (appearance.pureBlack && appearance.mode != ThemeMode.Light) {
        "$palette · $mode · " + stringResource(R.string.settings_theme_pure_black_short)
    } else {
        "$palette · $mode"
    }
}

@Composable
private fun AppearanceSection(
    settings: GallerySettings,
    onSettingsChange: ((GallerySettings) -> GallerySettings) -> Unit,
) {
    val appearance = settings.appearance
    val minimalist = appearance.palette == ThemePalette.MinimalistBlack
    var paletteDialogVisible by rememberSaveable { mutableStateOf(false) }
    var modeDialogVisible by rememberSaveable { mutableStateOf(false) }
    fun update(transform: (AppearanceSettings) -> AppearanceSettings) =
        onSettingsChange { current -> current.copy(appearance = transform(current.appearance)) }
    SettingsCard {
        SettingsValueRow(
            label = stringResource(R.string.settings_theme),
            value = stringResource(ThemePaletteLabels.getValue(appearance.palette)),
            modifier = Modifier.testTag("settings_theme_palette_row"),
            onClick = { paletteDialogVisible = true },
        )
        if (minimalist) {
            // Minimalist Black has no light variant: say so instead of offering a dead choice.
            if (settingsRowVisible(stringResource(R.string.settings_theme_mode))) ListItem(
                modifier = Modifier.clip(MaterialTheme.shapes.large).heightIn(min = settingsRowMinHeight()),
                colors = if (LocalSettingsCards.current) {
                    ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                } else ListItemDefaults.colors(),
                supportingContent = { Text(stringResource(R.string.settings_theme_always_dark)) },
            ) { Text(stringResource(R.string.settings_theme_mode)) }
        } else {
            SettingsValueRow(
                label = stringResource(R.string.settings_theme_mode),
                value = stringResource(ThemeModeLabels.getValue(appearance.mode)),
                modifier = Modifier.testTag("settings_theme_mode_row"),
                onClick = { modeDialogVisible = true },
            )
        }
        SettingsSwitchRow(
            label = stringResource(R.string.settings_theme_pure_black),
            checked = minimalist || appearance.pureBlack,
            modifier = Modifier.testTag("settings_theme_pure_black"),
            supporting = stringResource(
                if (minimalist) R.string.settings_theme_pure_black_included
                else R.string.settings_theme_pure_black_summary,
            ),
            enabled = !minimalist && appearance.mode != ThemeMode.Light,
        ) { checked -> update { it.copy(pureBlack = checked) } }
    }
    if (paletteDialogVisible) {
        val palettes = ThemePalette.entries
        SettingsSingleChoiceDialog(
            title = stringResource(R.string.settings_theme),
            options = palettes.map(ThemePaletteLabels::getValue),
            selectedOption = palettes.indexOf(appearance.palette),
            optionTestTags = palettes.map { "settings_theme_palette_" + it.name },
            onDismiss = { paletteDialogVisible = false },
        ) { index ->
            paletteDialogVisible = false
            update { it.copy(palette = palettes[index]) }
        }
    }
    if (modeDialogVisible) {
        val modes = ThemeMode.entries
        SettingsSingleChoiceDialog(
            title = stringResource(R.string.settings_theme_mode),
            options = modes.map(ThemeModeLabels::getValue),
            selectedOption = modes.indexOf(appearance.mode),
            optionTestTags = modes.map { "settings_theme_mode_" + it.name },
            onDismiss = { modeDialogVisible = false },
        ) { index ->
            modeDialogVisible = false
            update { it.copy(mode = modes[index]) }
        }
    }
}

@Composable
private fun GesturesSection(
    settings: GallerySettings,
    onSettingsChange: ((GallerySettings) -> GallerySettings) -> Unit,
) {
    var choice by rememberSaveable { mutableStateOf<GestureChoice?>(null) }
    // How photos and slideshows look; these used to sit under video playback.
    SettingsCard(stringResource(R.string.settings_card_viewer_display)) {
        SettingsSwitchRow(stringResource(R.string.settings_max_brightness), settings.playback.maximumBrightness) {
            onSettingsChange { current -> current.copy(playback = current.playback.copy(maximumBrightness = it)) }
        }
        SettingsSwitchRow(
            stringResource(R.string.settings_viewer_hdr_photos),
            settings.playback.viewerHdrPhotos,
            supporting = stringResource(R.string.settings_viewer_hdr_photos_summary),
        ) {
            onSettingsChange { current -> current.copy(playback = current.playback.copy(viewerHdrPhotos = it)) }
        }
        SettingsSwitchRow(
            stringResource(R.string.settings_slideshow_hdr_photos),
            settings.slideshow.hdrPhotos,
            supporting = stringResource(R.string.settings_slideshow_hdr_photos_summary),
        ) {
            onSettingsChange { current -> current.copy(slideshow = current.slideshow.copy(hdrPhotos = it)) }
        }
        SettingsSwitchRow(
            stringResource(R.string.settings_slideshow_mirror),
            settings.slideshow.mirrorToSharedView,
            supporting = stringResource(R.string.settings_slideshow_mirror_summary),
        ) {
            onSettingsChange { current -> current.copy(slideshow = current.slideshow.copy(mirrorToSharedView = it)) }
        }
    }
    SettingsCard(stringResource(R.string.settings_card_photo_gestures)) {
        SettingsSwitchRow(
            stringResource(R.string.settings_tap_sides),
            settings.gestures.tapSidesToChange,
            supporting = stringResource(R.string.settings_tap_sides_summary),
        ) {
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(tapSidesToChange = it)) }
        }
        SettingsSwitchRow(stringResource(R.string.settings_double_tap_zoom), settings.gestures.doubleTapZoom) {
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(doubleTapZoom = it)) }
        }
        SettingsSwitchRow(
            stringResource(R.string.settings_one_to_one_zoom),
            settings.gestures.oneToOneZoom,
            supporting = stringResource(R.string.settings_one_to_one_zoom_summary),
            enabled = settings.gestures.doubleTapZoom,
        ) {
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(oneToOneZoom = it)) }
        }
        SettingsSwitchRow(
            stringResource(R.string.settings_one_finger_zoom),
            settings.gestures.oneFingerZoom,
            supporting = stringResource(R.string.settings_one_finger_zoom_summary),
            // It starts where a double tap zooms, on a photo or in a part of a video.
            enabled = with(settings.gestures) {
                doubleTapZoom || VideoDoubleTapAction.Zoom in listOf(videoDoubleTapLeft, videoDoubleTapCenter, videoDoubleTapRight)
            },
        ) {
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(oneFingerZoom = it)) }
        }
        SettingsSwitchRow(stringResource(R.string.settings_pinch_zoom), settings.gestures.pinchZoom) {
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(pinchZoom = it)) }
        }
        SettingsSwitchRow(stringResource(R.string.settings_swipe_down), settings.gestures.swipeDownToClose) {
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(swipeDownToClose = it)) }
        }
        SettingsSwitchRow(stringResource(R.string.settings_swipe_up_details), settings.gestures.swipeUpForDetails) {
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(swipeUpForDetails = it)) }
        }
        SettingsSwitchRow(stringResource(R.string.settings_photo_brightness), settings.gestures.photoBrightness) {
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(photoBrightness = it)) }
        }
        SettingsSwitchRow(stringResource(R.string.settings_rotate_photos), settings.gestures.rotatePhotos) {
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(rotatePhotos = it)) }
        }
        SettingsSwitchRow(
            stringResource(R.string.settings_panoramas_fill_screen),
            settings.gestures.panoramasFillScreen,
            supporting = stringResource(R.string.settings_panoramas_fill_screen_summary),
        ) {
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(panoramasFillScreen = it)) }
        }
        SettingsSwitchRow(
            stringResource(R.string.settings_move_photo_past_edges),
            settings.gestures.movePhotoPastEdges,
            supporting = stringResource(R.string.settings_move_photo_past_edges_summary),
        ) {
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(movePhotoPastEdges = it)) }
        }
        SettingsValueRow(stringResource(R.string.settings_photo_zoom_limit), stringResource(R.string.settings_zoom_value, settings.gestures.photoMaxZoom.toInt()), kind = ValueRowKind.Cycle) {
            val next = when (settings.gestures.photoMaxZoom.toInt()) { 2 -> 4f; 4 -> 8f; else -> 2f }
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(photoMaxZoom = next)) }
        }
    }
    SettingsCard(stringResource(R.string.settings_card_video_gestures)) {
        SettingsSwitchRow(stringResource(R.string.settings_video_brightness), settings.gestures.videoBrightness) {
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(videoBrightness = it)) }
        }
        SettingsSwitchRow(stringResource(R.string.settings_video_volume), settings.gestures.videoVolume) {
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(videoVolume = it)) }
        }
        SettingsSwitchRow(
            stringResource(R.string.settings_video_tap_times),
            settings.gestures.videoTapTimesToSkip,
            supporting = stringResource(R.string.settings_video_tap_times_summary),
        ) {
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(videoTapTimesToSkip = it)) }
        }
        SettingsSwitchRow(
            stringResource(R.string.settings_video_drag_seek),
            settings.gestures.videoDragToSeek,
            supporting = stringResource(R.string.settings_video_drag_seek_summary),
        ) {
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(videoDragToSeek = it)) }
        }
        SettingsValueRow(stringResource(R.string.settings_video_zoom_limit), stringResource(R.string.settings_zoom_value, settings.gestures.videoMaxZoom.toInt()), kind = ValueRowKind.Cycle) {
            val next = when (settings.gestures.videoMaxZoom.toInt()) { 2 -> 4f; 4 -> 8f; else -> 2f }
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(videoMaxZoom = next)) }
        }
    }
    SettingsCard(stringResource(R.string.settings_card_video_hold)) {
        val gestures = settings.gestures
        SettingsValueRow(
            stringResource(R.string.settings_video_hold_left),
            stringResource(gestures.videoHoldLeft.labelRes()),
            Modifier.testTag("video_hold_left_row"),
        ) { choice = GestureChoice.HoldLeft }
        SettingsValueRow(
            stringResource(R.string.settings_video_hold_center),
            stringResource(gestures.videoHoldCenter.labelRes()),
            Modifier.testTag("video_hold_center_row"),
        ) { choice = GestureChoice.HoldCenter }
        SettingsValueRow(
            stringResource(R.string.settings_video_hold_right),
            stringResource(gestures.videoHoldRight.labelRes()),
            Modifier.testTag("video_hold_right_row"),
        ) { choice = GestureChoice.HoldRight }
        SettingsValueRow(
            stringResource(R.string.settings_video_fast_speed),
            stringResource(R.string.settings_video_fast_speed_value, formatSpeed(gestures.videoFastSpeed)),
            Modifier.testTag("video_fast_speed_row"),
        ) { choice = GestureChoice.FastSpeed }
        SettingsValueRow(
            stringResource(R.string.settings_slow_motion_drag),
            stringResource(gestures.slowMotionDragMode.labelRes()),
            Modifier.testTag("slow_motion_drag_row"),
        ) { choice = GestureChoice.DragMode }
        SettingsSwitchRow(
            stringResource(R.string.settings_video_fast_forward_audio),
            gestures.videoFastForwardAudio,
            Modifier.testTag("video_fast_forward_audio_switch"),
        ) {
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(videoFastForwardAudio = it)) }
        }
        SettingsSwitchRow(
            stringResource(R.string.settings_video_hold_live_speed),
            gestures.videoHoldLiveSpeed,
            Modifier.testTag("video_hold_live_speed_switch"),
            supporting = stringResource(R.string.settings_video_hold_live_speed_hint),
        ) {
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(videoHoldLiveSpeed = it)) }
        }
    }
    SettingsCard(stringResource(R.string.settings_card_video_double_tap)) {
        val gestures = settings.gestures
        SettingsValueRow(
            stringResource(R.string.settings_video_double_tap_left),
            stringResource(gestures.videoDoubleTapLeft.labelRes()),
            Modifier.testTag("video_double_tap_left_row"),
        ) { choice = GestureChoice.DoubleTapLeft }
        SettingsValueRow(
            stringResource(R.string.settings_video_double_tap_center),
            stringResource(gestures.videoDoubleTapCenter.labelRes()),
            Modifier.testTag("video_double_tap_center_row"),
        ) { choice = GestureChoice.DoubleTapCenter }
        SettingsValueRow(
            stringResource(R.string.settings_video_double_tap_right),
            stringResource(gestures.videoDoubleTapRight.labelRes()),
            Modifier.testTag("video_double_tap_right_row"),
        ) { choice = GestureChoice.DoubleTapRight }
        SettingsValueRow(stringResource(R.string.settings_skip_seconds), pluralStringResource(R.plurals.settings_seconds, gestures.videoSkipSeconds.toInt(), gestures.videoSkipSeconds), kind = ValueRowKind.Cycle) {
            val next = when (gestures.videoSkipSeconds) { 5 -> 10; 10 -> 15; 15 -> 30; else -> 5 }
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(videoSkipSeconds = next)) }
        }
        SettingsSwitchRow(
            stringResource(R.string.settings_video_two_finger_play_pause),
            gestures.videoTwoFingerPlayPause,
            Modifier.testTag("video_two_finger_play_pause_switch"),
        ) {
            onSettingsChange { current -> current.copy(gestures = current.gestures.copy(videoTwoFingerPlayPause = it)) }
        }
    }
    GestureChoiceDialog(choice, settings.gestures, onSettingsChange) { choice = null }
}

private enum class GestureChoice { HoldLeft, HoldCenter, HoldRight, FastSpeed, DragMode, DoubleTapLeft, DoubleTapCenter, DoubleTapRight }

private class GestureOption(
    val tag: String,
    @StringRes val label: Int?,
    @StringRes val supporting: Int?,
    val selected: Boolean,
    /** Set for the fast-speed options, which show the speed instead of a string of their own. */
    val speed: Float? = null,
    val apply: (GestureSettings) -> GestureSettings,
)

/** The radio dialog behind each hold, double-tap, speed and slide row of the video gestures cards. */
@Composable
private fun GestureChoiceDialog(
    choice: GestureChoice?,
    gestures: GestureSettings,
    onSettingsChange: ((GallerySettings) -> GallerySettings) -> Unit,
    onDismiss: () -> Unit,
) {
    if (choice == null) return
    val (tag, titleRes, options) = when (choice) {
        GestureChoice.HoldLeft -> Triple("video_hold_left", R.string.settings_video_hold_left, holdOptions("video_hold_left", gestures.videoHoldLeft) { g, a -> g.copy(videoHoldLeft = a) })
        GestureChoice.HoldCenter -> Triple("video_hold_center", R.string.settings_video_hold_center, holdOptions("video_hold_center", gestures.videoHoldCenter) { g, a -> g.copy(videoHoldCenter = a) })
        GestureChoice.HoldRight -> Triple("video_hold_right", R.string.settings_video_hold_right, holdOptions("video_hold_right", gestures.videoHoldRight) { g, a -> g.copy(videoHoldRight = a) })
        GestureChoice.DoubleTapLeft -> Triple("video_double_tap_left", R.string.settings_video_double_tap_left, doubleTapOptions("video_double_tap_left", gestures.videoDoubleTapLeft) { g, a -> g.copy(videoDoubleTapLeft = a) })
        GestureChoice.DoubleTapCenter -> Triple("video_double_tap_center", R.string.settings_video_double_tap_center, doubleTapOptions("video_double_tap_center", gestures.videoDoubleTapCenter) { g, a -> g.copy(videoDoubleTapCenter = a) })
        GestureChoice.DoubleTapRight -> Triple("video_double_tap_right", R.string.settings_video_double_tap_right, doubleTapOptions("video_double_tap_right", gestures.videoDoubleTapRight) { g, a -> g.copy(videoDoubleTapRight = a) })
        GestureChoice.FastSpeed -> Triple(
            "video_fast_speed",
            R.string.settings_video_fast_speed,
            GestureSettings.VideoFastSpeeds.map { speed ->
                GestureOption(
                    tag = "video_fast_speed_" + speed.toString().replace('.', '_'),
                    label = null,
                    supporting = null,
                    selected = gestures.videoFastSpeed == speed,
                    speed = speed,
                    apply = { it.copy(videoFastSpeed = speed) },
                )
            },
        )
        GestureChoice.DragMode -> Triple(
            "slow_motion_drag",
            R.string.settings_slow_motion_drag,
            SlowMotionDragMode.entries.map { mode ->
                GestureOption(
                    tag = "slow_motion_drag_" + mode.name,
                    label = mode.labelRes(),
                    supporting = mode.supportingRes(),
                    selected = gestures.slowMotionDragMode == mode,
                    apply = { it.copy(slowMotionDragMode = mode) },
                )
            },
        )
    }
    AlertDialog(
        modifier = Modifier.testTag(tag + "_dialog"),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(titleRes)) },
        text = {
            Column {
                options.forEach { option ->
                    val label = if (option.label != null) {
                        stringResource(option.label)
                    } else {
                        stringResource(R.string.settings_video_fast_speed_value, formatSpeed(option.speed ?: 0f))
                    }
                    Row(
                        Modifier.fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable {
                                onSettingsChange { current -> current.copy(gestures = option.apply(current.gestures)) }
                                onDismiss()
                            }
                            .testTag(option.tag),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = option.selected, onClick = null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(label)
                            if (option.supporting != null) {
                                Text(
                                    stringResource(option.supporting),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

private fun holdOptions(
    tag: String,
    current: VideoHoldAction,
    set: (GestureSettings, VideoHoldAction) -> GestureSettings,
) = VideoHoldAction.entries.map { action ->
    GestureOption(tag + "_" + action.name, action.labelRes(), null, current == action) { set(it, action) }
}

private fun doubleTapOptions(
    tag: String,
    current: VideoDoubleTapAction,
    set: (GestureSettings, VideoDoubleTapAction) -> GestureSettings,
) = VideoDoubleTapAction.entries.map { action ->
    GestureOption(tag + "_" + action.name, action.labelRes(), null, current == action) { set(it, action) }
}

@StringRes
private fun VideoHoldAction.labelRes(): Int = when (this) {
    VideoHoldAction.None -> R.string.settings_video_action_none
    VideoHoldAction.SlowMotion -> R.string.settings_video_action_slow_motion
    VideoHoldAction.FastForward -> R.string.settings_video_action_fast_forward
    VideoHoldAction.FastRewind -> R.string.settings_video_action_fast_rewind
}

@StringRes
private fun VideoDoubleTapAction.labelRes(): Int = when (this) {
    VideoDoubleTapAction.None -> R.string.settings_video_action_none
    VideoDoubleTapAction.Zoom -> R.string.settings_video_action_zoom
    VideoDoubleTapAction.SeekBack -> R.string.settings_video_action_skip_back
    VideoDoubleTapAction.SeekForward -> R.string.settings_video_action_skip_forward
    VideoDoubleTapAction.PlayPause -> R.string.settings_video_action_play_pause
}

@StringRes
private fun SlowMotionDragMode.labelRes(): Int = when (this) {
    SlowMotionDragMode.Shuttle -> R.string.settings_slow_motion_drag_shuttle
    SlowMotionDragMode.Scrub -> R.string.settings_slow_motion_drag_scrub
}

@StringRes
private fun SlowMotionDragMode.supportingRes(): Int = when (this) {
    SlowMotionDragMode.Shuttle -> R.string.settings_slow_motion_drag_shuttle_hint
    SlowMotionDragMode.Scrub -> R.string.settings_slow_motion_drag_scrub_hint
}

/** "1.5" or "2" in the user's decimal format. */
private fun formatSpeed(speed: Float): String =
    NumberFormat.getInstance().apply { maximumFractionDigits = 1; minimumFractionDigits = 0 }.format(speed)

@Composable
internal fun GesturesSettingsTestContent(
    settings: GallerySettings,
    onSettingsChange: ((GallerySettings) -> GallerySettings) -> Unit,
) {
    Column { GesturesSection(settings, onSettingsChange) }
}

/** True on a foldable, and on any other device once the app has been shown on two different screens. */
@Composable
private fun hasSeveralGridScreens(thumbnails: ThumbnailSettings): Boolean {
    val context = LocalContext.current
    val folds = remember(context) {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE)
    }
    return folds || thumbnails.gridScreens.size > 1
}

@Composable
private fun ThumbnailsSection(
    settings: GallerySettings,
    hiddenMemoryCards: HiddenMemoryCardsRow?,
    onSettingsChange: ((GallerySettings) -> GallerySettings) -> Unit,
) {
    SettingsCard {
        SettingsSwitchRow(
            stringResource(R.string.settings_feature_photos),
            settings.thumbnails.featurePhotos,
            supporting = stringResource(R.string.settings_feature_photos_summary),
        ) {
            onSettingsChange { current -> current.copy(thumbnails = current.thumbnails.copy(featurePhotos = it)) }
        }
        SettingsSwitchRow(
            stringResource(R.string.settings_show_memories),
            settings.thumbnails.showMemories,
            supporting = stringResource(R.string.settings_show_memories_summary),
            modifier = Modifier.testTag("settings_show_memories"),
        ) {
            onSettingsChange { current -> current.copy(thumbnails = current.thumbnails.copy(showMemories = it)) }
        }
        if (hiddenMemoryCards != null && hiddenMemoryCards.count > 0) {
            SettingsActionRow(
                GalleryIcons.VisibilityOff,
                stringResource(R.string.settings_hidden_memories),
                modifier = Modifier.testTag("settings_hidden_memories"),
                summary = pluralStringResource(R.plurals.settings_hidden_memories_count, hiddenMemoryCards.count, hiddenMemoryCards.count),
                onClick = hiddenMemoryCards.onShowAgain,
            )
        }
        SettingsSwitchRow(
            stringResource(R.string.settings_whole_photos),
            !settings.thumbnails.cropToFill,
            supporting = stringResource(com.librestatic.lightforge.core.designsystem.R.string.media_tile_whole_supporting),
            modifier = Modifier.testTag("settings_whole_photos"),
        ) {
            onSettingsChange { current -> current.copy(thumbnails = current.thumbnails.copy(cropToFill = !it)) }
        }
        SettingsSwitchRow(stringResource(R.string.settings_animate_media), settings.thumbnails.animateMedia) {
            onSettingsChange { current -> current.copy(thumbnails = current.thumbnails.copy(animateMedia = it)) }
        }
        SettingsSwitchRow(stringResource(R.string.settings_show_duration), settings.thumbnails.showVideoDuration) {
            onSettingsChange { current -> current.copy(thumbnails = current.thumbnails.copy(showVideoDuration = it)) }
        }
        SettingsSwitchRow(stringResource(R.string.settings_show_file_type), settings.thumbnails.showFileType) {
            onSettingsChange { current -> current.copy(thumbnails = current.thumbnails.copy(showFileType = it)) }
        }
        SettingsSwitchRow(stringResource(R.string.settings_mark_favorites), settings.thumbnails.markFavorites) {
            onSettingsChange { current -> current.copy(thumbnails = current.thumbnails.copy(markFavorites = it)) }
        }
        SettingsSwitchRow(
            stringResource(R.string.settings_tile_details),
            settings.thumbnails.showTileDetails,
            supporting = stringResource(R.string.settings_tile_details_summary),
            modifier = Modifier.testTag("settings_tile_details"),
        ) {
            onSettingsChange { current -> current.copy(thumbnails = current.thumbnails.copy(showTileDetails = it)) }
        }
        val screen = LocalGridScreen.current
        val severalScreens = hasSeveralGridScreens(settings.thumbnails)
        if (severalScreens) SettingsSwitchRow(
            stringResource(R.string.settings_grid_columns_per_screen),
            settings.thumbnails.gridColumnsPerScreen,
            supporting = stringResource(R.string.settings_grid_columns_per_screen_summary),
            modifier = Modifier.testTag("settings_grid_columns_per_screen"),
        ) {
            onSettingsChange { current -> current.copy(thumbnails = current.thumbnails.withColumnsPerScreen(it, screen)) }
        }
        val columns = settings.thumbnails.columnsOn(screen)
        val onThisScreen = severalScreens && settings.thumbnails.gridColumnsPerScreen
        SettingsValueRow(
            stringResource(if (onThisScreen) R.string.settings_grid_columns_this_screen else R.string.settings_grid_columns),
            if (columns == AutoGridColumns) stringResource(R.string.settings_grid_columns_auto) else columns.toString(),
            kind = ValueRowKind.Cycle,
        ) {
            // Automatic -> Min..Max (the same range pinch-to-zoom stores) -> Automatic.
            val next = when {
                columns == AutoGridColumns -> MinGridColumns
                columns >= MaxGridColumns -> AutoGridColumns
                else -> columns + 1
            }
            onSettingsChange { current -> current.copy(thumbnails = current.thumbnails.withColumnsOn(screen, next)) }
        }
        val spacing = settings.thumbnails.spacing
        SettingsValueRow(
            stringResource(R.string.settings_grid_spacing),
            stringResource(
                when (spacing) {
                    GridSpacing.None -> R.string.settings_grid_spacing_none
                    GridSpacing.Small -> R.string.settings_grid_spacing_small
                    GridSpacing.Medium -> R.string.settings_grid_spacing_medium
                    GridSpacing.Large -> R.string.settings_grid_spacing_large
                },
            ),
            modifier = Modifier.testTag("settings_grid_spacing"),
            kind = ValueRowKind.Cycle,
        ) {
            val next = GridSpacing.entries[(spacing.ordinal + 1) % GridSpacing.entries.size]
            onSettingsChange { current -> current.copy(thumbnails = current.thumbnails.copy(spacing = next)) }
        }
        SettingsSwitchRow(
            stringResource(R.string.settings_rounded_corners),
            settings.thumbnails.roundedCorners,
            supporting = stringResource(R.string.settings_rounded_corners_summary),
            modifier = Modifier.testTag("settings_rounded_corners"),
        ) {
            onSettingsChange { current -> current.copy(thumbnails = current.thumbnails.copy(roundedCorners = it)) }
        }
    }
}

@Composable
private fun OperationsSection(
    settings: GallerySettings,
    onSettingsChange: ((GallerySettings) -> GallerySettings) -> Unit,
) {
    SettingsCard {
        val start = settings.operations.startScreen
        SettingsValueRow(
            stringResource(R.string.settings_start_screen),
            stringResource(
                when (start) {
                    StartScreen.Photos -> R.string.settings_start_screen_photos
                    StartScreen.Albums -> R.string.settings_start_screen_albums
                    StartScreen.Folders -> R.string.settings_start_screen_folders
                },
            ),
            modifier = Modifier.testTag("settings_start_screen_row"),
            kind = ValueRowKind.Cycle,
        ) {
            val next = StartScreen.entries[(start.ordinal + 1) % StartScreen.entries.size]
            onSettingsChange { current -> current.copy(operations = current.operations.copy(startScreen = next)) }
        }
        SettingsSwitchRow(stringResource(R.string.settings_share_sanitized), settings.operations.shareWithoutLocationByDefault) {
            onSettingsChange { current -> current.copy(operations = current.operations.copy(shareWithoutLocationByDefault = it)) }
        }
        SettingsSwitchRow(stringResource(R.string.settings_keep_modified), settings.operations.keepLastModifiedWhenPossible) {
            onSettingsChange { current -> current.copy(operations = current.operations.copy(keepLastModifiedWhenPossible = it)) }
        }
        SettingsSwitchRow(
            label = stringResource(R.string.settings_save_edits_in_background),
            checked = settings.operations.saveEditsInBackground,
            supporting = stringResource(R.string.settings_save_edits_in_background_summary),
            modifier = Modifier.testTag("settings_save_edits_in_background"),
        ) {
            onSettingsChange { current -> current.copy(operations = current.operations.copy(saveEditsInBackground = it)) }
        }
        SettingsSwitchRow(stringResource(R.string.settings_skip_confirmation), settings.operations.skipAppDeleteConfirmation) {
            onSettingsChange { current -> current.copy(operations = current.operations.copy(skipAppDeleteConfirmation = it)) }
        }
    }
}

/** One switch per dismissible warning: on means the warning is shown. */
@Composable
private fun WarningsSection(
    settings: GallerySettings,
    onSettingsChange: ((GallerySettings) -> GallerySettings) -> Unit,
) {
    val dismissed = settings.operations.dismissedWarnings
    SettingsCard {
        DismissibleWarning.entries.forEach { warning ->
            SettingsSwitchRow(
                label = stringResource(warning.settingsLabel()),
                checked = warning !in dismissed,
                supporting = stringResource(warning.settingsSupporting()),
                modifier = Modifier.testTag("settings-warning-${warning.key}"),
            ) { shown ->
                onSettingsChange { current ->
                    val updated = if (shown) current.operations.dismissedWarnings - warning
                    else current.operations.dismissedWarnings + warning
                    current.copy(operations = current.operations.copy(dismissedWarnings = updated))
                }
            }
        }
    }
    if (dismissed.isNotEmpty()) {
        SettingsActionRow(
            icon = GalleryIcons.History,
            label = stringResource(R.string.settings_warnings_show_all),
            modifier = Modifier.testTag("settings-warnings-show-all"),
        ) {
            onSettingsChange { current ->
                current.copy(operations = current.operations.copy(dismissedWarnings = emptySet()))
            }
        }
    }
}

private fun DismissibleWarning.settingsLabel() = when (this) {
    DismissibleWarning.VirtualCropShare -> R.string.settings_warning_virtual_crop
    DismissibleWarning.VirtualCropPortableExport -> R.string.settings_warning_virtual_crop_portable
}

private fun DismissibleWarning.settingsSupporting() = when (this) {
    DismissibleWarning.VirtualCropShare -> R.string.settings_warning_virtual_crop_supporting
    DismissibleWarning.VirtualCropPortableExport -> R.string.settings_warning_virtual_crop_portable_supporting
}

@Composable
private fun SecuritySection(
    settings: GallerySettings,
    onSettingsChange: ((GallerySettings) -> GallerySettings) -> Unit,
    protectHiddenItemsAvailable: Boolean = false,
) {
    val context = LocalContext.current
    var lockUnavailable by remember { mutableStateOf(false) }
    // Both locks authenticate with biometrics or the device credential. Without either, enabling a
    // lock would only lock the user out (or silently block deletes), so refuse and explain.
    fun canAuthenticate() = BiometricManager.from(context).canAuthenticate(
        BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
    ) == BiometricManager.BIOMETRIC_SUCCESS
    if (lockUnavailable) {
        AlertDialog(
            onDismissRequest = { lockUnavailable = false },
            title = { Text(stringResource(R.string.settings_lock_unavailable_title)) },
            text = { Text(stringResource(R.string.settings_lock_unavailable_body)) },
            confirmButton = { TextButton(onClick = { lockUnavailable = false }) { Text(stringResource(R.string.settings_lock_unavailable_ok)) } },
        )
    }
    SettingsCard {
        SettingsSwitchRow(stringResource(R.string.settings_app_lock), settings.security.appLockEnabled) {
            if (it && !canAuthenticate()) lockUnavailable = true
            else onSettingsChange { current -> current.copy(security = current.security.copy(appLockEnabled = it)) }
        }
        SettingsSwitchRow(stringResource(R.string.settings_destructive_lock), settings.security.destructiveActionLockEnabled) {
            if (it && !canAuthenticate()) lockUnavailable = true
            else onSettingsChange { current -> current.copy(security = current.security.copy(destructiveActionLockEnabled = it)) }
        }
        if (protectHiddenItemsAvailable) {
            SettingsSwitchRow(
                label = stringResource(R.string.settings_protect_hidden_items),
                checked = settings.security.protectHiddenItems,
                supporting = stringResource(R.string.settings_protect_hidden_items_supporting),
                modifier = Modifier.testTag("settings-protect-hidden-items"),
            ) { on -> onSettingsChange { current -> current.copy(security = current.security.copy(protectHiddenItems = on)) } }
        }
        SettingsSwitchRow(
            label = stringResource(R.string.settings_save_search_history),
            checked = settings.security.saveSearchHistory,
            supporting = stringResource(R.string.settings_save_search_history_supporting),
            modifier = Modifier.testTag("settings-save-search-history"),
        ) { on -> onSettingsChange { current -> current.copy(security = current.security.copy(saveSearchHistory = on)) } }
        SettingsSwitchRow(
            label = stringResource(R.string.settings_private_album_shortcut),
            checked = settings.security.privateAlbumShortcut,
            supporting = stringResource(R.string.settings_private_album_shortcut_supporting),
            modifier = Modifier.testTag("settings-private-album-shortcut"),
        ) { on -> onSettingsChange { current -> current.copy(security = current.security.copy(privateAlbumShortcut = on)) } }
        SettingsValueRow(stringResource(R.string.settings_relock_timeout), stringResource(R.string.settings_minutes, settings.security.relockTimeoutMinutes), kind = ValueRowKind.Cycle) {
            val next = when (settings.security.relockTimeoutMinutes) { 0 -> 1; 1 -> 5; 5 -> 15; else -> 0 }
            onSettingsChange { current -> current.copy(security = current.security.copy(relockTimeoutMinutes = next)) }
        }
    }
}

@Composable
private fun BackupSection(
    onExportSettings: () -> Unit,
    onImportSettings: () -> Unit,
    onResetSettings: () -> Unit,
    onLocalBackup: (() -> Unit)?,
    onRemoteBackup: (() -> Unit)?,
    onRemoteAlbums: (() -> Unit)?,
    onOwnSync: (() -> Unit)?,
    onOfflinePlaces: (() -> Unit)?,
    onLocalSharing: (() -> Unit)?,
) {
    SettingsCard {
        if (onLocalSharing != null) SettingsActionRow(GalleryIcons.Share, stringResource(R.string.local_sharing_entry), Modifier.testTag("settings-local-sharing"), stringResource(R.string.backup_summary_local_sharing), onClick = onLocalSharing)
        if (onOwnSync != null) SettingsActionRow(GalleryIcons.Link, stringResource(R.string.own_sync_entry), Modifier.testTag("settings-own-sync"), stringResource(R.string.backup_summary_own_sync), onClick = onOwnSync)
        if (onOfflinePlaces != null) SettingsActionRow(GalleryIcons.Place, stringResource(R.string.offline_places_entry), Modifier.testTag("settings-offline-places"), stringResource(R.string.backup_summary_offline_places), onClick = onOfflinePlaces)
        if (onRemoteBackup != null) SettingsActionRow(GalleryIcons.Archive, stringResource(R.string.remote_backup_entry), Modifier.testTag("settings-remote-backup"), stringResource(R.string.backup_summary_remote_backup), onClick = onRemoteBackup)
        if (onRemoteAlbums != null) SettingsActionRow(GalleryIcons.Server, stringResource(R.string.remote_albums_entry), Modifier.testTag("settings-remote-albums"), stringResource(R.string.backup_summary_remote_albums), onClick = onRemoteAlbums)
        if (onLocalBackup != null) SettingsActionRow(GalleryIcons.Folder, stringResource(R.string.local_backup_title), Modifier.testTag("settings-local-backup"), stringResource(R.string.backup_summary_local_backup), onClick = onLocalBackup)
    }
    SettingsCard {
        SettingsActionRow(GalleryIcons.Share, stringResource(R.string.settings_export), summary = stringResource(R.string.backup_summary_export), onClick = onExportSettings)
        SettingsActionRow(GalleryIcons.Download, stringResource(R.string.settings_import), summary = stringResource(R.string.backup_summary_import), onClick = onImportSettings)
    }
    SettingsCard {
        SettingsActionRow(GalleryIcons.History, stringResource(R.string.settings_reset), summary = stringResource(R.string.backup_summary_reset), destructive = true, onClick = onResetSettings)
    }
}

/**
 * Navigation/action row: a headline with optional supporting text, never a bare button. A
 * [destructive] row colors its headline with the error role.
 */
@Composable
internal fun SettingsActionRow(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    if (!settingsRowVisible(label)) return
    ListItem(
        onClick = onClick,
        modifier = modifier.settingsSearchTarget(label).fillMaxWidth().clip(MaterialTheme.shapes.large).heightIn(min = settingsRowMinHeight()),
        colors = if (LocalSettingsCards.current) {
            ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
        } else ListItemDefaults.colors(),
        leadingContent = {
            Box(
                Modifier.size(40.dp).background(
                    if (destructive) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                    CircleShape,
                ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = if (destructive) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        },
        supportingContent = summary?.let { { Text(it) } },
        trailingContent = {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        },
    ) { Text(label, color = if (destructive) MaterialTheme.colorScheme.error else androidx.compose.material3.LocalContentColor.current) }
}

@Composable
private fun AiAnalysisSection(
    settings: GallerySettings,
    onSettingsChange: ((GallerySettings) -> GallerySettings) -> Unit,
    state: FaceAnalysisUiState,
    onEnable: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onAnalyzeAll: () -> Unit,
    onDelete: () -> Unit,
    onDeleteRequested: () -> Unit,
    petCollectionsEnabled: Boolean,
    petAnalysisState: FaceAnalysisUiState,
    onPetIdentity: (() -> Unit)?,
    petIdentity: PetIdentitySettingsUi,
    onPetCollectionsEnabledChange: (Boolean) -> Unit,
    onHideDogResults: () -> Unit,
    onHideCatResults: () -> Unit,
    onRestorePetResults: () -> Unit,
    peopleAnalysisEnabled: Boolean,
    contentAnalysisEnabled: Boolean,
    localAnalysisEnabled: Boolean,
    onAllAnalysisEnabledChange: (Boolean) -> Unit,
    onPeopleAnalysisEnabledChange: (Boolean) -> Unit,
    onContentAnalysisEnabledChange: (Boolean) -> Unit,
    cleanupAnalysisEnabled: Boolean,
    onCleanupAnalysisEnabledChange: (Boolean) -> Unit,
    qrCodeSwitch: QrCodeSwitch?,
    semanticModels: SemanticModelSettingsUiState,
    onSemanticEnabledChange: (Boolean) -> Unit,
    onSemanticDownload: (String) -> Unit,
    onSemanticCancelDownload: (String) -> Unit,
    onSemanticActivate: (String, Boolean) -> Unit,
    onSemanticDelete: (String) -> Unit,
    onSemanticDeleteAll: () -> Unit,
    onSemanticAutomaticSelection: () -> Unit,
    showHeader: Boolean,
) {
    val petCollectionsLabel = stringResource(R.string.pet_collections_enable)
    // Children stay tappable while the master is off (tapping one turns the master back on),
    // but read as disabled so the master's state is obvious.
    val childModifier = Modifier.alpha(if (localAnalysisEnabled) 1f else DisabledChildAlpha)
    // Among search results only the matching rows are drawn, without the page's explanations.
    val searchResult = LocalSettingsFilter.current != null
    if (showHeader && !searchResult) Text(
        stringResource(R.string.face_analysis_title),
        style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.semantics { heading() },
    )
    if (!searchResult) {
        Text(stringResource(R.string.local_analysis_privacy), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.local_analysis_servers), style = MaterialTheme.typography.bodyMedium)
    }
    SettingsValueRow(
        stringResource(R.string.local_analysis_minimum_battery),
        stringResource(
            R.string.local_analysis_battery_percent,
            settings.analysis.fullAnalysisMinimumBatteryPercent,
        ),
        kind = ValueRowKind.Cycle,
    ) {
        val next = when (settings.analysis.fullAnalysisMinimumBatteryPercent) {
            20 -> 30
            30 -> 40
            40 -> 50
            else -> 20
        }
        onSettingsChange { current ->
            current.copy(
                analysis = current.analysis.copy(fullAnalysisMinimumBatteryPercent = next),
            )
        }
    }
    if (!searchResult) Text(
        stringResource(R.string.local_analysis_minimum_battery_summary),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    SettingsSwitchRow(
        stringResource(R.string.model_downloads_mobile_data),
        settings.analysis.modelDownloadsOnMobileData,
        modifier = Modifier.testTag("model_downloads_mobile_data_switch"),
    ) { allowed ->
        onSettingsChange { current ->
            current.copy(analysis = current.analysis.copy(modelDownloadsOnMobileData = allowed))
        }
    }
    if (!searchResult) Text(
        stringResource(R.string.model_downloads_mobile_data_summary),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    SettingsSwitchRow(
        stringResource(R.string.show_library_status),
        settings.analysis.showLibraryStatus,
        modifier = Modifier.testTag("show_library_status_switch"),
        supporting = stringResource(R.string.show_library_status_summary),
    ) { shown ->
        onSettingsChange { current ->
            current.copy(analysis = current.analysis.copy(showLibraryStatus = shown))
        }
    }
    val featureSwitches: @Composable () -> Unit = {
        SettingsSwitchRow(
            stringResource(R.string.local_analysis_master),
            localAnalysisEnabled,
            modifier = Modifier.testTag("local_analysis_master_switch"),
            onCheckedChange = onAllAnalysisEnabledChange,
        )
        if (!searchResult) Text(
            stringResource(R.string.local_analysis_master_summary),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!searchResult) Text(stringResource(R.string.local_analysis_features), style = MaterialTheme.typography.titleLarge)
        SettingsSwitchRow(
            stringResource(R.string.local_analysis_people),
            peopleAnalysisEnabled,
            modifier = childModifier.testTag("people_analysis_switch"),
            onCheckedChange = onPeopleAnalysisEnabledChange,
        )
        if (!searchResult) Text(stringResource(R.string.local_analysis_people_summary), style = MaterialTheme.typography.bodySmall, modifier = childModifier)
        SettingsSwitchRow(
            stringResource(R.string.local_analysis_content),
            contentAnalysisEnabled,
            modifier = childModifier.testTag("content_analysis_switch"),
            onCheckedChange = onContentAnalysisEnabledChange,
        )
        if (!searchResult) Text(stringResource(R.string.local_analysis_content_summary), style = MaterialTheme.typography.bodySmall, modifier = childModifier)
        SettingsSwitchRow(
            stringResource(R.string.local_analysis_cleanup),
            cleanupAnalysisEnabled,
            modifier = childModifier.testTag("cleanup_analysis_switch"),
            onCheckedChange = onCleanupAnalysisEnabledChange,
        )
        if (!searchResult) Text(stringResource(R.string.local_analysis_cleanup_summary), style = MaterialTheme.typography.bodySmall, modifier = childModifier)
        qrCodeSwitch?.let { qr ->
            SettingsSwitchRow(
                stringResource(R.string.local_analysis_qr),
                qr.enabled,
                modifier = childModifier.testTag("qr_analysis_switch"),
                onCheckedChange = qr.onChange,
            )
            if (!searchResult) Text(stringResource(R.string.local_analysis_qr_summary), style = MaterialTheme.typography.bodySmall, modifier = childModifier)
        }
        SettingsSwitchRow(
            petCollectionsLabel,
            petCollectionsEnabled,
            modifier = childModifier.testTag("pet_collections_switch"),
            onCheckedChange = onPetCollectionsEnabledChange,
        )
        if (!searchResult) Text(stringResource(R.string.pet_collections_no_identity), style = MaterialTheme.typography.bodySmall, modifier = childModifier)
    }
    if (searchResult) {
        featureSwitches()
        // The rest of the page (smart search files, progress, results) is reached by opening it.
        return
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(Modifier.padding(GallerySpacing.Lg), verticalArrangement = Arrangement.spacedBy(GallerySpacing.Md)) {
            featureSwitches()
        }
    }
    SemanticModelsSection(
        state = semanticModels,
        switchModifier = childModifier,
        onEnabledChange = onSemanticEnabledChange,
        onDownload = onSemanticDownload,
        onCancelDownload = onSemanticCancelDownload,
        onActivate = onSemanticActivate,
        onDelete = onSemanticDelete,
        onDeleteAll = onSemanticDeleteAll,
        onAutomaticSelection = onSemanticAutomaticSelection,
    )

    Text(stringResource(R.string.face_analysis_title), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.face_analysis_no_identity), color = MaterialTheme.colorScheme.primary)
    if (!peopleAnalysisEnabled) {
        GalleryExpressiveButton(onClick = onEnable) { Text(stringResource(R.string.face_analysis_enable)) }
    } else {
        AnalysisProgressBlock(
            progress = state.progress,
            paused = state.paused,
            preparing = state.status == AnalysisStatus.Running || state.status == AnalysisStatus.Ready,
            tag = "face_analysis_progress",
        )
        SettingsActionRow(
            icon = if (state.paused) GalleryIcons.Play else GalleryIcons.Pause,
            label = stringResource(if (state.paused) R.string.face_analysis_resume else R.string.face_analysis_pause),
            summary = stringResource(if (state.paused) R.string.face_analysis_resume_summary else R.string.face_analysis_pause_summary),
            onClick = if (state.paused) onResume else onPause,
        )
        SettingsActionRow(
            icon = GalleryIcons.Analyze,
            label = stringResource(R.string.face_analysis_all),
            summary = stringResource(R.string.face_analysis_all_requirements),
            onClick = onAnalyzeAll,
        )
        SettingsActionRow(
            icon = GalleryIcons.Trash,
            label = stringResource(R.string.face_analysis_delete),
            summary = stringResource(R.string.face_analysis_delete_summary),
            destructive = true,
            onClick = onDeleteRequested,
        )
    }
    Text(stringResource(R.string.pet_collections_title), style = MaterialTheme.typography.titleLarge)
    if (!petCollectionsEnabled) {
        Text(stringResource(R.string.pet_collections_no_identity), color = MaterialTheme.colorScheme.primary)
        GalleryExpressiveButton(onClick = { onPetCollectionsEnabledChange(true) }) { Text(stringResource(R.string.pet_collections_enable)) }
    } else {
        AnalysisProgressBlock(
            progress = petAnalysisState.progress,
            paused = petAnalysisState.paused,
            preparing = petAnalysisState.status == AnalysisStatus.Running || petAnalysisState.status == AnalysisStatus.Ready,
            tag = "pet_analysis_progress",
        )
        if (onPetIdentity != null) {
            SettingsActionRow(
                icon = GalleryIcons.Pet,
                label = stringResource(R.string.pet_identity_entry),
                summary = petIdentitySummary(petIdentity),
                modifier = Modifier.testTag("settings-pet-identity"),
                onClick = onPetIdentity,
            )
        }
        SettingsActionRow(GalleryIcons.Pet, stringResource(R.string.pet_hide_dog), summary = stringResource(R.string.pet_hide_dog_summary), onClick = onHideDogResults)
        SettingsActionRow(GalleryIcons.Pet, stringResource(R.string.pet_hide_cat), summary = stringResource(R.string.pet_hide_cat_summary), onClick = onHideCatResults)
        SettingsActionRow(GalleryIcons.History, stringResource(R.string.pet_restore), summary = stringResource(R.string.pet_restore_summary), onClick = onRestorePetResults)
    }
}

private const val DisabledChildAlpha = 0.38f

@Composable
private fun SemanticModelsSection(
    state: SemanticModelSettingsUiState,
    switchModifier: Modifier = Modifier,
    onEnabledChange: (Boolean) -> Unit,
    onDownload: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onActivate: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onDeleteAll: () -> Unit,
    onAutomaticSelection: () -> Unit,
) {
    var activateModel by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteModel by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDeleteAll by rememberSaveable { mutableStateOf(false) }
    Text(stringResource(R.string.semantic_settings_title), style = MaterialTheme.typography.titleLarge)
    SettingsSwitchRow(
        stringResource(R.string.semantic_settings_enabled),
        state.enabled,
        modifier = switchModifier.testTag("semantic_search_switch"),
        onCheckedChange = onEnabledChange,
    )
    Text(stringResource(R.string.semantic_settings_privacy), style = MaterialTheme.typography.bodySmall)
    val active = state.models.firstOrNull { it.active }
    val building = state.models.firstOrNull { it.id == state.buildingModelId }
    Text(
        when {
            active != null -> stringResource(R.string.semantic_settings_active, active.name, active.version)
            building != null -> stringResource(R.string.semantic_settings_preparing, building.name, building.version)
            else -> stringResource(R.string.semantic_settings_no_active)
        },
        style = MaterialTheme.typography.bodyMedium,
    )
    state.indexError?.let {
        Text(stringResource(R.string.semantic_index_error), color = MaterialTheme.colorScheme.error)
    }
    if (!state.automaticSelection) {
        OutlinedButton(onClick = onAutomaticSelection) { Text(stringResource(R.string.semantic_settings_automatic)) }
    }
    state.models.forEach { model ->
        Surface(
            color = if (model.active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = if (model.active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth().testTag("semantic_model_${model.id}"),
        ) {
            Column(Modifier.padding(GallerySpacing.Lg), verticalArrangement = Arrangement.spacedBy(GallerySpacing.Sm)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(model.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        when {
                            model.active -> stringResource(R.string.semantic_model_active)
                            state.buildingModelId == model.id -> stringResource(R.string.semantic_model_building)
                            model.compatibility == SemanticModelCompatibilityUi.Recommended -> stringResource(R.string.semantic_model_recommended)
                            model.compatibility == SemanticModelCompatibilityUi.Unsupported -> stringResource(R.string.semantic_model_unsupported)
                            else -> stringResource(R.string.semantic_model_supported)
                        },
                        color = androidx.compose.material3.LocalContentColor.current,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                Text(
                    stringResource(
                        R.string.semantic_model_details,
                        model.version,
                        model.sizeBytes / (1024 * 1024),
                        model.quality,
                        model.languages,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                model.error?.let { Text(stringResource(R.string.semantic_model_error), style = MaterialTheme.typography.bodySmall) }
                if (state.buildingModelId == model.id) {
                    Text(
                        stringResource(
                            if (active == null) R.string.semantic_model_building_first_description
                            else R.string.semantic_model_building_description,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                when {
                    model.downloading -> {
                        Text(
                            model.waiting?.let { modelDownloadWaitText(it) }
                                ?: stringResource(R.string.semantic_model_downloading, model.downloadedBytes / (1024 * 1024)),
                        )
                        TextButton(colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.LocalContentColor.current), modifier = Modifier.testTag("semantic_model_cancel_${model.id}"), onClick = { onCancelDownload(model.id) }) { Text(stringResource(R.string.semantic_model_cancel)) }
                    }
                    !model.installed -> GalleryExpressiveButton(modifier = Modifier.testTag("semantic_model_download_${model.id}"), onClick = { onDownload(model.id) }) {
                        Text(stringResource(R.string.semantic_model_download))
                    }
                    else -> Row(horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Sm)) {
                        if (
                            !model.active &&
                            state.buildingModelId != model.id &&
                            model.compatibility != SemanticModelCompatibilityUi.Unsupported
                        ) {
                            OutlinedButton(colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = androidx.compose.material3.LocalContentColor.current), modifier = Modifier.testTag("semantic_model_use_${model.id}"), onClick = {
                                if (model.compatibility == SemanticModelCompatibilityUi.Recommended) onActivate(model.id, false)
                                else activateModel = model.id
                            }) { Text(stringResource(R.string.semantic_model_use)) }
                        }
                        TextButton(colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.LocalContentColor.current), modifier = Modifier.testTag("semantic_model_delete_${model.id}"), onClick = { deleteModel = model.id }) {
                            Text(stringResource(R.string.semantic_model_delete))
                        }
                    }
                }
            }
        }
    }
    if (state.models.any { it.installed }) {
        TextButton(onClick = { confirmDeleteAll = true }) {
            Text(stringResource(R.string.semantic_models_delete_all), color = MaterialTheme.colorScheme.error)
        }
    }
    activateModel?.let { id ->
        AlertDialog(
            modifier = Modifier.semantics { testTagsAsResourceId = true },
            onDismissRequest = { activateModel = null },
            title = { Text(stringResource(R.string.semantic_override_title)) },
            text = { Text(stringResource(R.string.semantic_override_body)) },
            confirmButton = {
                TextButton(modifier = Modifier.testTag("semantic_model_override_confirm"), onClick = { activateModel = null; onActivate(id, true) }) {
                    Text(stringResource(R.string.semantic_override_confirm))
                }
            },
            dismissButton = { TextButton(onClick = { activateModel = null }) { Text(stringResource(R.string.face_analysis_cancel)) } },
        )
    }
    deleteModel?.let { id ->
        AlertDialog(
            modifier = Modifier.semantics { testTagsAsResourceId = true },
            onDismissRequest = { deleteModel = null },
            title = { Text(stringResource(R.string.semantic_delete_title)) },
            text = { Text(stringResource(R.string.semantic_delete_body)) },
            confirmButton = {
                TextButton(modifier = Modifier.testTag("semantic_model_delete_confirm"), onClick = { deleteModel = null; onDelete(id) }) { Text(stringResource(R.string.semantic_model_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleteModel = null }) { Text(stringResource(R.string.face_analysis_cancel)) } },
        )
    }
    if (confirmDeleteAll) AlertDialog(
            modifier = Modifier.semantics { testTagsAsResourceId = true },
        onDismissRequest = { confirmDeleteAll = false },
        title = { Text(stringResource(R.string.semantic_delete_all_title)) },
        text = { Text(stringResource(R.string.semantic_delete_all_body)) },
        confirmButton = {
            TextButton(onClick = { confirmDeleteAll = false; onDeleteAll() }) { Text(stringResource(R.string.semantic_models_delete_all)) }
        },
        dismissButton = { TextButton(onClick = { confirmDeleteAll = false }) { Text(stringResource(R.string.face_analysis_cancel)) } },
    )
}

@Composable
internal fun SemanticModelsTestContent(state: SemanticModelSettingsUiState) {
    Column {
        SemanticModelsSection(
            state = state,
            onEnabledChange = {},
            onDownload = {},
            onCancelDownload = {},
            onActivate = { _, _ -> },
            onDelete = {},
            onDeleteAll = {},
            onAutomaticSelection = {},
        )
    }
}

@Composable
internal fun SettingsSwitchRow(
    label: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    if (!settingsRowVisible(label)) return
    ListItem(
        colors = ListItemDefaults.colors(
            // The switch already communicates the state. Keeping the row on a
            // neutral surface avoids mixing unrelated dynamic primary and
            // secondary container palettes on the same control.
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            selectedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            selectedContentColor = MaterialTheme.colorScheme.onSurface,
            // The checked state otherwise falls back to an inverse supporting
            // colour that is unreadable on surfaceContainerHigh.
            supportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            selectedSupportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        modifier = modifier.settingsSearchTarget(label).fillMaxWidth().clip(MaterialTheme.shapes.large).heightIn(min = settingsRowMinHeight()),
        supportingContent = supporting?.let { { Text(it) } },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
                modifier = Modifier.semantics { contentDescription = label },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                    checkedBorderColor = MaterialTheme.colorScheme.primary,
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    uncheckedBorderColor = MaterialTheme.colorScheme.outline,
                    uncheckedThumbColor = MaterialTheme.colorScheme.outline,
                ),
            )
        },
    ) { Text(label) }
}

/** What tapping a [SettingsValueRow] does; it picks the trailing icon. */
internal enum class ValueRowKind {
    /** Opens a list of options. */
    Chooser,

    /** Steps to the next value in place. */
    Cycle,

    /** Opens another page. */
    Navigate,
}

/**
 * A row that shows one current value and opens (or cycles) its chooser. The value always takes the
 * primary accent so the selection reads at a glance: as supporting text under the label on a
 * narrow page, and as an outlined dropdown-style field on the trailing side inside the roomy
 * detail pane, where [LocalSettingsCards] is set. The whole row is one click target.
 */
@Composable
internal fun SettingsValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    kind: ValueRowKind = ValueRowKind.Chooser,
    onClick: () -> Unit,
) {
    if (!settingsRowVisible(label)) return
    val colors = MaterialTheme.colorScheme
    val wide = LocalSettingsCards.current
    val icon = when (kind) {
        ValueRowKind.Cycle -> Icons.Rounded.Autorenew
        ValueRowKind.Navigate -> Icons.AutoMirrored.Rounded.KeyboardArrowRight
        ValueRowKind.Chooser -> if (wide) Icons.Rounded.KeyboardArrowDown else Icons.AutoMirrored.Rounded.KeyboardArrowRight
    }
    ListItem(
        onClick = onClick,
        modifier = modifier
            .clip(MaterialTheme.shapes.large)
            .heightIn(min = settingsRowMinHeight().coerceAtLeast(56.dp))
            .semantics(mergeDescendants = true) {
                role = Role.Button
                stateDescription = value
            },
        // Inside a card the rows share the tone of the switch rows.
        colors = if (wide) {
            ListItemDefaults.colors(containerColor = colors.surfaceContainerHigh)
        } else ListItemDefaults.colors(),
        supportingContent = if (wide) null else {
            { Text(value, color = colors.primary, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        },
        trailingContent = if (wide) null else {
            { Icon(icon, contentDescription = null, tint = colors.onSurfaceVariant) }
        },
    ) {
        if (wide) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // About 40% of the row, clamped, so every field of a card lines up.
                val fieldWidth = (maxWidth * 0.4f).coerceIn(144.dp, 280.dp)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GallerySpacing.Lg)) {
                    Text(label, Modifier.weight(1f))
                    Row(
                        Modifier.width(fieldWidth).heightIn(min = 48.dp)
                            .border(1.dp, colors.outlineVariant, MaterialTheme.shapes.small)
                            .padding(start = 14.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            value,
                            Modifier.weight(1f).padding(vertical = 8.dp),
                            color = colors.primary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(icon, contentDescription = null, tint = colors.onSurfaceVariant)
                    }
                }
            }
        } else {
            Text(label)
        }
    }
}
