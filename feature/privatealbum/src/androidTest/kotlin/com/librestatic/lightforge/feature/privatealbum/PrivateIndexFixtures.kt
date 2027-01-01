package com.librestatic.lightforge.feature.privatealbum

import android.database.sqlite.SQLiteDatabase
import java.io.File

/** Turns an unencrypted index made with the current schema into the last version that was stored unencrypted. */
internal fun downgradeToPlaintextVersionTwo(file: File) {
    SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { legacy ->
        val stored = setOf("private_media", "private_album_metadata", "private_restore_receipts", "sqlite_sequence", "android_metadata")
        val newer = mutableListOf<String>()
        legacy.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use {
            while (it.moveToNext()) it.getString(0).takeIf { name -> name !in stored }?.let(newer::add)
        }
        legacy.setForeignKeyConstraintsEnabled(false)
        newer.forEach { legacy.execSQL("DROP TABLE \"$it\"") }
        legacy.version = 2
    }
}
