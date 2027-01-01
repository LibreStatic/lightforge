package com.librestatic.lightforge.core.database

import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * SQLite expression index matching the trash keyset order:
 * isAccessible, isTrashed, effective expiry, mediaStoreId, volumeName.
 *
 * Room's @Index cannot declare the COALESCE expression, so it is installed on open instead of
 * changing the schema version. Room compares the complete index set when validating a migrated
 * database against its exported schema; because this index is not in the schema, [drop] must run
 * before a migration validates. GalleryDatabaseFactory wraps its migrations to do that, and
 * [Callback] recreates the index after validation.
 */
internal object TrashExpiryIndexSchema {
    const val Name = "index_media_trash_expiry"

    private const val Create =
        "CREATE INDEX IF NOT EXISTS `$Name` ON `media_items` " +
            "(`isAccessible`, `isTrashed`, COALESCE(`dateExpiresSeconds`, 9223372036854775807), " +
            "`mediaStoreId`, `volumeName`)"

    val Callback = object : RoomDatabase.Callback() {
        override fun onOpen(db: SupportSQLiteDatabase) = install(db)
    }

    fun install(db: SupportSQLiteDatabase) {
        db.execSQL(Create)
    }

    fun drop(db: SupportSQLiteDatabase) {
        db.execSQL("DROP INDEX IF EXISTS `$Name`")
    }
}
