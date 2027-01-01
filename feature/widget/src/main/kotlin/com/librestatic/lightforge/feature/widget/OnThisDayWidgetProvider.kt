package com.librestatic.lightforge.feature.widget

import android.appwidget.AppWidgetManager
import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import android.util.Log
import android.widget.RemoteViews
import java.time.LocalDate
import java.time.ZoneId

/** Cover photo of the same day in a previous year, captioned "N years ago". */
class OnThisDayWidgetProvider : MemoryWidgetProvider() {
    private companion object {
        const val TAG = "OnThisDayWidget"
        val dispatcher = WidgetUpdateDispatcher(onFailure = { Log.w(TAG, "Widget update failed", it) })
    }

    override val updates get() = dispatcher
    override val tag get() = TAG

    override fun buildViews(context: Context, manager: AppWidgetManager, id: Int,
        ticket: WidgetUpdateDispatcher.Ticket): RemoteViews? {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val dao = runCatching { database(context).libraryDao() }.getOrNull()
        val memory = dao?.let {
            runCatching { OnThisDaySelection.select(today, zone) { from, to -> it.widgetHighlightCoverId(from, to) } }
                .onFailure { Log.w(TAG, "Memory query failed", it) }.getOrNull()
        }
        if (!ticket.isActive) return null
        val bitmap = memory?.let {
            val uri = ContentUris.withAppendedId(
                if (com.librestatic.lightforge.core.model.MislabelledMedia.indexedAsVideo("external", it.coverMediaStoreId, false)) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                else MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                it.coverMediaStoreId,
            )
            decode(context, manager, id, uri, ticket, TAG)
        }
        if (!ticket.isActive) return null
        val caption = if (memory != null && bitmap != null) {
            context.resources.getQuantityString(R.plurals.widget_on_this_day_caption, memory.yearsAgo, memory.yearsAgo)
        } else null
        return MemoryWidgetRenderer.render(
            context, bitmap, caption,
            emptyText = context.getString(R.string.widget_on_this_day_empty),
            contentDescription = caption,
            appearance = appearance(context),
        ).apply {
            val destination = if (memory != null && bitmap != null) WidgetDestination.OnThisDay(today.toString()) else null
            setOnClickPendingIntent(R.id.widget_container, WidgetAppIntents.open(context, id, destination))
        }
    }
}
