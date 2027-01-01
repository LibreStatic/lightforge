package com.librestatic.lightforge.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.librestatic.lightforge.core.model.EditOperationCodec
import com.librestatic.lightforge.core.model.EditRecipe
import com.librestatic.lightforge.core.model.MediaKey
import kotlinx.coroutines.flow.Flow

data class StoredRecipeRow(
    val recipeId: String,
    val volumeName: String,
    val mediaStoreId: Long,
    val sourceGenerationModified: Long,
    val revision: Int,
    val updatedAtMillis: Long,
    val encodedOperation: String?,
)

data class StoredRecipe(val recipe: EditRecipe, val updatedAtMillis: Long)

@Dao
interface EditRecipeDao {
    @Query("SELECT * FROM edit_recipes WHERE recipeId=:recipeId")
    suspend fun recipe(recipeId: String): EditRecipeEntity?

    @Query("SELECT * FROM edit_operations WHERE recipeId=:recipeId ORDER BY ordinal")
    suspend fun operations(recipeId: String): List<EditOperationEntity>

    /**
     * The recipe and every operation of it as one statement sees them: consistent without a transaction, so it is read
     * while something else is writing. [load] plus [recipe] would need one, and a transaction waits for the writer.
     */
    @Query(
        "SELECT r.recipeId AS recipeId, r.volumeName AS volumeName, r.mediaStoreId AS mediaStoreId, " +
            "r.sourceGenerationModified AS sourceGenerationModified, r.revision AS revision, " +
            "r.updatedAtMillis AS updatedAtMillis, o.encodedOperation AS encodedOperation " +
            "FROM edit_recipes r LEFT JOIN edit_operations o ON o.recipeId = r.recipeId " +
            "WHERE r.recipeId=:recipeId ORDER BY o.ordinal",
    )
    suspend fun storedRows(recipeId: String): List<StoredRecipeRow>

    /** The recipe with when it was last saved, or null when there is none. */
    suspend fun stored(recipeId: String): StoredRecipe? {
        val rows = storedRows(recipeId)
        val first = rows.firstOrNull() ?: return null
        return StoredRecipe(
            EditRecipe(
                recipeId = first.recipeId,
                source = MediaKey(first.volumeName, first.mediaStoreId),
                sourceGenerationModified = first.sourceGenerationModified,
                operations = rows.mapNotNull { row -> row.encodedOperation?.let(EditOperationCodec::decode) },
                revision = first.revision,
            ),
            first.updatedAtMillis,
        )
    }

    @Query("SELECT * FROM edit_recipes WHERE volumeName=:volumeName AND mediaStoreId=:mediaStoreId")
    suspend fun recipeForSource(volumeName: String, mediaStoreId: Long): EditRecipeEntity?

    @Query("SELECT * FROM edit_recipes ORDER BY updatedAtMillis DESC LIMIT :limit")
    fun recent(limit: Int): Flow<List<EditRecipeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecipe(recipe: EditRecipeEntity)

    @Query("DELETE FROM edit_operations WHERE recipeId=:recipeId")
    suspend fun deleteOperations(recipeId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOperations(operations: List<EditOperationEntity>)

    @Query("DELETE FROM edit_recipes WHERE recipeId=:recipeId")
    suspend fun deleteRecipe(recipeId: String)

    @Transaction
    suspend fun replace(recipe: EditRecipe, nowMillis: Long) {
        val source = requireNotNull(recipe.source) { "Ephemeral recipes cannot be persisted" }
        upsertRecipe(
            EditRecipeEntity(
                recipeId = recipe.recipeId,
                volumeName = source.volumeName,
                mediaStoreId = source.mediaStoreId,
                sourceGenerationModified = recipe.sourceGenerationModified,
                revision = recipe.revision,
                createdAtMillis = recipeCreatedAt(recipe.recipeId, nowMillis),
                updatedAtMillis = nowMillis,
            ),
        )
        deleteOperations(recipe.recipeId)
        insertOperations(recipe.operations.mapIndexed { ordinal, operation ->
            EditOperationEntity(recipe.recipeId, ordinal, EditOperationCodec.encode(operation))
        })
    }

    suspend fun load(recipeId: String): EditRecipe? {
        val stored = recipe(recipeId) ?: return null
        return EditRecipe(
            recipeId = stored.recipeId,
            source = MediaKey(stored.volumeName, stored.mediaStoreId),
            sourceGenerationModified = stored.sourceGenerationModified,
            operations = operations(stored.recipeId).map { EditOperationCodec.decode(it.encodedOperation) },
            revision = stored.revision,
        )
    }

    private suspend fun recipeCreatedAt(recipeId: String, nowMillis: Long): Long =
        recipe(recipeId)?.createdAtMillis ?: nowMillis
}
