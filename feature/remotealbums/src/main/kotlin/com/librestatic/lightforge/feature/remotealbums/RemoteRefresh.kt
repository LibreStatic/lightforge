package com.librestatic.lightforge.feature.remotealbums

import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.designsystem.GalleryCircularProgressIndicator
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import kotlinx.coroutines.delay

/** Always in the bar at the top. While the server is being read it turns, in the same place. */
@Composable
internal fun RemoteRefreshButton(refreshing: Boolean, onRefresh: () -> Unit) {
    val label = stringResource(if (refreshing) R.string.remote_view_updating else R.string.remote_albums_refresh)
    IconButton(onRefresh, Modifier.testTag("remote-refresh").semantics { contentDescription = label }, enabled = !refreshing) {
        if (refreshing) GalleryCircularProgressIndicator(Modifier.size(22.dp)) else Icon(GalleryIcons.Refresh, null)
    }
}

/**
 * Pulling down reads the server again. The circle at the top only turns for who pulled: what the app reads by
 * itself is told by the button and by the notice at the bottom.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RemotePullToRefresh(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(pulled, refreshing) {
        if (pulled && !refreshing) {
            // It takes an instant to begin, and one that ends at once would only blink.
            delay(300)
            pulled = false
        }
    }
    val state = rememberPullToRefreshState()
    Box(
        modifier.pullToRefresh(
            isRefreshing = pulled,
            state = state,
            enabled = enabled,
            onRefresh = {
                pulled = true
                if (!refreshing) onRefresh()
            },
        )
    ) {
        content()
        PullToRefreshDefaults.Indicator(state, isRefreshing = pulled, Modifier.align(Alignment.TopCenter))
    }
}

/** How old what is on screen is. The line is always there, so nothing moves when it changes. */
@Composable
internal fun RemoteUpdatedText(atMillis: Long, refreshing: Boolean, modifier: Modifier = Modifier) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(atMillis, lifecycle) {
        // Nobody reads it while the app is not in front.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(20_000)
            }
        }
    }
    val text =
        when {
            refreshing -> stringResource(R.string.remote_view_updating)
            atMillis <= 0 -> ""
            now - atMillis < DateUtils.MINUTE_IN_MILLIS -> stringResource(R.string.remote_view_updated_now)
            else ->
                stringResource(
                    R.string.remote_view_updated,
                    DateUtils.getRelativeTimeSpanString(atMillis, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE),
                )
        }
    Text(
        text,
        modifier.testTag("remote-updated"),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
}
