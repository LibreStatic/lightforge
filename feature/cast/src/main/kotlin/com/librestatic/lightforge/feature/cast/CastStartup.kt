package com.librestatic.lightforge.feature.cast

import android.content.Context

object CastStartup {
    /** Removes converted media a killed process left behind; call once from Application.onCreate. */
    fun clearStaleCache(context: Context) {
        CastCache.clearInBackground(context)
    }
}
