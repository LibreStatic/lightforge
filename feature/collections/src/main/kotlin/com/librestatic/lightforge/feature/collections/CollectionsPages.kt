package com.librestatic.lightforge.feature.collections

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import com.librestatic.lightforge.core.designsystem.rememberGalleryReducedMotion

/** Opens the other pages of Collections from its home. */
internal class CollectionsPageActions(val openShortcuts: () -> Unit, val openManage: () -> Unit)

internal val LocalCollectionsPages = staticCompositionLocalOf { CollectionsPageActions({}, {}) }

private enum class CollectionsPage { Home, Shortcuts, Servers, Manage }

/** The home of Collections, the full list of shortcuts, the albums from servers and the screen that arranges it all. */
@Composable
internal fun CollectionsPages(
    home: @Composable () -> Unit,
    allShortcuts: @Composable (onBack: () -> Unit, onManage: () -> Unit) -> Unit,
    servers: @Composable (onBack: () -> Unit) -> Unit,
    manage: @Composable (onBack: () -> Unit) -> Unit,
    serversOpen: Boolean,
    onServersOpen: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** An album from a server was just added: closes the other pages to show it at home. */
    arrived: Boolean = false,
    /** The home does not show those albums, so the new one is shown in their own page. */
    arrivesAtServers: Boolean = false,
) {
    var shortcutsOpen by rememberSaveable { mutableStateOf(false) }
    var manageOpen by rememberSaveable { mutableStateOf(false) }
    remember(arrived) {
        if (arrived) {
            shortcutsOpen = false
            manageOpen = false
            onServersOpen(arrivesAtServers)
        }
        arrived
    }
    val page = when {
        manageOpen -> CollectionsPage.Manage
        serversOpen -> CollectionsPage.Servers
        shortcutsOpen -> CollectionsPage.Shortcuts
        else -> CollectionsPage.Home
    }
    val actions = remember { CollectionsPageActions({ shortcutsOpen = true }, { manageOpen = true }) }
    val still = rememberGalleryReducedMotion()
    // The home keeps its scroll position while another page covers it.
    val holder = rememberSaveableStateHolder()
    AnimatedContent(
        page,
        modifier.fillMaxSize(),
        transitionSpec = {
            val forward = if (targetState.ordinal > initialState.ordinal) 1 else -1
            if (still) EnterTransition.None togetherWith ExitTransition.None
            else (fadeIn() + slideInHorizontally { forward * it / 12 }) togetherWith (fadeOut() + slideOutHorizontally { -forward * it / 12 })
        },
        label = "collections-pages",
    ) { shown ->
        when (shown) {
            CollectionsPage.Home -> holder.SaveableStateProvider("home") {
                CompositionLocalProvider(LocalCollectionsPages provides actions, content = home)
            }
            CollectionsPage.Shortcuts -> holder.SaveableStateProvider("shortcuts") {
                allShortcuts({ shortcutsOpen = false }, { manageOpen = true })
            }
            CollectionsPage.Servers -> holder.SaveableStateProvider("servers") { servers { onServersOpen(false) } }
            CollectionsPage.Manage -> manage { manageOpen = false }
        }
    }
}
