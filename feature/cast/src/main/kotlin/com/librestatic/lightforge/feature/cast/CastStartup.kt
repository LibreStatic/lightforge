package com.librestatic.lightforge.feature.cast

import android.content.Context
import kotlin.concurrent.thread

object CastStartup {
    /** Removes converted media a killed process left behind; call once from Application.onCreate. */
    fun clearStaleCache(context: Context) {
        val app = context.applicationContext
        thread(name = "cast-cache-clean", isDaemon = true) { runCatching { CastCache.clear(app) } }
    }
}
