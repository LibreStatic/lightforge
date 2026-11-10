package com.librestatic.lightforge.feature.cast

import android.content.Context
import android.net.wifi.WifiManager

/** Holds the Wi-Fi multicast lock while SSDP discovery runs; many devices drop multicast packets otherwise. */
class MulticastLockHolder(context: Context) {
    private val lock = context.applicationContext.getSystemService(WifiManager::class.java)
        ?.createMulticastLock("lightforge-cast")
        ?.apply { setReferenceCounted(false) }

    fun acquire() {
        runCatching { lock?.acquire() }
    }

    fun release() {
        runCatching { if (lock?.isHeld == true) lock.release() }
    }
}
