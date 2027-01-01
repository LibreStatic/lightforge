package com.librestatic.lightforge.core.database

import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/** What was found in a photo goes with it, also for the ones of servers, which are in a table of their own. */
object AnalysedPhotos {
    val Callback = object : RoomDatabase.Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) = install(db)
    }

    /** The faces hang from their run. */
    internal val Results = listOf("face_detection_runs", "media_label_runs", "media_labels", "media_ocr", "media_qr_runs", "media_qr_codes")

    fun install(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TRIGGER IF NOT EXISTS analysed_media_items_gone AFTER DELETE ON media_items BEGIN " +
                "DELETE FROM face_detection_runs WHERE volumeName=OLD.volumeName AND mediaStoreId=OLD.mediaStoreId;" +
                "DELETE FROM document_annotations WHERE volumeName=OLD.volumeName AND mediaStoreId=OLD.mediaStoreId;" +
                "DELETE FROM memory_person_sources WHERE volumeName=OLD.volumeName AND mediaStoreId=OLD.mediaStoreId; END",
        )
        val forget = Results.joinToString("") { "DELETE FROM $it WHERE volumeName='$ServerItemsVolume' AND mediaStoreId=OLD.itemId;" }
        // That a person to leave out of memories is in it outlives the rest: also with the analysis off.
        val person = "DELETE FROM memory_person_sources WHERE volumeName='$ServerItemsVolume' AND mediaStoreId=OLD.itemId;"
        db.execSQL("CREATE TRIGGER IF NOT EXISTS analysed_server_items_gone AFTER DELETE ON server_items BEGIN $forget $person " +
            // What the person said about it stays with a changed file, but not without the photo.
            "DELETE FROM document_annotations WHERE volumeName='$ServerItemsVolume' AND mediaStoreId=OLD.itemId; END")
        // Another file under the same name: what was found in the old one says nothing about it.
        db.execSQL(
            "CREATE TRIGGER IF NOT EXISTS analysed_server_items_changed AFTER UPDATE OF sizeBytes, modifiedMillis ON server_items " +
                "WHEN OLD.sizeBytes!=NEW.sizeBytes OR OLD.modifiedMillis!=NEW.modifiedMillis BEGIN $forget $person END",
        )
        // Its server left the app; the row only stays for what the person decided about it.
        db.execSQL(
            "CREATE TRIGGER IF NOT EXISTS analysed_server_items_left AFTER UPDATE OF connectionId ON server_items " +
                "WHEN OLD.connectionId!=NEW.connectionId AND NEW.missingSinceMillis IS NOT NULL BEGIN $forget END",
        )
    }
}
