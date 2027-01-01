package com.librestatic.lightforge.feature.scheduledbackup

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryErrorState
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryInlineEmpty
import com.librestatic.lightforge.core.designsystem.GalleryLoadingState
import com.librestatic.lightforge.core.designsystem.GalleryShapeIllustration
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.designsystem.GallerySwitchSettingRow
import com.librestatic.lightforge.core.remotestorage.RemoteAuthKind
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteNames
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.RemoteRefusal

/** What the person sees before the first server. */
@Composable
fun ServerWelcomeContent(onBack: () -> Unit, onStart: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onBack)
    ServerPage(
        title = stringResource(R.string.server_title),
        onBack = onBack,
        modifier = modifier,
        action = ServerPageAction(stringResource(R.string.server_set_up), onClick = onStart),
    ) { padding ->
        ServerList(padding, "server-welcome") {
            item {
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = GalleryShapes.Sheet,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        GalleryShapeIllustration(
                            GalleryIcons.Server,
                            size = 144.dp,
                            backdrop = MaterialTheme.colorScheme.surfaceContainerHigh,
                        )
                    }
                }
            }
            item {
                ServerTitle(stringResource(R.string.server_welcome), stringResource(R.string.server_welcome_body), Modifier.padding(vertical = 8.dp))
            }
            item { Promise(GalleryIcons.CheckCircle, R.string.server_checked, R.string.server_checked_body) }
            item { Promise(GalleryIcons.History, R.string.server_when_you_want, R.string.server_when_you_want_body) }
            item { Promise(GalleryIcons.Download, R.string.server_bring_back, R.string.server_bring_back_body) }
        }
    }
}

