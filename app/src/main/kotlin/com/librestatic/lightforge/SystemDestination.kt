package com.librestatic.lightforge

import android.content.Intent
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** Action of the intent that shortcuts, the Quick Settings tile and widgets send to open a screen. */
internal const val ACTION_OPEN_DESTINATION = "com.librestatic.lightforge.action.OPEN_DESTINATION"
internal const val EXTRA_DESTINATION = "com.librestatic.lightforge.extra.DESTINATION"
internal const val EXTRA_DESTINATION_DATE = "com.librestatic.lightforge.extra.DESTINATION_DATE"
internal const val EXTRA_DESTINATION_PERSON_ID = "com.librestatic.lightforge.extra.DESTINATION_PERSON_ID"

internal const val DestinationSearch = "search"
internal const val DestinationTrash = "trash"
internal const val DestinationPrivateAlbum = "private_album"
internal const val DestinationOnThisDay = "on_this_day"
internal const val DestinationPerson = "person"
internal const val DestinationPeople = "people"
internal const val DestinationImport = "import"

/** A screen a system entry point asks to open. */
internal sealed interface SystemDestination {
    data object Search : SystemDestination
    data object Trash : SystemDestination
    /** Only navigates; the private album's own biometric gate still decides whether it opens. */
    data object PrivateAlbum : SystemDestination
    data class OnThisDay(val date: LocalDate) : SystemDestination
    data class Person(val clusterId: String) : SystemDestination
    data object People : SystemDestination
    /** The import-from-device flow; the attach notification and the import progress notifications open it. */
    data object Import : SystemDestination
}

/**
 * The destination an intent asks to open, or null when it is none or malformed. The intent can come from
 * any app, so unknown names, oversized values and bad dates are all dropped.
 */
internal fun systemDestinationFromIntent(action: String?, destination: String?, date: String?, personId: String?): SystemDestination? {
    if (action != ACTION_OPEN_DESTINATION) return null
    return when (destination) {
        DestinationSearch -> SystemDestination.Search
        DestinationTrash -> SystemDestination.Trash
        DestinationPrivateAlbum -> SystemDestination.PrivateAlbum
        DestinationImport -> SystemDestination.Import
        DestinationPeople -> SystemDestination.People
        DestinationOnThisDay -> date?.takeIf { it.length == IsoDateLength }?.let {
            try { LocalDate.parse(it) } catch (_: DateTimeParseException) { null }
        }?.let(SystemDestination::OnThisDay)
        DestinationPerson -> personId?.takeIf { it.isNotBlank() && it.length <= MaxClusterIdLength }
            ?.let(SystemDestination::Person)
        else -> null
    }
}

internal fun Intent.systemDestination(): SystemDestination? = systemDestinationFromIntent(
    action,
    getStringExtra(EXTRA_DESTINATION),
    getStringExtra(EXTRA_DESTINATION_DATE),
    getStringExtra(EXTRA_DESTINATION_PERSON_ID),
)

/**
 * The intent that opens [destination] in this app; the one shortcuts and the tile send. The flags hand it to the
 * open window: extras do not count when Android compares intents, so without them it may only bring the app forward.
 */
internal fun systemDestinationIntent(context: android.content.Context, destination: String): Intent =
    Intent(ACTION_OPEN_DESTINATION)
        .setClass(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .putExtra(EXTRA_DESTINATION, destination)

private const val IsoDateLength = 10
private const val MaxClusterIdLength = 128
