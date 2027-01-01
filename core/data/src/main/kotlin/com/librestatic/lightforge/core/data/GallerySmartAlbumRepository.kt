package com.librestatic.lightforge.core.data

import androidx.paging.*
import androidx.room.withTransaction
import com.librestatic.lightforge.core.database.*
import com.librestatic.lightforge.core.model.MediaKey
import java.time.Instant
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*

class SmartAlbumChanged : IllegalStateException("SmartAlbumChanged")

data class SmartAlbumExclusionReceipt(val albumId: String, val key: MediaKey, val token: String)

@OptIn(ExperimentalCoroutinesApi::class)
class GallerySmartAlbumRepository(
    private val db: GalleryDatabase,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.smartAlbumDao()

    fun albums() =
        Pager(
                PagingConfig(20, initialLoadSize = 40, enablePlaceholders = false, maxSize = 120),
                pagingSourceFactory = dao::albums,
            )
            .flow

    fun people() =
        Pager(
                PagingConfig(40, initialLoadSize = 60, enablePlaceholders = false, maxSize = 200),
                pagingSourceFactory = dao::people,
            )
            .flow

    /** First named, visible person in the picker order; null when none. */
    suspend fun topPerson(): SmartAlbumPersonOption? = dao.topPerson()

    fun topics() =
        Pager(
                PagingConfig(40, initialLoadSize = 60, enablePlaceholders = false, maxSize = 200),
                pagingSourceFactory = { dao.topics(SmartAlbumQuery.MinimumLabelConfidence) },
            )
            .flow

    fun person(id: String, version: String) = dao.observePerson(id, version)

    fun source(key: MediaKey) = dao.source(key.volumeName, key.mediaStoreId)

    fun personCover(id: String, version: String) =
        dao.firstMedia(
            SmartAlbumQuery.build(
                SmartAlbumRule(personClusterId = id, personAlgorithmVersion = version),
                first = true,
            )
        )

    fun observe(id: String) = dao.observe(id)

    private fun queries(
        rule: SmartAlbumRule,
        excluded: List<MediaKey>,
        editing: SmartAlbumEntity?,
        count: Boolean,
    ) = rule.queryIntervals(editing, now).map { interval ->
        SmartAlbumQuery.build(
            rule,
            editing?.albumId,
            editing?.revision,
            excluded = excluded,
            count = count,
            bounds = interval,
        )
    }

    fun preview(
        rule: SmartAlbumRule,
        excluded: List<MediaKey> = emptyList(),
        editing: SmartAlbumEntity? = null,
    ) = queries(rule, excluded, editing, count = false).flatMapLatest { query ->
        pager { dao.media(query) }
    }

    fun previewCount(
        rule: SmartAlbumRule,
        excluded: List<MediaKey> = emptyList(),
        editing: SmartAlbumEntity? = null,
    ) = queries(rule, excluded, editing, count = true).flatMapLatest { dao.count(it) }

    fun media(id: String) =
        dao.observe(id).flatMapLatest { album ->
            if (album == null) flowOf(PagingData.empty())
            else preview(album.rule(), editing = album)
        }

    fun count(id: String): Flow<Long> =
        dao.observe(id).flatMapLatest { album ->
            if (album == null) flowOf(0L)
            else previewCount(album.rule(), editing = album)
        }

    fun exclusions(id: String) =
        Pager(
                PagingConfig(40, initialLoadSize = 60, enablePlaceholders = false, maxSize = 200),
                pagingSourceFactory = { dao.exclusions(id) },
            )
            .flow

    /** Saves a live query, not a frozen preview snapshot or copies of matching originals. */
    suspend fun create(
        name: String,
        rule: SmartAlbumRule,
        excluded: List<MediaKey> = emptyList(),
    ): String =
        db.withTransaction {
            require(excluded.size <= 200 && excluded.distinct().size == excluded.size)
            val normalized = rule.normalized()
            validatePerson(normalized)
            val (from, until) = normalized.storedBounds()
            val time = now()
            val activeBounds = normalized.queryBounds(null, time)
            val id = UUID.randomUUID().toString()
            dao.insert(
                SmartAlbumEntity(
                    id,
                    SmartAlbumRule.normalizeName(name),
                    normalized.topic,
                    normalized.personClusterId,
                    normalized.personAlgorithmVersion,
                    normalized.year,
                    normalized.zoneId,
                    from,
                    until,
                    normalized.favoritesOnly,
                    UUID.randomUUID().toString(),
                    time,
                    time,
                    normalized.mediaKind.name.lowercase(Locale.ROOT),
                    normalized.minDurationMillis,
                    normalized.thisMonth,
                )
            )
            for (key in excluded) {
                if (
                    dao.countNow(SmartAlbumQuery.build(normalized, count = true, source = key, bounds = activeBounds)) !=
                        1L
                )
                    throw SmartAlbumChanged()
                dao.exclude(
                    SmartAlbumExclusionEntity(
                        id,
                        key.volumeName,
                        key.mediaStoreId,
                        UUID.randomUUID().toString(),
                        time,
                    )
                )
            }
            id
        }

    suspend fun update(
        id: String,
        revision: String,
        name: String,
        rule: SmartAlbumRule,
        excluded: List<MediaKey> = emptyList(),
    ) =
        db.withTransaction {
            require(excluded.size <= 200 && excluded.distinct().size == excluded.size)
            val current = current(id, revision)
            val normalized = rule.normalized()
            // A disappeared identity stays an explicit unmatched rule until the user replaces it.
            if (
                current.personClusterId != normalized.personClusterId ||
                    current.personAlgorithmVersion != normalized.personAlgorithmVersion
            )
                validatePerson(normalized)
            val (from, until) = normalized.storedBounds(current)
            val activeBounds = normalized.queryBounds(current, now())
            dao.update(
                current.copy(
                    name = SmartAlbumRule.normalizeName(name),
                    topic = normalized.topic,
                    personClusterId = normalized.personClusterId,
                    personAlgorithmVersion = normalized.personAlgorithmVersion,
                    year = normalized.year,
                    zoneId = normalized.zoneId,
                    fromMillis = from,
                    untilMillis = until,
                    favoritesOnly = normalized.favoritesOnly,
                    mediaKind = normalized.mediaKind.name.lowercase(Locale.ROOT),
                    minDurationMillis = normalized.minDurationMillis,
                    thisMonth = normalized.thisMonth,
                    revision = UUID.randomUUID().toString(),
                    updatedAtMillis = now(),
                )
            )
            for (key in excluded) {
                if (
                    dao.countNow(
                        SmartAlbumQuery.build(
                            normalized,
                            count = true,
                            source = key,
                            bounds = activeBounds,
                        )
                    ) != 1L
                )
                    throw SmartAlbumChanged()
                dao.exclude(
                    SmartAlbumExclusionEntity(
                        id,
                        key.volumeName,
                        key.mediaStoreId,
                        UUID.randomUUID().toString(),
                        now(),
                    )
                )
            }
        }

    suspend fun exclude(id: String, revision: String, key: MediaKey): SmartAlbumExclusionReceipt =
        db.withTransaction {
            val album = current(id, revision)
            if (
                dao.countNow(
                    SmartAlbumQuery.build(
                        album.rule(),
                        count = true,
                        source = key,
                        bounds = album.rule().queryBounds(album, now()),
                    )
                ) != 1L
            )
                throw SmartAlbumChanged()
            val token = UUID.randomUUID().toString()
            dao.exclude(
                SmartAlbumExclusionEntity(id, key.volumeName, key.mediaStoreId, token, now())
            )
            SmartAlbumExclusionReceipt(id, key, token)
        }

    /** Conditional undo cannot erase a newer exclusion of the same source. */
    suspend fun undoExclude(receipt: SmartAlbumExclusionReceipt): Boolean =
        db.withTransaction {
            dao.undoExclude(
                receipt.albumId,
                receipt.key.volumeName,
                receipt.key.mediaStoreId,
                receipt.token,
            ) == 1
        }

    suspend fun includeAgain(id: String, revision: String, key: MediaKey): Boolean =
        db.withTransaction {
            current(id, revision)
            dao.includeAgain(id, key.volumeName, key.mediaStoreId) == 1
        }

    suspend fun delete(id: String, revision: String): Unit =
        db.withTransaction {
            current(id, revision)
            dao.delete(id)
        }

    private suspend fun validatePerson(rule: SmartAlbumRule) {
        rule.personClusterId?.let {
            if (dao.person(it, requireNotNull(rule.personAlgorithmVersion)) == null)
                throw SmartAlbumChanged()
        }
    }

    private suspend fun current(id: String, revision: String): SmartAlbumEntity {
        val album = dao.get(id)
        if (album == null || album.revision != revision) throw SmartAlbumChanged()
        return album
    }

    private fun pager(source: () -> PagingSource<Int, MediaItemEntity>) =
        Pager(
                PagingConfig(60, initialLoadSize = 120, enablePlaceholders = false, maxSize = 360),
                pagingSourceFactory = source,
            )
            .flow
}