@Composable
private fun Promise(icon: androidx.compose.ui.graphics.vector.ImageVector, title: Int, body: Int) {
    Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        ServerIcon(icon)
        Column {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The answers of the first step. The password travels apart and is never kept here. */
data class ServerDraft(
    val protocol: RemoteProtocol,
    val host: String,
    val port: Int,
    val username: String,
    val share: String,
    val domain: String,
    val name: String,
    val withKey: Boolean,
    val tls: Boolean,
)

private enum class DraftField {
    Host,
    Username,
    Share,
    Port,
    Key,
}

/** First step: the address and the way in. Reused wherever a server can be added. */
@Composable
fun ServerConnectContent(
    /** The kinds of server the caller can use; backups leave out those that could replace a file. */
    protocols: List<RemoteProtocol>,
    /** The server being edited, or null for a new one. */
    editing: RemoteProfile?,
    /** What was typed before moving on, to find it again when coming back. */
    draft: ServerDraft?,
    keyName: String?,
    busy: Boolean,
    problem: RemoteFailure?,
    onPickKey: () -> Unit,
    onConnect: (ServerDraft, CharArray) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.server_title),
    initialProtocol: RemoteProtocol = draft?.protocol ?: editing?.protocol ?: protocols.first(),
    /** What the server lacks, when [problem] is that it cannot be used as it is. */
    refusal: RemoteRefusal? = null,
    steps: Int = ServerSetupSteps,
) {
    BackHandler(onBack = onBack)
    var protocol by rememberSaveable { mutableStateOf(initialProtocol) }
    var host by rememberSaveable { mutableStateOf(draft?.host ?: editing?.host.orEmpty()) }
    var username by rememberSaveable { mutableStateOf(draft?.username ?: editing?.username.orEmpty()) }
    var share by rememberSaveable { mutableStateOf(draft?.share ?: editing?.share.orEmpty()) }
    var domain by rememberSaveable { mutableStateOf(draft?.domain ?: editing?.domain.orEmpty()) }
    var name by rememberSaveable { mutableStateOf(draft?.name ?: editing?.name.orEmpty()) }
    var tls by rememberSaveable { mutableStateOf(draft?.tls ?: editing?.tls ?: true) }
    var port by rememberSaveable { mutableStateOf((draft?.port ?: editing?.port ?: protocol.defaultPort(tls)).toString()) }
    var withKey by rememberSaveable { mutableStateOf(draft?.withKey ?: (editing?.authKind == RemoteAuthKind.PRIVATE_KEY)) }
    var advanced by rememberSaveable { mutableStateOf(withKey) }
    // Not saveable on purpose: a password is not written to the saved state of the screen.
    var secret by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf(emptySet<DraftField>()) }
    // What the last attempt said stops being true as soon as something is changed.
    var changed by remember(problem, busy) { mutableStateOf(false) }
    val failure = problem.takeUnless { changed || busy }
    val list = rememberLazyListState()
    // What went wrong is said next to a field that can be out of sight, above or below.
    val explained =
        remember(failure, wrong, protocol, withKey, protocols) {
            val address = if (protocols.size > 1) 3 else 1
            val afterFields = address + 2 + (if (withKey) 0 else 1) + (if (protocol == RemoteProtocol.SMB) 1 else 0)
            when {
                DraftField.Host in wrong -> address
                DraftField.Username in wrong -> address + 1
                DraftField.Share in wrong -> afterFields - 1
                wrong.isNotEmpty() -> afterFields
                failure == null -> null
                failure == RemoteFailure.CONNECTION -> address
                // With a key, the phrase is the fourth thing under the advanced options.
                failure == RemoteFailure.AUTHENTICATION -> if (withKey) afterFields + 4 else address + 2
                failure == RemoteFailure.NOT_FOUND && protocol == RemoteProtocol.SMB -> afterFields - 1
                else -> afterFields
            }
        }
    LaunchedEffect(explained) {
        if (failure == RemoteFailure.AUTHENTICATION && withKey) advanced = true
        // One item earlier, so it does not touch the bar.
        if (explained != null) list.animateScrollToItem((explained - 1).coerceAtLeast(0))
    }
    fun use(next: RemoteProtocol, secure: Boolean = tls) {
        if (port == protocol.defaultPort(tls).toString()) port = next.defaultPort(secure).toString()
        protocol = next
        tls = secure
        if (next != RemoteProtocol.SFTP) withKey = false
        wrong = emptySet()
        changed = true
    }
    fun connect() {
        wrong = buildSet {
            val address = host.trim()
            if (address.isEmpty() || address.length > 253 || address.any { it.isWhitespace() || it in "/\\@?#" }) add(DraftField.Host)
            if (username.isBlank()) add(DraftField.Username)
            if (protocol == RemoteProtocol.SMB && runCatching { RemoteNames.requireChild(share.trim()) }.isFailure) add(DraftField.Share)
            if (port.toIntOrNull() !in 1..65535) add(DraftField.Port)
            if (withKey && keyName == null) add(DraftField.Key)
        }
        if (DraftField.Port in wrong || DraftField.Key in wrong) advanced = true
        if (wrong.isNotEmpty()) return
        onConnect(
            ServerDraft(protocol, host.trim(), port.toInt(), username.trim(), share.trim(), domain.trim(), name.trim(), withKey, tls),
            secret.toCharArray(),
        )
    }
    ServerPage(
        title = title,
        onBack = onBack,
        modifier = modifier,
        action =
            ServerPageAction(
                stringResource(
                    when {
                        busy -> R.string.server_connecting
                        failure != null -> R.string.server_connect_again
                        else -> R.string.server_connect
                    }
                ),
                busy = busy,
                onClick = ::connect,
            ),
    ) { padding ->
        ServerList(padding, "server-connect", list) {
            item {
                val body = stringResource(R.string.server_connect_body)
                if (editing != null) ServerTitle(stringResource(R.string.server_edit), body)
                else ServerStep(1, stringResource(R.string.server_connect_title), body, steps)
            }
            if (protocols.size > 1) {
                item { ServerSection(stringResource(R.string.server_kind)) }
                item {
                    ServerChoices(protocols.map { it.label }, protocols.indexOf(protocol), { use(protocols[it], secure = true) }, "server-kind")
                }
            }
            item {
                val unreachable = failure == RemoteFailure.CONNECTION
                Field(
                    host,
                    { host = it.take(253); wrong -= DraftField.Host; changed = true },
                    R.string.server_address,
                    "server-address",
                    error =
                        when {
                            DraftField.Host in wrong -> stringResource(R.string.server_address_wrong)
                            unreachable -> stringResource(R.string.server_not_found)
                            else -> null
                        },
                    hint = stringResource(R.string.server_address_hint),
                    keyboard = KeyboardType.Uri,
                )
            }
            item {
                Field(
                    username,
                    { username = it.take(256); wrong -= DraftField.Username; changed = true },
                    R.string.server_user,
                    "server-user",
                    error = stringResource(R.string.server_user_wrong).takeIf { DraftField.Username in wrong },
                )
            }
            if (!withKey) {
                item {
                    Field(
                        secret,
                        { secret = it.take(4096); changed = true },
                        R.string.server_password,
                        "server-password",
                        error = stringResource(R.string.server_password_wrong).takeIf { failure == RemoteFailure.AUTHENTICATION },
                        hint = stringResource(R.string.server_password_again).takeIf { editing != null },
                        keyboard = KeyboardType.Password,
                        hidden = !shown,
                        onShow = { shown = !shown },
                    )
                }
            }
            if (protocol == RemoteProtocol.SMB) {
                item {
                    Field(
                        share,
                        { share = it.take(240); wrong -= DraftField.Share; changed = true },
                        R.string.server_share,
                        "server-share",
                        error =
                            when {
                                DraftField.Share in wrong -> stringResource(R.string.server_share_wrong)
                                failure == RemoteFailure.NOT_FOUND -> stringResource(R.string.server_share_missing)
                                else -> null
                            },
                        hint = stringResource(R.string.server_share_hint),
                    )
                }
            }
            if (failure != null && !shownByAField(failure, protocol)) {
                // Nothing was checked about copies yet: here it means both sides could not agree on how to connect.
                val text =
                    when {
                        failure != RemoteFailure.UNSUPPORTED -> failure.explanation()
                        refusal == RemoteRefusal.UNPROTECTED_ONLY -> R.string.server_unprotected_only
                        refusal == RemoteRefusal.OUTDATED -> R.string.server_outdated
                        else -> R.string.server_no_secure_connection
                    }
                item { ServerNote(null, stringResource(text), GalleryIcons.Warning, error = true, Modifier.testTag("server-problem")) }
            }
            if (protocol.hasOptionalTls) {
                item {
                    GallerySwitchSettingRow(
                        title = stringResource(R.string.server_secure),
                        supportingText =
                            stringResource(
                                when {
                                    tls -> R.string.server_secure_on
                                    protocol == RemoteProtocol.SMB -> R.string.server_secure_off_smb
                                    else -> R.string.server_secure_off
                                }
                            ),
                        checked = tls,
                        onCheckedChange = { use(protocol, it) },
                    )
                }
            }
            item {
                ServerRow(
                    stringResource(R.string.server_advanced),
                    GalleryIcons.Settings,
                    onClick = { advanced = !advanced },
                    modifier = Modifier.testTag("server-advanced"),
                    detail = stringResource(R.string.server_advanced_body),
                    trailing = if (advanced) GalleryIcons.Minus else GalleryIcons.ExpandMore,
                )
            }
            if (advanced) {
                if (protocol == RemoteProtocol.SFTP) {
                    item { ServerSection(stringResource(R.string.server_access)) }
                    item {
                        ServerChoices(
                            listOf(stringResource(R.string.server_password), stringResource(R.string.server_key)),
                            if (withKey) 1 else 0,
                            { withKey = it == 1; secret = ""; changed = true },
                            "server-access",
                        )
                    }
                }
                if (withKey) {
                    item {
                        ServerRow(
                            keyName ?: stringResource(R.string.server_key_pick),
                            GalleryIcons.Description,
                            onClick = { wrong -= DraftField.Key; changed = true; onPickKey() },
                            modifier = Modifier.testTag("server-key"),
                            detail =
                                stringResource(
                                    when {
                                        keyName != null -> R.string.server_key_change
                                        DraftField.Key in wrong -> R.string.server_key_missing
                                        else -> R.string.server_key_hint
                                    }
                                ),
                        )
                    }
                    item {
                        Field(
                            secret,
                            { secret = it.take(4096); changed = true },
                            R.string.server_key_phrase,
                            "server-key-phrase",
                            error =
                                stringResource(
                                    if (refusal == RemoteRefusal.KEY_NOT_OPENED) R.string.server_key_not_opened else R.string.server_key_refused
                                ).takeIf { failure == RemoteFailure.AUTHENTICATION },
                            keyboard = KeyboardType.Password,
                            hidden = !shown,
                            onShow = { shown = !shown },
                        )
                    }
                }
                if (protocol == RemoteProtocol.SMB) {
                    item { Field(domain, { domain = it.take(256); changed = true }, R.string.server_domain, "server-domain") }
                }
                item {
                    Field(
                        port,
                        { value -> port = value.filter(Char::isDigit).take(5); wrong -= DraftField.Port; changed = true },
                        R.string.server_port,
                        "server-port",
                        error = stringResource(R.string.server_port_wrong).takeIf { DraftField.Port in wrong },
                        keyboard = KeyboardType.Number,
                    )
                }
                item {
                    Field(
                        name,
                        { name = it.take(120) },
                        R.string.server_name,
                        "server-name",
                        hint = stringResource(R.string.server_name_hint),
                        capital = true,
                    )
                }
            }
        }
    }
}

