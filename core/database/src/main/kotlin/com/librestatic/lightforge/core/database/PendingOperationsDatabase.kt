package com.librestatic.lightforge.core.database

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Work the person asked for that is not finished yet. A row is written before the work starts and removed when it
 * ends, so whatever is left when the app opens again was cut short and has to be picked up.
 */
@Entity(tableName = "pending_operations")
data class PendingOperationEntity(
    @PrimaryKey val id: Long,
    /** What to do; each kind reads its own [payload]. */
    val kind: String,
    /** The file the work reads. When it can no longer be opened the operation is dropped without a word. */
    val sourceUri: String,
    val sourceVolume: String,
    val sourceMediaId: Long,
    val payload: String,
    val createdAtMillis: Long,
    /** How many times it was started, so work that takes the app down with it is not repeated forever. */
    val attempts: Int = 0,
)

@Dao
interface PendingOperationDao {
    @Query("SELECT * FROM pending_operations ORDER BY createdAtMillis, id")
    suspend fun all(): List<PendingOperationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(operation: PendingOperationEntity)

    @Query("UPDATE pending_operations SET attempts = attempts + 1 WHERE id = :id")
    suspend fun countAttempt(id: Long)

    @Query("DELETE FROM pending_operations WHERE id = :id")
    suspend fun remove(id: Long)
}

/** Kept apart from the library index, which can be rebuilt from the files at any time; this cannot. */
@Database(entities = [PendingOperationEntity::class], version = 1, exportSchema = true)
abstract class PendingOperationsDatabase : RoomDatabase() {
    abstract fun operations(): PendingOperationDao

    companion object {
        const val DatabaseName = "pending-operations.db"

        @Volatile private var instance: PendingOperationsDatabase? = null

        /** One instance for the whole process; callers must not close it. */
        fun open(context: Context): PendingOperationsDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, PendingOperationsDatabase::class.java, DatabaseName,
            ).build().also { instance = it }
        }
    }
}
