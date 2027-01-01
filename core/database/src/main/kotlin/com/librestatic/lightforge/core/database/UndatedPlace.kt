package com.librestatic.lightforge.core.database

/** Before 1990 a file date is what a camera or a memory card writes when it does not know the time. */
private const val FirstBelievableSeconds = 631_152_000L

/**
 * Where an item without a capture date goes in the timeline: the day the file was last written when that was before
 * it came to the phone, as with a copied or restored file, and otherwise the day it came.
 */
fun undatedPlaceMillis(dateAddedSeconds: Long, dateModifiedSeconds: Long): Long =
    (if (dateModifiedSeconds in FirstBelievableSeconds until dateAddedSeconds) dateModifiedSeconds else dateAddedSeconds) * 1_000

/** [undatedPlaceMillis] inside a statement over media_items. */
internal const val UndatedPlaceSql =
    "(CASE WHEN dateModifiedSeconds >= $FirstBelievableSeconds AND dateModifiedSeconds < dateAddedSeconds " +
        "THEN dateModifiedSeconds ELSE dateAddedSeconds END) * 1000"
