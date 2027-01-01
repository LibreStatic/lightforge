package com.librestatic.lightforge.feature.remotealbums

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryShapes
import com.librestatic.lightforge.core.designsystem.GalleryTopAppBar
import com.librestatic.lightforge.core.remotestorage.RemoteAuthKind
import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowserFactory
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath

internal val RemoteProblem.isIdentity: Boolean
    get() = this == RemoteProblem.ServerUnconfirmed || this == RemoteProblem.ServerChanged

/** What a server shows of who it is, next to what the person confirmed before. */
sealed interface RemoteIdentity {
    data object Looking : RemoteIdentity

    /** [before] is null when the person never confirmed this server. */
    data class Different(val before: String?, val now: String) : RemoteIdentity

    /** It is the confirmed one again. */
    data object Same : RemoteIdentity

    data class Failed(val problem: RemoteProblem) : RemoteIdentity

    companion object {
        /**
         * Asks the server of [profile] who it is, without what the person signs in with: neither the password nor the key is
         * read or sent, whatever the server shows. No sign-in is tried either, so nothing counts towards a lockout: the
         * connection stops once the identity was shown, and the stand-in that takes their place never leaves. Blocking.
         */
        fun ask(browsers: RemoteBrowserFactory, profile: RemoteProfile): RemoteIdentity =
            try {
                browsers.connect(
                    profile.copy(authKind = RemoteAuthKind.PASSWORD),
                    RemoteCredentials.Password(charArrayOf('-')),
                    RemoteCancellation(identityOnly = true),
                ).use { it.stat(RemotePath.Root) }
                Same
            } catch (error: RemoteStorageException) {
                val shown = error.observedHostKey
                when {
                    shown != null && (error.failure == RemoteFailure.IDENTITY_CHANGED || error.failure == RemoteFailure.IDENTITY_REQUIRED) ->
                        Different(profile.trustedHostKey, shown)
                    // It got as far as signing in, so it showed the confirmed identity.
                    error.failure == RemoteFailure.AUTHENTICATION -> Same
                    else -> Failed(RemoteProblem.of(error))
                }
            }
    }
}

/** Where the person looks at the identity of a server and decides. Nothing changes unless they press the button to accept. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemoteIdentityContent(
    serverName: String,
    identity: RemoteIdentity,
    /** Whether copies are also sent to this server, which the answer counts for too. */
    alsoCopies: Boolean,
    onAccept: (String) -> Unit,
    onTryAgain: () -> Unit,
    onRefuse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize().testTag("remote-identity"), horizontalAlignment = Alignment.CenterHorizontally) {
        GalleryTopAppBar(
            title = stringResource(R.string.remote_identity_title),
            subtitle = serverName,
            onBack = onRefuse,
            navigationContentDescription = stringResource(R.string.remote_albums_back),
        )
        Column(
            Modifier.widthIn(max = 720.dp).verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (identity) {
                RemoteIdentity.Looking -> {
                    CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                    Text(stringResource(R.string.remote_identity_looking), Modifier.align(Alignment.CenterHorizontally))
                }
                RemoteIdentity.Same -> {
                    Text(stringResource(R.string.remote_identity_same))
                    Button(onClick = onTryAgain) { Text(stringResource(R.string.remote_albums_retry)) }
                }
                is RemoteIdentity.Failed -> {
                    Text(problemText(identity.problem))
                    Button(onClick = onTryAgain) { Text(stringResource(R.string.remote_albums_retry)) }
                }
                is RemoteIdentity.Different -> {
                    val changed = identity.before != null
                    Surface(
                        shape = GalleryShapes.Card,
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ) {
                        Text(
                            stringResource(if (changed) R.string.remote_identity_changed_body else R.string.remote_identity_new_body),
                            Modifier.fillMaxWidth().padding(16.dp),
                        )
                    }
                    identity.before?.let { Code(stringResource(R.string.remote_identity_before), it, "remote-identity-before") }
                    Code(stringResource(R.string.remote_identity_now), identity.now, "remote-identity-now")
                    Text(stringResource(R.string.remote_identity_nothing_sent))
                    if (alsoCopies) Text(stringResource(R.string.remote_identity_copies))
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(onClick = { onAccept(identity.now) }, modifier = Modifier.testTag("remote-identity-accept")) {
                            Text(stringResource(R.string.remote_identity_accept))
                        }
                        // The safe answer is the one that stands out.
                        Button(onClick = onRefuse, modifier = Modifier.testTag("remote-identity-refuse")) {
                            Text(stringResource(R.string.remote_identity_refuse))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Code(label: String, code: String, tag: String) {
    Surface(
        shape = GalleryShapes.Card,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            // In groups of four, as the steps that connect a server show it.
            SelectionContainer { Text(code.removePrefix("SHA256:").chunked(4).joinToString(" "), Modifier.testTag(tag), fontFamily = FontFamily.Monospace) }
        }
    }
}
