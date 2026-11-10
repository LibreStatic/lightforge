package com.librestatic.lightforge

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.librestatic.lightforge.core.preferences.GallerySettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The component state [ImportAttachActivity] must have for the setting; pure so it can be tested. */
internal fun attachComponentState(settingEnabled: Boolean): Int =
    if (settingEnabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED

/**
 * Keeps [ImportAttachActivity] enabled only while "Offer to import when a camera is connected" is on.
 * While it is disabled the system does not offer the app when a camera is plugged in.
 */
internal object ImportAttachOffer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Applies the stored setting now (it may come from a restored backup) and follows later changes. */
    fun install(context: Context) {
        val app = context.applicationContext
        scope.launch {
            GallerySettingsRepository(app).settings
                .map { it.library.offerImportOnCameraConnect }
                .distinctUntilChanged()
                .collect { enabled -> runCatching { apply(app, enabled) } }
        }
    }

    private fun apply(context: Context, enabled: Boolean) {
        val component = ComponentName(context, ImportAttachActivity::class.java)
        val wanted = attachComponentState(enabled)
        val manager = context.packageManager
        if (manager.getComponentEnabledSetting(component) == wanted) return
        manager.setComponentEnabledSetting(component, wanted, PackageManager.DONT_KILL_APP)
    }
}
