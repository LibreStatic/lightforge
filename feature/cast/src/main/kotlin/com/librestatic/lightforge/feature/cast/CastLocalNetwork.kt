package com.librestatic.lightforge.feature.cast

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

object CastLocalNetwork {
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

    /** The permission is only enforced on Android 17 (API 37) for apps that target it. */
    fun isRequired(sdk: Int, targetSdk: Int): Boolean = sdk >= 37 && targetSdk >= 37

    fun isGranted(context: Context): Boolean =
        !isRequired(Build.VERSION.SDK_INT, context.applicationInfo.targetSdkVersion) ||
            context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
}
