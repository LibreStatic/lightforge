package com.librestatic.lightforge.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A photo or video of a server collection that is shown in Photos. The file stays on the server; this is what the
 * timeline and the viewer need to list it, and what the person decided about it.
 *
 * [itemId] never changes and is never given to another file, so it stands for the photo next to the ids of the
 * device, under a volume of its own. The columns that [MediaItemEntity] also has carry the same names on purpose:
 * the filters and orders of the timeline are written once for both tables.
 */
@Entity(
    tableName = "server_items",
    indices = [
        Index(name = "index_server_items_place", value = ["connectionId", "folder", "displayName"], unique = true),
        Index(
            name = "index_server_items_timeline",
            value = ["missingSinceMillis", "archivedAtMillis", "timelineSortMillis", "itemId"],
            orders = [Index.Order.ASC, Index.Order.ASC, Index.Order.DESC, Index.Order.DESC],
        ),
        Index(name = "index_server_items_name", value = ["missingSinceMillis", "archivedAtMillis", "nameSortKey", "itemId"]),
    ],
)
data class ServerItemEntity(
    @PrimaryKey(autoGenerate = true) val itemId: Long = 0,
    /**
     * The server in the settings of the app. For what a backup brought, or what is left of a server that was taken
     * away, it is the address of the server ([ServerSourceEntity.address]) until that server is added again.
     */
    val connectionId: String,
    /** From the top of the server, "/photos/2024"; "/" is the top itself. */
    val folder: String,
    val displayName: String,
    /** 1 or 3, as in [MediaItemEntity.mediaType]. */
    val mediaType: Int,
    /** As the server screens know it: from the contents once they were looked at, else from the name. */
    val mimeType: String,
    val sizeBytes: Long,
    val modifiedMillis: Long,
    /** What the photo itself says, once some of it was read. */
    val dateTakenMillis: Long?,
    /** [dateTakenMillis], or the date of the file until that is known. */
    val timelineSortMillis: Long,
    val width: Int,
    val height: Int,
    val durationMillis: Long,
    val isAnimated: Boolean,
    /** Only in the app: the server is never told. */
    val isFavorite: Boolean,
    /** Only in the app, as [isFavorite]. */
    val archivedAtMillis: Long?,
    val firstSeenMillis: Long,
    /**
     * Not shown since then: it is no longer on the server, or its collection is not in Photos. Its id and what the
     * person decided stay for when it is back; see [ServerItemsDao.deleteMissing].
     */
    val missingSinceMillis: Long?,
    val nameSortKey: String,
    val pathSortKey: String,
    /**
     * Which picture of the file Photos asks for. An even number takes the first one at hand, as the small one inside the
     * photo; an odd one the good one. A higher number is a new try, or a better picture.
     */
    val pictureVersion: Int = 0,
)

/** A collection whose photos were put in [ServerItemEntity], and when it was last read to the end. */
@Entity(tableName = "server_sources", primaryKeys = ["connectionId", "root"])
data class ServerSourceEntity(
    val connectionId: String,
    val root: String,
    /** Tells the server apart from any other also in another install, without saying where it is. */
    val address: String,
    /** What decided which files count in that reading: with other rules it has to be read again. */
    val rules: String,
    /** 0 until it was read to the end. */
    val completedAtMillis: Long,
    /** Whether it has more than what fits in Photos, so that some of it is not there. */
    val isCut: Boolean = false,
)

/** The oldest and the newest date; null without photos. */
data class ServerDates(val oldest: Long?, val newest: Long?)

/** What is compared with a listing. */
data class ServerItemVersion(
    val itemId: Long,
    val displayName: String,
    val mediaType: Int,
    val mimeType: String,
    val sizeBytes: Long,
    val modifiedMillis: Long,
    val missingSinceMillis: Long?,
)

/** What the person decided about a photo of a server. */
data class ServerMarkRow(
    val connectionId: String,
    val folder: String,
    val displayName: String,
    val isFavorite: Boolean,
    val archivedAtMillis: Long?,
)

/** How the volume of these rows is called; the same as MediaKey's ServerVolume. */
const val ServerItemsVolume = "server"

/** Another one when the file changes, and when there is another picture of it: see [ServerItemEntity.pictureVersion]. */
const val ServerItemGeneration = "MAX(modifiedMillis,0)/1000*1000+pictureVersion"

/** Every column of media_items, named because a library that was updated has them in another order. */
const val MediaItemColumns =
    "volumeName,mediaStoreId,mediaType,mimeType,displayName,sizeBytes,width,height,durationMillis," +
        "orientationDegrees,dateTakenMillis,dateAddedSeconds,dateModifiedSeconds,timelineSortMillis,generationAdded," +
        "generationModified,bucketId,bucketDisplayName,relativePath,isFavorite,isTrashed,isAccessible," +
        "lastSeenScanId,dateExpiresSeconds,isAnimated,needsProbe,nameSortKey,pathSortKey"

/** The columns of server_items as [MediaItemColumns], in the same order. */
const val ServerItemAsMediaColumns =
    "'" + ServerItemsVolume + "' AS volumeName,itemId AS mediaStoreId,mediaType,mimeType,displayName,sizeBytes,width,height,durationMillis," +
        "0 AS orientationDegrees,dateTakenMillis,firstSeenMillis/1000 AS dateAddedSeconds," +
        "MAX(modifiedMillis,0)/1000 AS dateModifiedSeconds,timelineSortMillis,0 AS generationAdded," +
        ServerItemGeneration + " AS generationModified,NULL AS bucketId,NULL AS bucketDisplayName," +
        "CASE WHEN folder='/' THEN '' ELSE SUBSTR(folder,2)||'/' END AS relativePath,isFavorite,0 AS isTrashed,1 AS isAccessible," +
        "0 AS lastSeenScanId,NULL AS dateExpiresSeconds,isAnimated,mediaType=3 AND durationMillis=0 AS needsProbe,nameSortKey,pathSortKey"

/** The photos and videos of servers that Photos shows, also the archived ones, with the columns of media_items. */
internal const val ServerItemsAsMedia = "SELECT " + ServerItemAsMediaColumns + " FROM server_items WHERE missingSinceMillis IS NULL"

/** Shown, not archived and with a stored code. */
internal const val ServerItemWithQr =
    "missingSinceMillis IS NULL AND archivedAtMillis IS NULL AND itemId IN " +
        "(SELECT q.mediaStoreId FROM media_qr_codes q WHERE q.volumeName='" + ServerItemsVolume + "')"

/** "/photos/2024" as MediaStore writes folders: "photos/2024/". */
fun serverRelativePath(folder: String): String = folder.trim('/').let { if (it.isEmpty()) "" else "$it/" }