fun SmartAlbumEntity.rule() =
    SmartAlbumRule(
        topic,
        personClusterId,
        personAlgorithmVersion,
        year,
        zoneId,
        favoritesOnly,
        SmartMediaKind.entries.firstOrNull { it.name.equals(mediaKind, ignoreCase = true) }
            ?: SmartMediaKind.Photos,
        minDurationMillis,
        thisMonth,
    )

private fun SmartAlbumRule.queryBounds(previous: SmartAlbumEntity?, time: Long) =
    if (thisMonth) bounds(Instant.ofEpochMilli(time)) else storedBounds(previous)

internal fun SmartAlbumRule.queryIntervals(
    previous: SmartAlbumEntity?,
    now: () -> Long,
): Flow<Pair<Long?, Long?>> {
    if (!thisMonth) return flowOf(storedBounds(previous))
    return flow {
        while (true) {
            val interval = queryBounds(previous, now())
            emit(interval)
            // Recheck wall time after sleep or clock adjustments, without restarting unchanged queries.
            delay((requireNotNull(interval.second) - now()).coerceIn(1L, 60_000L))
        }
    }.distinctUntilChanged()
}

// Only fixed years persist an interval. A live month must never leak into an unrestricted edit.
internal fun SmartAlbumRule.storedBounds(previous: SmartAlbumEntity? = null): Pair<Long?, Long?> =
    when {
        year == null -> null to null
        previous != null && previous.year == year && previous.zoneId == zoneId -> previous.bounds()
        else -> bounds()
    }

/** Use the saved interval even if the device timezone or its timezone database changes. */
internal fun SmartAlbumEntity.bounds(): Pair<Long?, Long?> =
    // A live month has no stored interval; it is resolved when the query is built.
    if (thisMonth) rule().bounds()
    else
        (fromMillis to untilMillis).also {
            check((year == null) == (fromMillis == null))
            check((fromMillis == null) == (untilMillis == null))
            check(fromMillis == null || requireNotNull(fromMillis) < requireNotNull(untilMillis))
        }
