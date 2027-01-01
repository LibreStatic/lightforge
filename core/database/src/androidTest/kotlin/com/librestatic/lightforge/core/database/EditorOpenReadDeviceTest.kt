package com.librestatic.lightforge.core.database

import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.librestatic.lightforge.core.model.EditOperation
import com.librestatic.lightforge.core.model.EditRecipe
import com.librestatic.lightforge.core.model.MediaKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** What opening an editor reads must not queue behind whoever is writing the library. */
class EditorOpenReadDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: GalleryDatabase
    private val key = MediaKey("external_primary", 7)

    @Before fun open() {
        context.deleteDatabase(Name)
        db = Room.databaseBuilder(context, GalleryDatabase::class.java, Name).build()
        // Recipes hang off a library row.
        db.openHelper.writableDatabase.execSQL(
            "INSERT INTO media_items(volumeName,mediaStoreId,mediaType,mimeType,sizeBytes,width,height,durationMillis,orientationDegrees,dateAddedSeconds,dateModifiedSeconds,timelineSortMillis,generationAdded,generationModified,isFavorite,isTrashed,isAccessible,lastSeenScanId) VALUES(?,?,1,'image/jpeg',100,10,10,0,0,1,1,1000,1,3,0,0,1,1)",
            arrayOf<Any>(key.volumeName, key.mediaStoreId),
        )
    }

    @After fun close() {
        db.close()
        context.deleteDatabase(Name)
    }

    @Test fun storedRecipeIsReadWhileAWriteTransactionIsHeld() = runBlocking {
        val dao = db.editRecipeDao()
        val recipe = EditRecipe.forSource(key, 3).copy(operations = listOf(EditOperation.Rotate(90)))
        dao.replace(recipe, 1_000)
        val holding = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val writer = launch(Dispatchers.IO) {
            db.withTransaction {
                holding.complete(Unit)
                release.await()
            }
        }
        holding.await()
        // The read the editor used to make: it takes the writer, so it waits for it.
        val old = async(Dispatchers.IO) { db.withTransaction { dao.load(recipe.recipeId) } }
        delay(1_000)
        assertEquals("the control read must be blocked, or this test proves nothing", false, old.isCompleted)
        val read = withTimeoutOrNull(2_000) { async(Dispatchers.IO) { dao.stored(recipe.recipeId) }.await() }
        release.complete(Unit)
        writer.join()
        old.await()
        assertEquals(StoredRecipe(dao.load(recipe.recipeId)!!, 1_000), read)
    }

    @Test fun discardedRecipeIsGoneWhenThePhotoIsReopened() = runBlocking {
        val dao = db.editRecipeDao()
        val recipe = EditRecipe.forSource(key, 3).copy(operations = listOf(EditOperation.Rotate(90)))
        dao.replace(recipe, 1_000)
        assertEquals(recipe.operations, dao.stored(recipe.recipeId)?.recipe?.operations)
        dao.deleteOperations(recipe.recipeId)
        dao.deleteRecipe(recipe.recipeId)
        assertNull(dao.stored(recipe.recipeId))
    }

    @Test fun videoRecipeIsNotFoundForChangedContent() = runBlocking {
        val dao = db.colorEditDao()
        dao.saveVideoRecipe(VideoEditRecipeEntity(key.volumeName, key.mediaStoreId, 3, "recipe", 1_000))
        assertEquals("recipe", dao.videoRecipe(key.volumeName, key.mediaStoreId, 3)?.encodedRecipe)
        assertNull(dao.videoRecipe(key.volumeName, key.mediaStoreId, 4))
    }

    private companion object {
        const val Name = "editor-open-read-test.db"
    }
}
