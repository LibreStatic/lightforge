package com.librestatic.lightforge

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.core.app.NotificationCompat
import com.librestatic.lightforge.core.preferences.GallerySettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import com.librestatic.lightforge.feature.importer.R as ImportR

/** What to do when a camera is plugged in; pure so it can be tested. */
internal enum class AttachOffer { Nothing, Notify, OpenImport }

internal fun attachOffer(settingEnabled: Boolean, notificationsAllowed: Boolean): AttachOffer = when {
    !settingEnabled -> AttachOffer.Nothing
    notificationsAllowed -> AttachOffer.Notify
    // No way to show a notification: the system just launched us in the foreground, so open the flow itself.
    else -> AttachOffer.OpenImport
}

/**
 * Receives USB_DEVICE_ATTACHED for still-image devices and shows nothing. With "Offer to import when a
 * camera is connected" off (the default) it finishes silently; on, it posts a notification whose tap
 * opens the import flow. No import starts without the user's choice.
 */
class ImportAttachActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { offer(this) }
        finish()
    }

    private fun offer(context: Context) {
        val enabled = runBlocking {
            withTimeoutOrNull(SettingsTimeoutMillis) {
                GallerySettingsRepository(context.applicationContext).settings.first().library.offerImportOnCameraConnect
            }
        } ?: false
        val manager = context.getSystemService(NotificationManager::class.java)
        val allowed = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
            manager.areNotificationsEnabled()
        val open = systemDestinationIntent(context, DestinationImport)
        when (attachOffer(enabled, allowed)) {
            AttachOffer.Nothing -> Unit
            AttachOffer.OpenImport -> startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            AttachOffer.Notify -> {
                manager.createNotificationChannel(
                    NotificationChannel(
                        ChannelId, context.getString(ImportR.string.importer_attach_channel), NotificationManager.IMPORTANCE_DEFAULT,
                    ),
                )
                val tap = PendingIntent.getActivity(
                    context, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                manager.notify(
                    NotificationId,
                    NotificationCompat.Builder(context, ChannelId)
                        .setSmallIcon(android.R.drawable.stat_sys_download)
                        .setContentTitle(context.getString(ImportR.string.importer_attach_title))
                        .setContentText(context.getString(ImportR.string.importer_attach_text))
                        .setContentIntent(tap)
                        .setAutoCancel(true)
                        .setCategory(NotificationCompat.CATEGORY_EVENT)
                        .build(),
                )
            }
        }
    }

    private companion object {
        const val ChannelId = "import-camera-attached"
        const val NotificationId = 0x50000013
        const val SettingsTimeoutMillis = 1_500L
    }
}
