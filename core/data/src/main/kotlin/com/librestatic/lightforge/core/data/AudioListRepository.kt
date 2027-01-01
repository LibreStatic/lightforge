package com.librestatic.lightforge.core.data

import androidx.paging.PagingSource
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.librestatic.lightforge.core.database.AlbumSort
import com.librestatic.lightforge.core.database.AudioItemEntity
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaOrder
import com.librestatic.lightforge.core.model.AudioKind
import com.librestatic.lightforge.core.preferences.LibrarySettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged

/** Which audio a list is about. */
sealed interface AudioScope {
    /** The device and the collections of servers that Photos shows. */
    data object Everything : AudioScope

    data class Album(val volumeName: String, val bucketId: Long) : AudioScope

    data class Folder(val volumeName: String, val relativePath: String, val includeSubfolders: Boolean) : AudioScope
}

data class AudioListRequest(
    val scope: AudioScope,
    val kinds: Set<AudioKind>,
    val order: MediaOrder = MediaOrder.DateTaken,
    val ascending: Boolean = false,
    val seed: Long = 0,
) {
    constructor(scope: AudioScope, kinds: Set<AudioKind>, sort: AlbumSort, seed: Long = 0) : this(scope, kinds, sort.order, sort.ascending, seed)
}

/** All the audio in the order that Photos has. */
fun LibrarySettings.audioRequest(kinds: Set<AudioKind>) =
    AudioListRequest(AudioScope.Everything, kinds, sort.order, ascending, shuffleSeed)

/** The SQL of the lists of audio, ordered as the lists of photos are. */
internal object AudioListSql {
    fun list(request: AudioListRequest): SupportSQLiteQuery {
        val args = mutableListOf<Any>()
        val direction = if (request.ascending) "ASC" else "DESC"
        val sql = "SELECT m.* FROM audio_items m WHERE ${where(request, args)} ORDER BY " +
            "${request.order.expression("m.", request.seed)} $direction, m.mediaStoreId $direction, m.volumeName $direction"
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    fun count(request: AudioListRequest): SupportSQLiteQuery {
        val args = mutableListOf<Any>()
        return SimpleSQLiteQuery("SELECT COUNT(*) FROM audio_items m WHERE ${where(request, args)}", args.toTypedArray())
    }

    private fun where(request: AudioListRequest, args: MutableList<Any>): String {
        val scope = when (val scope = request.scope) {
            AudioScope.Everything -> null
            is AudioScope.Album -> {
                args += scope.volumeName
                args += scope.bucketId
                "m.volumeName=? AND m.bucketId=?"
            }
            is AudioScope.Folder ->
                FolderSelectionSql.folderPredicate("m", scope.volumeName, scope.relativePath, scope.includeSubfolders, args)
        }
        val kinds = request.kinds.joinToString(",") { args += it.key; "?" }
        return listOfNotNull(scope, "m.isAccessible=1", "m.isTrashed=0", "m.kind IN ($kinds)").joinToString(" AND ")
    }
}

/** The lists of audio: of everything, of an album and of a folder. */
class AudioListRepository(database: GalleryDatabase) {
    private val dao = database.audioDao()

    fun pages(request: AudioListRequest): PagingSource<Int, AudioItemEntity> = dao.list(AudioListSql.list(request))

    fun count(request: AudioListRequest): Flow<Long> = dao.observeNumber(AudioListSql.count(request)).distinctUntilChanged()

    suspend fun all(request: AudioListRequest): List<AudioItemEntity> = dao.items(AudioListSql.list(request))

    /** The queue of [item]: the audio of its folder, by name. */
    suspend fun folderOf(item: AudioItemEntity, kinds: Set<AudioKind>): List<AudioItemEntity> =
        dao.folderItems(item.volumeName, item.relativePath.orEmpty(), kinds.map { it.key })

    suspend fun item(volumeName: String, id: Long): AudioItemEntity? = dao.item(volumeName, id)
}