private fun shownByAField(failure: RemoteFailure, protocol: RemoteProtocol) =
    failure == RemoteFailure.CONNECTION || failure == RemoteFailure.AUTHENTICATION ||
        failure == RemoteFailure.NOT_FOUND && protocol == RemoteProtocol.SMB

internal val RemoteProtocol.label: String
    get() =
        when (this) {
            RemoteProtocol.SFTP -> "SFTP"
            RemoteProtocol.SMB -> "SMB (Samba)"
            RemoteProtocol.WEBDAV -> "WebDAV"
            RemoteProtocol.FTP -> "FTP"
        }

internal fun RemoteFailure.explanation(): Int =
    when (this) {
        RemoteFailure.CONNECTION -> R.string.server_not_found
        RemoteFailure.AUTHENTICATION -> R.string.server_password_wrong
        RemoteFailure.PERMISSION -> R.string.server_refused_body
        RemoteFailure.UNSUPPORTED -> R.string.server_not_safe
        RemoteFailure.NOT_FOUND -> R.string.server_folder_missing
        RemoteFailure.NO_SPACE -> R.string.server_full_body
        RemoteFailure.IDENTITY_REQUIRED,
        RemoteFailure.IDENTITY_CHANGED -> R.string.server_identity_changed_body
        else -> R.string.server_failed
    }

