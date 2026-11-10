package com.librestatic.lightforge

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

private fun usbPermissionAction(context: Context) = "${context.packageName}.action.IMPORT_USB_PERMISSION"

/** True when the user already allowed [device] or allows it now. The broadcast is package-scoped. */
internal suspend fun requestUsbPermission(context: Context, device: UsbDevice): Boolean {
    val usb = context.getSystemService(UsbManager::class.java) ?: return false
    if (usb.hasPermission(device)) return true
    val app = context.applicationContext
    val action = usbPermissionAction(app)
    return suspendCancellableCoroutine { continuation ->
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (intent.action != action) return
                runCatching { app.unregisterReceiver(this) }
                if (continuation.isActive) continuation.resume(usb.hasPermission(device))
            }
        }
        ContextCompat.registerReceiver(app, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        continuation.invokeOnCancellation { runCatching { app.unregisterReceiver(receiver) } }
        // The system adds the device and result extras, so the PendingIntent has to be mutable.
        val pending = PendingIntent.getBroadcast(
            app, 0, Intent(action).setPackage(app.packageName), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        usb.requestPermission(device, pending)
    }
}
