package com.librestatic.lightforge.feature.widget

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/** Where a widget tap should land. Null destination means the plain launcher intent. */
internal sealed interface WidgetDestination {
    data class OnThisDay(val isoDate: String) : WidgetDestination
    data class Person(val clusterId: String) : WidgetDestination
}

/**
 * Sender side of the app's destination intent. The widget module cannot depend on :app, so the
 * contract is spelled out as constants and an explicit component by class name.
 */
internal object WidgetAppIntents {
    const val ACTION_OPEN_DESTINATION = "com.librestatic.lightforge.action.OPEN_DESTINATION"
    const val EXTRA_DESTINATION = "com.librestatic.lightforge.extra.DESTINATION"
    const val EXTRA_DESTINATION_DATE = "com.librestatic.lightforge.extra.DESTINATION_DATE"
    const val EXTRA_DESTINATION_PERSON_ID = "com.librestatic.lightforge.extra.DESTINATION_PERSON_ID"
    const val DESTINATION_ON_THIS_DAY = "on_this_day"
    const val DESTINATION_PERSON = "person"
    const val DESTINATION_PEOPLE = "people"
    private const val MAIN_ACTIVITY = "com.librestatic.lightforge.MainActivity"

    fun open(context: Context, widgetId: Int, destination: WidgetDestination?): PendingIntent {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(Intent.ACTION_MAIN).setPackage(context.packageName).addCategory(Intent.CATEGORY_LAUNCHER)
        val intent = when (destination) {
            null -> launch
            is WidgetDestination.OnThisDay -> destinationIntent(context)
                .putExtra(EXTRA_DESTINATION, DESTINATION_ON_THIS_DAY)
                .putExtra(EXTRA_DESTINATION_DATE, destination.isoDate)
            is WidgetDestination.Person -> destinationIntent(context)
                .putExtra(EXTRA_DESTINATION, DESTINATION_PERSON)
                .putExtra(EXTRA_DESTINATION_PERSON_ID, destination.clusterId)
        }
        return PendingIntent.getActivity(context, widgetId, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** The People screen, for when there is nobody to choose yet. */
    fun people(context: Context): Intent = destinationIntent(context).putExtra(EXTRA_DESTINATION, DESTINATION_PEOPLE)

    private fun destinationIntent(context: Context) = Intent(ACTION_OPEN_DESTINATION)
        .setComponent(ComponentName(context.packageName, MAIN_ACTIVITY))
        // Deliver it to the open window; otherwise Android may only bring the app forward.
        .addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
        )
}
