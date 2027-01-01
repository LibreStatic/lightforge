package com.librestatic.lightforge.feature.privatealbum

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryExpressiveButton
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryStateContent
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.security.PrivateAlbumCrypto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

private enum class PrivateIndexUiState {
    Loading,
    Ready,
    Unavailable,
    AuthenticationRequired,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivateAlbumContent(
    repository: PrivateAlbumRepository,
    onBack: () -> Unit,
    onUnlockRequest: (onSuccess: () -> Unit, onError: (String) -> Unit) -> Unit,
    onExport: (mediaId: Long, onSuccess: () -> Unit, onError: (String) -> Unit) -> Unit,
    isUnlocked: Boolean,
    onUnlocked: () -> Unit,
    onAddRequest: () -> Unit,
    onPortableRequest: ((Boolean) -> Unit)? = null,
    virtualCropWarning: PrivateVirtualCropWarning? = null,
    /** Told whether items can be added now: the album is set up and no setup screen is open. */
    onReadyChange: (Boolean) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var mediaList by remember(repository) { mutableStateOf(emptyList<PrivateMediaEntity>()) }
    var indexState by remember(repository) { mutableStateOf(PrivateIndexUiState.Loading) }
    var retryIndex by remember(repository) { mutableStateOf(0) }
    var showError by remember { mutableStateOf<String?>(null) }
    var showSetupWarning by remember { mutableStateOf(false) }
    var showPortable by remember { mutableStateOf(false) }
    var viewerMediaId by remember(repository) { mutableStateOf<Long?>(null) }
    var showExportRecovery by remember(repository) { mutableStateOf(false) }
    var exportRecoveryFailed by remember(repository) { mutableStateOf(false) }
    var setupComplete by remember { mutableStateOf(false) }
    var showKeyProtection by remember { mutableStateOf(false) }
    var keyProtectionStatus by remember { mutableStateOf(PrivateKeyProtectionStatus.Legacy) }
    var keyProtectionPhase by remember { mutableStateOf(PrivateKeyProtectionPhase.Confirmation) }
    var protectionJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var automaticProtection by remember { mutableStateOf(false) }
    var automaticProtectionAttempted by remember(repository) { mutableStateOf(false) }
    val recovery = repository.recoveryState
    val recoveryPending by repository.recoveryPending.collectAsState()
    val recovering by repository.recovering.collectAsState()
    val opening by repository.opening.collectAsState()
    var startingOver by remember(repository) { mutableStateOf(false) }
    var exporting by remember(repository) { mutableStateOf(false) }
    var recoveryError by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(isUnlocked) {
        if (!isUnlocked) {
            // A failed or interrupted automatic upgrade is retried on the next unlock.
            automaticProtectionAttempted = false
            protectionJob?.cancel()
            if (keyProtectionPhase == PrivateKeyProtectionPhase.Working)
                keyProtectionPhase = PrivateKeyProtectionPhase.AuthenticationRequired
        }
    }

    suspend fun finishProtection() {
        repository.keyProtection().advance()
        keyProtectionStatus = PrivateKeyProtectionStatus.Protected
        keyProtectionPhase = PrivateKeyProtectionPhase.Complete
        setupComplete = true
        retryIndex++
    }

    fun protectKeys(automatic: Boolean = false) {
        if (protectionJob?.isActive == true) return
        automaticProtection = automatic
        showKeyProtection = true
        keyProtectionPhase = PrivateKeyProtectionPhase.Working
        protectionJob = scope.launch {
            try {
                // begin() resumes an existing journal (e.g. after process death) instead of restarting.
                repository.keyProtection().begin()
                if (automatic) {
                    // The user has just authenticated to unlock, which usually covers the new key's
                    // 30 s validity window; only prompt again when Keystore says it does not.
                    try {
                        finishProtection()
                        return@launch
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) {
                        if (!PrivateAlbumCrypto.requiresAuthentication(failure)) throw failure
                    }
                }
                keyProtectionPhase = PrivateKeyProtectionPhase.AuthenticationRequired
                onUnlockRequest({
                    keyProtectionPhase = PrivateKeyProtectionPhase.Working
                    protectionJob = scope.launch {
                        try {
                            finishProtection()
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) {
                            android.util.Log.w("PrivateAlbum", "Key protection did not finish: ${failure.javaClass.simpleName}")
                            keyProtectionPhase = if (PrivateAlbumCrypto.requiresAuthentication(failure))
                                PrivateKeyProtectionPhase.AuthenticationRequired else PrivateKeyProtectionPhase.Failed
                        }
                    }
                }, { keyProtectionPhase = PrivateKeyProtectionPhase.Failed })
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                android.util.Log.w("PrivateAlbum", "Key protection did not finish: ${failure.javaClass.simpleName}")
                // Without a screen lock there is nothing to upgrade to; stay quiet until asked.
                if (automatic && failure is PrivateDeviceCredentialRequiredException) showKeyProtection = false
                else keyProtectionPhase = if (failure is PrivateDeviceCredentialRequiredException)
                    PrivateKeyProtectionPhase.CredentialsRequired else PrivateKeyProtectionPhase.Failed
            }
        }
    }

    LaunchedEffect(isUnlocked) { if (!isUnlocked) showError = null }

    /** A recovery code that was given earlier is used by the next unlock, so its result arrives here. */
    fun unlock(onSuccess: () -> Unit = {}) = onUnlockRequest({
        onUnlocked()
        showError = null
        // Straight to the contents: the locked screen must not return while they are read.
        indexState = PrivateIndexUiState.Loading
        retryIndex++
        onSuccess()
    }, { error ->
        val failure = repository.takeRecoveryFailure()
        if (failure == null) showError = error.ifEmpty { null }
        else {
            android.util.Log.w("PrivateAlbum", "The recovery code did not open the album: ${failure.javaClass.simpleName}")
            recoveryError = when {
                failure is PrivateRecoveryCodeMismatchException -> R.string.private_recovery_mismatch
                PrivateAlbumCrypto.requiresAuthentication(failure) -> R.string.private_recovery_continue
                else -> R.string.private_recovery_failed
            }
        }
    })

    fun indexUnavailable() {
        indexState = PrivateIndexUiState.Unavailable
        mediaList = emptyList()
        showPortable = false
        showSetupWarning = false
        setupComplete = false
        showError = null
    }

    val accessState by repository.accessState.collectAsState()
    LaunchedEffect(repository, retryIndex, isUnlocked, accessState) {
        if (repository.isSessionBacked && (accessState != PrivateIndexAccessState.Ready || !isUnlocked)) {
            mediaList = emptyList()
            showSetupWarning = false
            setupComplete = false
            if (accessState == PrivateIndexAccessState.Unavailable) indexUnavailable()
            else indexState = PrivateIndexUiState.AuthenticationRequired
            return@LaunchedEffect
        }
        indexState = PrivateIndexUiState.Loading
        try {
            val setup = repository.isSetup()
            setupComplete = setup
            keyProtectionStatus = repository.keyProtection().status()
            // A session only opens with a key that works, and asking the security chip again takes time.
            if (setup && !repository.isSessionBacked) repository.requireMasterKey()
            repository.allMedia.collect { items ->
                mediaList = items
                if (indexState == PrivateIndexUiState.Loading) {
                    setupComplete = setup
                    showSetupWarning = !setup
                    indexState = PrivateIndexUiState.Ready
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (PrivateAlbumCrypto.requiresAuthentication(failure)) {
                mediaList = emptyList()
                indexState = PrivateIndexUiState.AuthenticationRequired
            } else {
            // A missing key/corrupt index is not an empty vault. Never expose exception details,
            // offer setup/reset, or run portable recovery against an unavailable index.
            indexUnavailable()
            }
        }
    }

    // Null while checking whether an album that did not open can ever open again.
    var loss by remember(repository) { mutableStateOf<PrivateAlbumLoss?>(null) }
    val startOverFailed = stringResource(R.string.private_start_over_failed)
    fun startOver(confirmed: Boolean) {
        if (startingOver) return
        startingOver = true
        scope.launch {
            try {
                repository.startOver(confirmed)
                // The new album is set up from its first step, whatever the old one had finished.
                showKeyProtection = false
                automaticProtection = false
                keyProtectionPhase = PrivateKeyProtectionPhase.Confirmation
                recovery.reset()
                unlock()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                android.util.Log.w("PrivateAlbum", "Starting over did not finish: ${failure.javaClass.simpleName}")
                showError = startOverFailed
            } finally { startingOver = false }
        }
    }
    LaunchedEffect(repository, indexState) {
        // Leaving the app locks an album that needs its code, but it still needs it on return.
        if (loss != PrivateAlbumLoss.Recoverable || indexState == PrivateIndexUiState.Ready) loss = null
        if (indexState != PrivateIndexUiState.Unavailable) return@LaunchedEffect
        val found = try { repository.assessLoss() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            android.util.Log.w("PrivateAlbum", "The private album could not be checked: ${failure.javaClass.simpleName}")
            PrivateAlbumLoss.NotLost
        }
        if (found == PrivateAlbumLoss.NothingToLose) startOver(confirmed = false) else loss = found
    }

    LaunchedEffect(isUnlocked, indexState, setupComplete, keyProtectionStatus) {
        if (PrivateLegacyMigrationPolicy.shouldMigrateOnUnlock(
                unlocked = isUnlocked && (!repository.isSessionBacked || accessState == PrivateIndexAccessState.Ready),
                indexReady = indexState == PrivateIndexUiState.Ready,
                setupComplete = setupComplete,
                status = keyProtectionStatus,
                attemptedThisUnlock = automaticProtectionAttempted,
                protectionInProgress = protectionJob?.isActive == true,
            )
        ) {
            automaticProtectionAttempted = true
            protectKeys(automatic = true)
        }
    }

    // Anything added before this would fail (no album yet) or take the place of a setup screen.
    val ready = isUnlocked && indexState == PrivateIndexUiState.Ready && setupComplete && !showSetupWarning &&
        !showKeyProtection && !recovery.saving && !recovery.opening &&
        // An older album is protected as soon as it opens; that screen is about to show.
        !PrivateLegacyMigrationPolicy.shouldMigrateOnUnlock(
            unlocked = true, indexReady = true, setupComplete = true, status = keyProtectionStatus,
            attemptedThisUnlock = automaticProtectionAttempted, protectionInProgress = false,
        )
    val reportReady by rememberUpdatedState(onReadyChange)
    LaunchedEffect(ready) { reportReady(ready) }
    DisposableEffect(Unit) { onDispose { reportReady(false) } }

    val recoveryAvailable = isUnlocked && indexState == PrivateIndexUiState.Ready &&
        (!repository.isSessionBacked || accessState == PrivateIndexAccessState.Ready)
    val recoveryAvailableNow by rememberUpdatedState(recoveryAvailable)
    LaunchedEffect(recoveryAvailable) {
        if (!recoveryAvailable) { viewerMediaId = null; showExportRecovery = false; exportRecoveryFailed = false; exporting = false }
    }
    val recoveryReady = recoveryAvailable && setupComplete && repository.isSessionBacked &&
        keyProtectionStatus == PrivateKeyProtectionStatus.Protected
    PrivateAlbumAutoUnlock(
        locked = repository.isSessionBacked && !isUnlocked && !startingOver && loss != PrivateAlbumLoss.Recoverable &&
            indexState != PrivateIndexUiState.Unavailable && accessState != PrivateIndexAccessState.Unavailable,
        onUnlock = { unlock() },
    )
    PrivateRecoveryHost(
        state = recovery,
        repository = repository,
        ready = recoveryReady,
        lost = loss == PrivateAlbumLoss.Recoverable,
        onUnlock = ::unlock,
    )
    val selectedViewerId = viewerMediaId
    if (selectedViewerId != null && recoveryAvailable) {
        PrivateMediaViewerContent(
            repository = repository,
            mediaId = selectedViewerId,
            onBack = { viewerMediaId = null },
            onAuthenticationRequired = {
                viewerMediaId = null
                repository.revokeSession()
                mediaList = emptyList()
                indexState = PrivateIndexUiState.AuthenticationRequired
                unlock()
            },
            onExport = {
                viewerMediaId = null
                exporting = true
                onExport(selectedViewerId, {
                    exporting = false
                    if (recoveryAvailableNow) {
                        showError = null; exportRecoveryFailed = false; showExportRecovery = true
                    }
                }, {
                    exporting = false
                    if (recoveryAvailableNow) {
                        showError = null; exportRecoveryFailed = true; showExportRecovery = true
                    }
                })
            },
        )
        return
    }
    if (showExportRecovery && recoveryAvailable) {
        PrivateExportRecoveryContent(
            repository = repository,
            isUnlocked = recoveryAvailable,
            initialExportFailed = exportRecoveryFailed,
            onBack = { showExportRecovery = false },
            onAuthenticationRequired = {
                showExportRecovery = false
                mediaList = emptyList()
                indexState = PrivateIndexUiState.AuthenticationRequired
            },
        )
        return
    }

    val busyText = when {
        startingOver -> R.string.private_starting_over
        recovering -> R.string.private_recovery_working
        opening || indexState == PrivateIndexUiState.Loading || (indexState == PrivateIndexUiState.Unavailable && loss == null) -> R.string.private_index_loading
        else -> null
    }
    if (exporting && recoveryAvailable) PrivateAlbumBusyDialog(stringResource(R.string.private_exporting))

    Scaffold(
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets.safeDrawing,
        topBar = {
            Column {
            GalleryTopAppBar(
                title =
                    if (busyText != null) stringResource(R.string.private_album_title)
                    else if (indexState == PrivateIndexUiState.Unavailable)
                        stringResource(if (loss == PrivateAlbumLoss.NotLost) R.string.private_index_unavailable_title else R.string.private_album_title)
                    else if (indexState == PrivateIndexUiState.Ready && isUnlocked)
                        stringResource(R.string.private_title_count, mediaList.size)
                    else stringResource(R.string.private_locked),
                onBack = onBack,
                navigationContentDescription = stringResource(R.string.private_back),
                actions = {
                    if (isUnlocked && indexState == PrivateIndexUiState.Ready)
                        PrivateAlbumActions(
                            hasMedia = mediaList.isNotEmpty(),
                            onAdd = onAddRequest,
                            onProtectKeys = if (setupComplete && keyProtectionStatus != PrivateKeyProtectionStatus.Protected) ({
                                automaticProtection = false
                                showKeyProtection = true
                                keyProtectionPhase = PrivateKeyProtectionPhase.Confirmation
                            }) else null,
                            onRecovery = if (recoveryReady) ({ recovery.saving = true }) else null,
                            onPortable = {
                                if (onPortableRequest != null)
                                    onPortableRequest(mediaList.isNotEmpty())
                                else showPortable = true
                            },
                        )
                },
            )
            if (recoveryAvailable) {
                TextButton(
                    onClick = { showPortable = false; showError = null; exportRecoveryFailed = false; showExportRecovery = true },
                    modifier = Modifier.fillMaxWidth().testTag("private-export-recovery-open"),
                ) { Text(stringResource(R.string.private_export_recovery_title)) }
            }
            if (recoveryReady && recovery.remind && mediaList.isNotEmpty()) PrivateRecoveryReminder(
                onOpen = { recovery.saving = true },
                onDismiss = {
                    recovery.remind = false
                    scope.launch { runCatching { repository.dismissRecoveryReminder() } }
                },
            )
            }
        },
    ) { padding ->
        val needsCode = loss == PrivateAlbumLoss.Recoverable && !recoveryPending && indexState != PrivateIndexUiState.Ready
        if (busyText != null) {
            PrivateAlbumBusy(stringResource(busyText), Modifier.fillMaxSize().padding(padding))
        } else if (needsCode || (indexState == PrivateIndexUiState.Unavailable && loss != null)) {
            PrivateAlbumUnavailable(
                lost = loss == PrivateAlbumLoss.NeedsConfirmation,
                onRecover = if (loss == PrivateAlbumLoss.Recoverable) ({ recovery.opening = true }) else null,
                onRetry = {
                    if (repository.isSessionBacked) onUnlockRequest({ retryIndex++ }, { })
                    else { indexState = PrivateIndexUiState.Loading; retryIndex++ }
                },
                onStartOver = { startOver(confirmed = true) },
                modifier = Modifier.fillMaxSize().padding(padding),
            )
        } else if (!isUnlocked || indexState == PrivateIndexUiState.AuthenticationRequired) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        GalleryIcons.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        stringResource(R.string.private_locked),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        stringResource(R.string.private_key_unlock_body),
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                    GalleryExpressiveButton(
                        onClick = { unlock() },
                        enabled = setupComplete || repository.isSessionBacked,
                        modifier = Modifier.padding(top = 16.dp),
                    ) {
                        Text(stringResource(R.string.private_unlock))
                    }
                }
            }
        } else if (mediaList.isEmpty()) {
            PrivateAlbumEmptyState(
                onAddRequest = onAddRequest,
                modifier = Modifier.fillMaxSize().padding(padding),
            )
        } else {
            PrivateAlbumGrid(
                media = mediaList,
                onOpen = { if (recoveryAvailableNow) viewerMediaId = it.id },
                modifier = Modifier.fillMaxSize().padding(padding),
            )
        }
    }

