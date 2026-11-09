package com.librestatic.lightforge

import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.model.MediaKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Room-backed [AnnotationsStore]. The database is looked up per call: it is replaced when access changes. */
internal class RoomAnnotationsStore(
    private val database: () -> GalleryDatabase?,
    private val databases: Flow<GalleryDatabase?>,
) : AnnotationsStore {
    override suspend fun snapshot(keys: Collection<MediaKey>): Map<MediaKey, ItemAnnotationState> = withContext(Dispatchers.IO) {
        val dao = database()?.annotationDao() ?: return@withContext emptyMap()
        val tags = dao.tagsOfKeys(keys).groupBy({ MediaKey(it.volumeName, it.mediaStoreId) }, { it.displayTag ?: it.tag })
        val ratings = dao.annotationsOfKeys(keys).associate { MediaKey(it.volumeName, it.mediaStoreId) to it.rating }
        keys.associateWith { ItemAnnotationState(tags[it].orEmpty(), ratings[it] ?: 0) }
    }

    override suspend fun addTags(keys: Collection<MediaKey>, tags: Collection<String>) = withContext(Dispatchers.IO) {
        database()?.annotationDao()?.addTags(keys, tags) ?: Unit
    }

    override suspend fun removeTags(keys: Collection<MediaKey>, tags: Collection<String>) = withContext(Dispatchers.IO) {
        database()?.annotationDao()?.removeTags(keys, tags) ?: Unit
    }

    override suspend fun setRating(keys: Collection<MediaKey>, rating: Int) = withContext(Dispatchers.IO) {
        database()?.annotationDao()?.setRating(keys, rating, System.currentTimeMillis()) ?: Unit
    }

    override suspend fun setDescription(key: MediaKey, description: String) = withContext(Dispatchers.IO) {
        val dao = database()?.annotationDao() ?: return@withContext
        val rating = dao.annotationOf(key.volumeName, key.mediaStoreId)?.rating ?: 0
        dao.setAnnotation(key, rating, description, System.currentTimeMillis())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeItem(key: MediaKey): Flow<ItemAnnotationDetail> = databases.filterNotNull().flatMapLatest { db ->
        val dao = db.annotationDao()
        combine(dao.observeTags(key.volumeName, key.mediaStoreId), dao.observeAnnotation(key.volumeName, key.mediaStoreId)) { tags, annotation ->
            ItemAnnotationDetail(tags.map { it.displayTag ?: it.tag }, annotation?.rating ?: 0, annotation?.description.orEmpty())
        }
    }.flowOn(Dispatchers.IO)

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeTagSuggestions(): Flow<List<String>> = databases.filterNotNull().flatMapLatest { db ->
        db.annotationDao().observeTagCounts().map { rows -> rows.map { it.displayTag ?: it.tag } }
    }.flowOn(Dispatchers.IO)
}
