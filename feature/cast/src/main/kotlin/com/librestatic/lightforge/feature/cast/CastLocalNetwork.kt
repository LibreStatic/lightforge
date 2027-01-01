package com.librestatic.lightforge.feature.cast

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

object CastLocalNetwork {
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

    /**
     * From Android 17 (API 37) on, whatever the app targets: Android only grants it silently to older apps that
     * do not declare it. This one does, so until the person allows it every local packet is refused.
     */
    fun isRequired(sdk: Int): Boolean = sdk >= 37

    fun isGranted(context: Context): Boolean =
        !isRequired(Build.VERSION.SDK_INT) ||
            context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
}
