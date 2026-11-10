package com.librestatic.lightforge.feature.widget

import android.content.Context

/** Per-widget person choice and last shown photo, keyed by appWidgetId. */
internal class PersonWidgetStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("lightforge_widget_person", Context.MODE_PRIVATE)

    fun personId(widgetId: Int): String? = prefs.getString("person_$widgetId", null)
    fun lastPhoto(widgetId: Int): Long? = prefs.getLong("last_$widgetId", -1L).takeIf { it >= 0 }

    fun choose(widgetId: Int, clusterId: String) {
        prefs.edit().putString("person_$widgetId", clusterId).remove("last_$widgetId").apply()
    }

    fun rememberPhoto(widgetId: Int, mediaStoreId: Long) {
        prefs.edit().putLong("last_$widgetId", mediaStoreId).apply()
    }

    fun dropPhoto(widgetId: Int) {
        prefs.edit().remove("last_$widgetId").apply()
    }

    fun delete(widgetId: Int) {
        prefs.edit().remove("person_$widgetId").remove("last_$widgetId").apply()
    }
}
