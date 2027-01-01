package com.librestatic.lightforge.core.data

import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.model.TimelineMedia
import com.librestatic.lightforge.core.selection.MediaQuery
import com.librestatic.lightforge.core.preferences.FolderSelectionTarget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapLatest
import java.time.Instant
import java.time.ZoneId

enum class GalleryHighlightKind { YearsAgo, Selfies }

/** How a card above Photos is named when the person hides it: its day, so that other years stay. */
fun GalleryHighlight.hideKey(zoneId: ZoneId): String =
    when (kind) {
        GalleryHighlightKind.Selfies -> SelfiesHideKey
        GalleryHighlightKind.YearsAgo ->
            dayHideKey(Instant.ofEpochMilli(checkNotNull(query.fromTimelineMillisInclusive)).atZone(zoneId).toLocalDate().toEpochDay())
    }

private const val SelfiesHideKey = "selfies"
private fun dayHideKey(epochDay: Long) = "day:$epochDay"

data class GalleryHighlight(
    val id: String,
    val kind: GalleryHighlightKind,
    val cover: TimelineMedia,
    val query: MediaQuery,
    val yearsAgo: Int? = null,
)

class GalleryHighlightsRepository(
    database: GalleryDatabase,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val dao = database.libraryDao()

    /** Without the ones in [hidden], see [hideKey], and without what is hidden from memories. */
    fun highlights(zoneId: ZoneId, hidden: Set<String> = emptySet()): Flow<List<GalleryHighlight>> =
        dao.observeHighlightInvalidation().mapLatest { load(zoneId, hidden) }

    private suspend fun load(zoneId: ZoneId, hidden: Set<String>): List<GalleryHighlight> {
        val now = Instant.ofEpochMilli(nowMillis()).atZone(zoneId)
        val anniversaries = buildList {
            for (years in 1..10) {
                if (size == 2) break
                val date = now.toLocalDate().minusYears(years.toLong())
                if (dayHideKey(date.toEpochDay()) in hidden) continue
                val start = date.atStartOfDay(zoneId).toInstant().toEpochMilli()
                val end = date.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
                dao.highlightCover(start, end)?.let { cover ->
                    add(
                        GalleryHighlight(
                            id = "years:$years:$start",
                            kind = GalleryHighlightKind.YearsAgo,
                            cover = cover.toTimelineMedia(),
                            yearsAgo = years,
                            query = MediaQuery(
                                fromTimelineMillisInclusive = start,
                                toTimelineMillisExclusive = end,
                                grouping = MediaQuery.Grouping.None,
                            ),
                        ),
                    )
                }
            }
        }
        val selfieFolders = if (SelfiesHideKey in hidden) emptyList() else dao.selfieFolders()
        val selfies = if (selfieFolders.isEmpty()) null else dao.selfieHighlightCover()?.let { cover ->
            GalleryHighlight(
                id = "selfies",
                kind = GalleryHighlightKind.Selfies,
                cover = cover.toTimelineMedia(),
                query = MediaQuery(
                    folderMode = MediaQuery.FolderMode.OnlyIncluded,
                    folderRules = selfieFolders.associate { row ->
                        FolderSelectionTarget.Bucket(row.volumeName, row.bucketId) to true
                    },
                    grouping = MediaQuery.Grouping.None,
                ),
            )
        }
        return buildList {
            addAll(anniversaries)
            selfies?.let(::add)
        }
    }
}
