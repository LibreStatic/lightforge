package com.librestatic.lightforge.feature.privatealbum

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/**
 * Asks for the screen lock as soon as the locked album is shown, both on entering it and on coming
 * back to the app. It asks once per visit: after a cancel the person decides with the Unlock button.
 *
 * Keep it composed while the album is on screen, or a failed attempt would count as a new visit.
 */
@Composable
internal fun PrivateAlbumAutoUnlock(locked: Boolean, onUnlock: () -> Unit) {
    val unlock by rememberUpdatedState(onUnlock)
    var visit by remember { mutableIntStateOf(0) }
    var asked by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { visit++ }
    LaunchedEffect(visit, locked) {
        if (locked && visit > asked) {
            asked = visit
            unlock()
        }
    }
}
