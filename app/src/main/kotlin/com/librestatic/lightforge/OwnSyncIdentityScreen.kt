package com.librestatic.lightforge

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.browse.OwnStorageBrowserFactory
import com.librestatic.lightforge.feature.remotealbums.RemoteIdentity
import com.librestatic.lightforge.feature.remotealbums.RemoteIdentityContent
import com.librestatic.lightforge.feature.remotebackup.RemoteBackupProfiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Who the server of a folder task says it is. Nothing changes unless the person accepts it. */
@Composable
internal fun OwnSyncIdentityScreen(profile: RemoteProfile, onClose: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var attempt by remember { mutableIntStateOf(0) }
    var identity by remember { mutableStateOf<RemoteIdentity>(RemoteIdentity.Looking) }
    var accepting by remember { mutableStateOf(false) }
    LaunchedEffect(profile, attempt) {
        identity = RemoteIdentity.Looking
        identity = withContext(Dispatchers.IO) { RemoteIdentity.ask(OwnStorageBrowserFactory(), profile) }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        RemoteIdentityContent(
            serverName = profile.name,
            identity = identity,
            alsoCopies = remember(profile) { RemoteBackupProfiles.read(context).any { it.id == profile.id } },
            onAccept = { shown ->
                if (!accepting) {
                    accepting = true
                    scope.launch {
                        withContext(Dispatchers.IO) { acceptServerIdentity(context, profile, shown) }
                        onClose()
                    }
                }
            },
            onTryAgain = {
                // The server showed the accepted identity again: the task can go on.
                if (identity == RemoteIdentity.Same) onClose() else attempt++
            },
            onRefuse = onClose,
        )
    }
}