    if (showPortable && indexState == PrivateIndexUiState.Ready)
        PrivatePortableContent(
            repository,
            mediaList.isNotEmpty(),
            onClose = { showPortable = false },
            isUnlocked = isUnlocked,
            virtualCropWarning = virtualCropWarning,
        )

    if ((showSetupWarning || (showKeyProtection && isUnlocked)) && indexState != PrivateIndexUiState.Unavailable && (!repository.isSessionBacked || (isUnlocked && accessState == PrivateIndexAccessState.Ready))) {
        PrivateKeyProtectionContent(
            phase = keyProtectionPhase,
            automatic = automaticProtection,
            newAlbum = !setupComplete,
            onConfirm = { protectKeys(automaticProtection) },
            onDismiss = {
                if (keyProtectionPhase == PrivateKeyProtectionPhase.Complete) {
                    showSetupWarning = false
                    showKeyProtection = false
                    retryIndex++
                    // Right after the album is protected is when a second way in matters most.
                    if (!recovery.saved) recovery.saving = true
                } else {
                    protectionJob = scope.launch {
                        try {
                            repository.keyProtection().cancel()
                            showKeyProtection = false
                            if (!setupComplete) onBack()
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { keyProtectionPhase = PrivateKeyProtectionPhase.Failed }
                    }
                }
            },
        )
    }

    (showError ?: recoveryError?.let { stringResource(it) })?.let { error ->
        val errorContext = LocalContext.current
        // Without a screen lock the vault has no gate to offer, so the only useful next step
        // is sending the user to the system security settings to create one.
        val authUnavailable = error == stringResource(R.string.private_key_auth_unavailable)
        AlertDialog(
            onDismissRequest = { showError = null; recoveryError = null },
            title = { Text(stringResource(if (showError == null) R.string.private_recovery_title else R.string.private_error)) },
            text = { Text(error) },
            confirmButton = {
                TextButton(onClick = { showError = null; recoveryError = null }) {
                    Text(stringResource(R.string.private_ok))
                }
            },
            dismissButton = if (authUnavailable) ({
                TextButton(
                    onClick = {
                        showError = null
                        val security = android.content.Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        try {
                            errorContext.startActivity(security)
                        } catch (_: android.content.ActivityNotFoundException) {
                            runCatching {
                                errorContext.startActivity(
                                    android.content.Intent(android.provider.Settings.ACTION_SETTINGS)
                                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        }
                    },
                    modifier = Modifier.testTag("private-open-security-settings"),
                ) {
                    Text(stringResource(R.string.private_open_security_settings))
                }
            }) else null,
        )
    }
}

@Composable
internal fun PrivateAlbumEmptyState(onAddRequest: () -> Unit, modifier: Modifier = Modifier) {
    GalleryStateContent(
        title = stringResource(R.string.private_empty_title),
        body = stringResource(R.string.private_empty_body),
        illustrationDescription = stringResource(R.string.private_empty_illustration),
        modifier = modifier,
        heroIcon = GalleryIcons.Lock,
        action = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                GalleryExpressiveButton(onClick = onAddRequest) {
                    Icon(GalleryIcons.Plus, contentDescription = null)
                    Text(
                        stringResource(R.string.private_choose_media),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                Text(
                    stringResource(R.string.private_originals_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        },
    )
}