@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: Int,
    tag: String,
    error: String? = null,
    hint: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    hidden: Boolean = false,
    onShow: (() -> Unit)? = null,
    capital: Boolean = false,
) {
    OutlinedTextField(
        value,
        onChange,
        Modifier.fillMaxWidth().testTag(tag).semantics { if (error != null) error(error) },
        label = { Text(stringResource(label)) },
        isError = error != null,
        supportingText = (error ?: hint)?.let { { Text(it) } },
        singleLine = true,
        visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions =
            KeyboardOptions(
                capitalization = if (capital) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
                autoCorrectEnabled = capital,
                keyboardType = keyboard,
                imeAction = ImeAction.Next,
            ),
        trailingIcon =
            when {
                onShow != null -> {
                    {
                        IconButton(onClick = onShow) {
                            Icon(
                                if (hidden) GalleryIcons.VisibilityOff else GalleryIcons.Visibility,
                                stringResource(if (hidden) R.string.server_show_password else R.string.server_hide_password),
                            )
                        }
                    }
                }
                error != null -> {
                    { Icon(GalleryIcons.Warning, null) }
                }
                else -> null
            },
        shape = GalleryShapes.Card,
    )
}

/** Second step: the person says whether the computer that answered is theirs. */
@Composable
fun ServerIdentityContent(
    profile: RemoteProfile,
    /** The code to compare; null for the kinds of connection that have none. */
    code: String?,
    onConfirm: () -> Unit,
    onReject: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.server_title),
    /** This server was confirmed before and now answers with another code. */
    changed: Boolean = false,
    steps: Int = ServerSetupSteps,
) {
    BackHandler(onBack = onBack)
    var open by rememberSaveable { mutableStateOf(true) }
    ServerPage(
        title = title,
        onBack = onBack,
        modifier = modifier,
        action = ServerPageAction(stringResource(R.string.server_identity_yes), GalleryIcons.Check, onClick = onConfirm),
    ) { padding ->
        ServerList(padding, "server-identity") {
            item {
                val question = stringResource(R.string.server_identity_title)
                // On its own when it is looked at again: there are no steps before or after.
                if (changed) ServerTitle(question, stringResource(R.string.server_identity_again))
                else ServerStep(2, question, stringResource(R.string.server_identity_body), steps)
            }
            item {
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = GalleryShapes.Sheet,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Row(Modifier.padding(24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(GalleryIcons.Server, null, Modifier.padding(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(profile.host, style = MaterialTheme.typography.titleLarge)
                            Text(stringResource(R.string.server_identity_user, profile.username), style = MaterialTheme.typography.bodyMedium)
                            Text(stringResource(R.string.server_identity_kind, profile.protocol.label), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            item {
                ServerSection(stringResource(R.string.server_identity_check))
                Text(
                    stringResource(if (code != null) R.string.server_identity_check_body else R.string.server_identity_no_code),
                    Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (code != null) {
                item {
                    Surface(
                        onClick = { open = !open },
                        modifier = Modifier.fillMaxWidth().testTag("server-code"),
                        shape = GalleryShapes.Card,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(GalleryIcons.Lock, null)
                                Text(stringResource(R.string.server_code), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                Icon(GalleryIcons.ExpandMore, null, Modifier.rotate(if (open) 180f else 0f))
                            }
                            AnimatedVisibility(open) {
                                SelectionContainer {
                                    Text(
                                        code.removePrefix("SHA256:").chunked(4).joinToString(" "),
                                        style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            item {
                OutlinedButton(onClick = onReject, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("server-not-mine")) {
                    Text(stringResource(R.string.server_identity_no))
                }
            }
        }
    }
}

/** What the folder step shows; [folders] is null while the server is being asked. */
data class ServerFolderState(
    val path: List<String> = emptyList(),
    val folders: List<String>? = null,
    val problem: RemoteFailure? = null,
    val creating: Boolean = false,
)

/** Third step: where the copies go. */
@Composable
fun ServerFolderContent(
    serverName: String,
    state: ServerFolderState,
    /** False when only the folder is being changed, outside the steps. */
    inSteps: Boolean,
    onOpen: (List<String>) -> Unit,
    onCreate: (String) -> Unit,
    onRetry: () -> Unit,
    onUse: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler { if (state.path.isEmpty()) onBack() else onOpen(state.path.dropLast(1)) }
    var naming by rememberSaveable { mutableStateOf(false) }
    val here = state.path.lastOrNull() ?: serverName
    ServerPage(
        title = stringResource(R.string.server_title),
        onBack = onBack,
        modifier = modifier,
        action =
            ServerPageAction(
                stringResource(R.string.server_use_folder),
                enabled = state.folders != null && !state.creating,
                busy = state.creating,
                note = stringResource(R.string.server_destination, (listOf(serverName) + state.path).joinToString(" / ")),
                onClick = onUse,
            ),
    ) { padding ->
        ServerList(padding, "server-folders") {
            item {
                if (inSteps) ServerStep(3, stringResource(R.string.server_folder_title), stringResource(R.string.server_folder_body))
                else ServerTitle(stringResource(R.string.server_folder_title), stringResource(R.string.server_folder_body))
            }
            item {
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = GalleryShapes.Card,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(GalleryIcons.Server, null)
                        Column(Modifier.weight(1f)) {
                            Text(serverName, style = MaterialTheme.typography.titleSmall)
                            if (state.path.isNotEmpty()) {
                                Text(
                                    state.path.joinToString(" › "),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            if (state.folders != null) {
                item {
                    FilledTonalButton(
                        onClick = { naming = true },
                        enabled = !state.creating,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("server-new-folder"),
                    ) {
                        Icon(GalleryIcons.CreateNewFolder, null, Modifier.padding(end = 8.dp))
                        Text(stringResource(R.string.server_new_folder))
                    }
                }
                item { ServerSection(stringResource(R.string.server_folders_in, here)) }
            }
            if (state.path.isNotEmpty()) {
                item(key = "up") {
                    ServerRow(
                        stringResource(R.string.server_folder_up),
                        GalleryIcons.FolderUp,
                        onClick = { onOpen(state.path.dropLast(1)) },
                        modifier = Modifier.testTag("server-folder-up"),
                        trailing = null,
                    )
                }
            }
            when {
                state.problem != null ->
                    item {
                        GalleryErrorState(
                            stringResource(
                                if (state.problem == RemoteFailure.UNSUPPORTED) R.string.server_not_safe_title else R.string.server_folder_failed
                            ),
                            stringResource(state.problem.explanation()),
                            Modifier.fillMaxWidth(),
                            retryLabel = stringResource(R.string.server_retry),
                            onRetry = onRetry,
                        )
                    }
                state.folders == null ->
                    item { GalleryLoadingState(stringResource(R.string.server_reading), stringResource(R.string.server_reading_body), Modifier.fillMaxWidth()) }
                state.folders.isEmpty() -> item { GalleryInlineEmpty(stringResource(R.string.server_no_folders), icon = GalleryIcons.Folder) }
                else ->
                    items(state.folders, key = { "folder:$it" }) { folder ->
                        ServerRow(folder, GalleryIcons.Folder, { onOpen(state.path + folder) }, Modifier.testTag("server-folder-$folder"))
                    }
            }
        }
    }
    if (naming) {
        var name by rememberSaveable { mutableStateOf("") }
        val valid = runCatching { RemoteNames.requireChild(name.trim()) }.isSuccess
        val taken = state.folders.orEmpty().any { it.equals(name.trim(), ignoreCase = true) }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text(stringResource(R.string.server_new_folder)) },
            text = {
                Field(
                    name,
                    { name = it.take(120) },
                    R.string.server_folder_name,
                    "server-folder-name",
                    error =
                        when {
                            taken -> stringResource(R.string.server_folder_taken)
                            name.isNotBlank() && !valid -> stringResource(R.string.server_folder_name_wrong)
                            else -> null
                        },
                    capital = true,
                )
            },
            confirmButton = {
                Button(
                    enabled = valid && !taken,
                    onClick = {
                        naming = false
                        onCreate(name.trim())
                    },
                ) {
                    Text(stringResource(R.string.server_create))
                }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text(stringResource(R.string.server_cancel)) } },
        )
    }
}

/** Fourth step: which photos and how often. */
@Composable
fun ServerPlanContent(
    serverName: String,
    folder: String,
    schedule: BackupSchedule,
    albums: List<AlbumOption>,
    onChange: (BackupSchedule) -> Unit,
    onStart: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    val missingAlbums = schedule.scope.kind == BackupScopeKind.Albums && schedule.scope.albumIds.isEmpty()
    ServerPage(
        title = stringResource(R.string.server_title),
        onBack = onBack,
        modifier = modifier,
        action =
            ServerPageAction(
                stringResource(R.string.server_turn_on),
                GalleryIcons.Check,
                enabled = !missingAlbums,
                note = stringResource(R.string.server_albums_missing).takeIf { missingAlbums },
                onClick = onStart,
            ),
    ) { padding ->
        ServerList(padding, "server-plan") {
            item { ServerStep(4, stringResource(R.string.server_plan_title), stringResource(R.string.server_plan_body)) }
            item { ServerWhat(schedule, albums, onChange) }
            item { ServerWhen(schedule, onChange) }
            item { ServerConditions(schedule, onChange) }
            item {
                Text(
                    stringResource(R.string.server_plan_holds_settings),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                ServerNote(
                    stringResource(R.string.server_ready),
                    listOf(
                            scopeSummary(schedule.scope),
                            stringResource(schedule.frequency.label()),
                            "$serverName / $folder".trimEnd(' ', '/'),
                        )
                        .joinToString(" · "),
                    GalleryIcons.CheckCircle,
                )
            }
        }
    }
}

@Composable
internal fun scopeSummary(scope: BackupScope): String =
    if (scope.kind != BackupScopeKind.Albums) stringResource(R.string.server_everything)
    else pluralStringResource(R.plurals.server_albums, scope.albumIds.size, scope.albumIds.size)

internal fun BackupFrequency.label(): Int =
    when (this) {
        BackupFrequency.Manual -> R.string.server_only_manual
        BackupFrequency.Every12Hours -> R.string.server_every_12
        BackupFrequency.Daily -> R.string.server_daily
        BackupFrequency.Weekly -> R.string.server_weekly
    }

@Composable
internal fun ServerWhat(schedule: BackupSchedule, albums: List<AlbumOption>, onChange: (BackupSchedule) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val some = schedule.scope.kind == BackupScopeKind.Albums
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ServerSection(stringResource(R.string.server_what))
        ServerChoices(
            listOf(stringResource(R.string.server_all), stringResource(R.string.server_choose_albums)),
            if (some) 1 else 0,
            {
                onChange(schedule.copy(scope = schedule.scope.copy(kind = if (it == 1) BackupScopeKind.Albums else BackupScopeKind.All)))
                choosing = it == 1
            },
            "server-what",
        )
        if (some) {
            ServerRow(
                scopeSummary(schedule.scope),
                GalleryIcons.Album,
                onClick = { choosing = true },
                modifier = Modifier.testTag("server-albums"),
                detail = albums.filter { it.bucketId in schedule.scope.albumIds }.joinToString { it.name }.ifEmpty { null },
            )
        }
    }
    if (choosing) {
        var chosen by remember { mutableStateOf(schedule.scope.albumIds) }
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text(stringResource(R.string.server_choose_albums)) },
            text = {
                ServerList(PaddingValues(0.dp), "server-album-list") {
                    items(albums, key = { it.bucketId }) { album ->
                        val on = album.bucketId in chosen
                        Row(
                            Modifier.fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .toggleable(on, role = Role.Checkbox) { chosen = if (on) chosen - album.bucketId else chosen + album.bucketId },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Checkbox(on, null)
                            Column {
                                Text(album.name, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    pluralStringResource(R.plurals.server_photos, album.count, album.count),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        choosing = false
                        onChange(schedule.copy(scope = BackupScope(BackupScopeKind.Albums, chosen)))
                    }
                ) {
                    Text(stringResource(R.string.server_done))
                }
            },
            dismissButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.server_cancel)) } },
        )
    }
}

@Composable
internal fun ServerWhen(schedule: BackupSchedule, onChange: (BackupSchedule) -> Unit) {
    val options = listOf(BackupFrequency.Every12Hours, BackupFrequency.Daily, BackupFrequency.Weekly, BackupFrequency.Manual)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ServerSection(stringResource(R.string.server_when))
        ServerChoices(
            options.map { stringResource(it.label()) },
            options.indexOf(schedule.frequency),
            { onChange(schedule.copy(frequency = options[it])) },
            "server-when",
        )
    }
}

@Composable
internal fun ServerConditions(schedule: BackupSchedule, onChange: (BackupSchedule) -> Unit) {
    // They only decide when a run starts by itself, so there is nothing to decide without a schedule.
    AnimatedVisibility(schedule.frequency != BackupFrequency.Manual) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ServerSection(stringResource(R.string.server_conditions))
            GallerySwitchSettingRow(
                stringResource(R.string.server_wifi),
                schedule.unmeteredOnly,
                { onChange(schedule.copy(unmeteredOnly = it)) },
                Modifier.testTag("server-wifi"),
            )
            GallerySwitchSettingRow(
                stringResource(R.string.server_charging),
                schedule.chargingOnly,
                { onChange(schedule.copy(chargingOnly = it)) },
                Modifier.testTag("server-charging"),
            )
            GallerySwitchSettingRow(
                stringResource(R.string.server_battery),
                schedule.batteryNotLow,
                { onChange(schedule.copy(batteryNotLow = it)) },
                Modifier.testTag("server-battery"),
            )
        }
    }
}
