package com.librestatic.lightforge.feature.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * Redraws the widgets that show memories or a person as soon as dates or people are hidden or shown again, so that
 * a hidden photo does not stay on the home screen until their next period.
 */
object MemoryWidgetRefresh {
    private const val TAG = "MemoryWidgetRefresh"

    fun install(context: Context) {
        val application = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching {
                MemoryWidgetProvider.database(application).libraryDao().observeHiddenFromMemories()
                    .distinctUntilChanged()
                    // The first value is what the widgets already show.
                    .drop(1)
                    .catch { Log.w(TAG, "Hidden memories could not be watched", it) }
                    .collect { refresh(application) }
            }.onFailure { Log.w(TAG, "Hidden memories could not be watched", it) }
        }
    }

    private fun refresh(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        for (provider in listOf(OnThisDayWidgetProvider::class.java, PersonWidgetProvider::class.java)) {
            val ids = manager.getAppWidgetIds(ComponentName(context, provider))
            if (ids.isEmpty()) continue
            context.sendBroadcast(
                Intent(context, provider).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids),
            )
        }
    }
}
