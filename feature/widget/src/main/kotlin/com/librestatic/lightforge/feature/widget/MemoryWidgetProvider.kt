package com.librestatic.lightforge.feature.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.util.Log
import android.util.Size
import android.widget.RemoteViews
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.GalleryDatabaseFactory
import com.librestatic.lightforge.core.preferences.AppearanceSettings
import com.librestatic.lightforge.core.preferences.GallerySettingsRepository
import com.librestatic.lightforge.core.thumbnail.NativeImageDecoder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Shared plumbing of the database-backed widgets. Callbacks only enqueue; selection, decoding and
 * delivery run on the dispatcher's worker, exactly like GalleryWidgetProvider.
 */
abstract class MemoryWidgetProvider : AppWidgetProvider() {
    internal abstract val updates: WidgetUpdateDispatcher
    internal abstract val tag: String

    /** Complete views for [id], or null to leave the widget as it is (update no longer wanted). */
    internal abstract fun buildViews(context: Context, manager: AppWidgetManager, id: Int,
        ticket: WidgetUpdateDispatcher.Ticket): RemoteViews?

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        enqueue(context, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> enqueue(context, null)
            else -> super.onReceive(context, intent)
        }
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager,
        appWidgetId: Int, newOptions: Bundle) {
        enqueue(context, intArrayOf(appWidgetId))
    }

    override fun onDisabled(context: Context) {
        updates.cancelAll()
        super.onDisabled(context)
    }

    private fun enqueue(context: Context, ids: IntArray?) {
        val result = goAsync()
        val application = context.applicationContext
        updates.submit(ids, finish = { result?.finish() }) { requested, ticket ->
            val manager = AppWidgetManager.getInstance(application)
            val component = ComponentName(application, this::class.java)
            val installed = manager.getAppWidgetIds(component)
            val targets = if (requested == null) installed else installed.filter { it in requested }.toIntArray()
            for (id in targets) {
                if (!ticket.isActive) break
                val views = buildViews(application, manager, id, ticket) ?: continue
                if (!ticket.isActive) break
                // A widget may have been removed while its thumbnail was decoding.
                if (id !in manager.getAppWidgetIds(component)) continue
                ticket.publish { manager.updateAppWidget(id, views) }
            }
        }
    }

    internal companion object {
        private const val APPEARANCE_READ_MILLIS = 1_000L

        fun database(context: Context): GalleryDatabase = GalleryDatabaseFactory.open(context.applicationContext)

        fun appearance(context: Context): AppearanceSettings = runCatching {
            runBlocking {
                withTimeoutOrNull(APPEARANCE_READ_MILLIS) { GallerySettingsRepository(context).settings.first().appearance }
            }
        }.getOrNull() ?: AppearanceSettings()

        fun decode(context: Context, manager: AppWidgetManager, id: Int, uri: Uri,
            ticket: WidgetUpdateDispatcher.Ticket, tag: String): Bitmap? {
            val options = manager.getAppWidgetOptions(id)
            val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180)
            val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180)
            val maxSize = maxOf(width, height).coerceIn(64, 512)
            if (!ticket.isActive) return null
            val signal = CancellationSignal()
            return try {
                NativeImageDecoder(context).thumbnail(uri, Size(maxSize, maxSize), signal)
            } catch (failure: Exception) {
                Log.w(tag, "Failed to load widget thumbnail", failure)
                null
            } finally {
                if (!ticket.isActive) signal.cancel()
            }
        }
    }
}
