package com.librestatic.lightforge

import android.content.Context
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.librestatic.lightforge.core.preferences.GallerySettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** What to do with the private album launcher shortcut for a setting value; pure so it can be tested. */
internal data class PrivateShortcutPlan(val publish: Boolean, val removeDynamic: Boolean, val enablePinned: Boolean, val disablePinned: Boolean)

internal fun privateShortcutPlan(enabled: Boolean) = PrivateShortcutPlan(
    publish = enabled,
    removeDynamic = !enabled,
    enablePinned = enabled,
    disablePinned = !enabled,
)

/**
 * Publishes the opt-in private album shortcut while the setting is on and withdraws it (pinned copies
 * included) when it is off. The shortcut only opens the album's gate; it never unlocks anything.
 */
internal object PrivateAlbumShortcut {
    const val Id = "private_album"

    /** Applies the saved setting now and again on every change, so toggling, importing and app start agree. */
    fun install(context: Context) {
        val app = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            GallerySettingsRepository(app).settings
                .map { it.security.privateAlbumShortcut }
                .distinctUntilChanged()
                .collect { runCatching { sync(app, it) } }
        }
    }

    fun sync(context: Context, enabled: Boolean) {
        val plan = privateShortcutPlan(enabled)
        if (plan.publish) {
            val shortcut = ShortcutInfoCompat.Builder(context, Id)
                .setShortLabel(context.getString(R.string.shortcut_private_album_short))
                .setLongLabel(context.getString(R.string.shortcut_private_album_long))
                .setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut_private_album))
                .setIntent(systemDestinationIntent(context, DestinationPrivateAlbum))
                .setRank(0)
                .build()
            ShortcutManagerCompat.setDynamicShortcuts(context, listOf(shortcut))
            if (plan.enablePinned) ShortcutManagerCompat.enableShortcuts(context, listOf(shortcut))
        }
        if (plan.removeDynamic) ShortcutManagerCompat.removeDynamicShortcuts(context, listOf(Id))
        if (plan.disablePinned) {
            ShortcutManagerCompat.disableShortcuts(context, listOf(Id), context.getString(R.string.shortcut_private_album_disabled))
        }
    }
}
