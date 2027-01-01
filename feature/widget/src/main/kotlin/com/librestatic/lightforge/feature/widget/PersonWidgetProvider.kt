package com.librestatic.lightforge.feature.widget

import android.appwidget.AppWidgetManager
import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import android.util.Log
import android.widget.RemoteViews
import com.librestatic.lightforge.core.ml.PersonClusteringMlEngine

/** Rotates photos of one chosen person; falls back to the empty state if they stop qualifying. */
class PersonWidgetProvider : MemoryWidgetProvider() {
    private companion object {
        const val TAG = "PersonWidget"
        val dispatcher = WidgetUpdateDispatcher(onFailure = { Log.w(TAG, "Widget update failed", it) })
    }

    override val updates get() = dispatcher
    override val tag get() = TAG

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val store = PersonWidgetStore(context)
        appWidgetIds.forEach(store::delete)
        super.onDeleted(context, appWidgetIds)
    }

    override fun buildViews(context: Context, manager: AppWidgetManager, id: Int,
        ticket: WidgetUpdateDispatcher.Ticket): RemoteViews? {
        val store = PersonWidgetStore(context)
        val clusterId = store.personId(id)
        val content = if (clusterId == null) PersonWidgetContent.Empty else runCatching {
            val dao = database(context).personDao()
            // Re-checked on every update: the person may have been hidden, renamed or deleted.
            val person = dao.widgetPerson(clusterId, PersonClusteringMlEngine.AlgorithmVersion)
            val ids = if (person == null) emptyList() else
                dao.widgetPersonMediaIds(clusterId, PersonWidgetSelection.PHOTO_LIMIT)
            PersonWidgetSelection.next(person, ids, store.lastPhoto(id))
        }.onFailure { Log.w(TAG, "Person query failed", it) }.getOrDefault(PersonWidgetContent.Empty)
        if (!ticket.isActive) return null
        val photo = content as? PersonWidgetContent.Photo
        val bitmap = photo?.let {
            val uri = ContentUris.withAppendedId(
                if (com.librestatic.lightforge.core.model.MislabelledMedia.indexedAsVideo("external", it.mediaStoreId, false)) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                else MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                it.mediaStoreId,
            )
            decode(context, manager, id, uri, ticket, TAG)
        }
        if (!ticket.isActive) return null
        if (photo != null && bitmap != null) store.rememberPhoto(id, photo.mediaStoreId) else store.dropPhoto(id)
        val shown = photo != null && bitmap != null
        return MemoryWidgetRenderer.render(
            context, bitmap, if (shown) photo?.name else null,
            emptyText = context.getString(R.string.widget_person_empty),
            contentDescription = photo?.let {
                if (it.name == null) context.getString(R.string.widget_content_description)
                else context.getString(R.string.widget_person_content_description, it.name)
            },
            appearance = appearance(context),
        ).apply {
            val destination = if (shown && clusterId != null) WidgetDestination.Person(clusterId) else null
            setOnClickPendingIntent(R.id.widget_container, WidgetAppIntents.open(context, id, destination))
        }
    }
}
