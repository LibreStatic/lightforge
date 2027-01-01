package com.librestatic.lightforge.core.data

import com.librestatic.lightforge.core.database.SmartAlbumEntity
import com.librestatic.lightforge.core.model.MediaKey
import java.time.Instant
import java.util.TimeZone
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class SmartAlbumRuleTest {
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun liveQueriesRebuildAtLocalMidnightOnlyWhenTheMonthChanges() = runTest {
        val start = Instant.parse("2027-01-01T02:59:59Z").toEpochMilli()
        val rule = SmartAlbumRule(thisMonth = true, zoneId = "America/Argentina/Buenos_Aires")
        val intervals = rule.queryIntervals(null) { start + testScheduler.currentTime }.take(2).toList()
        assertEquals(1000L, testScheduler.currentTime)
        assertEquals(start + 1000L, intervals.first().second)
        assertEquals(intervals.first().second, intervals.last().first)
        assertEquals(listOf(null to null), SmartAlbumRule().queryIntervals(null) { start }.toList())
    }

    @Test
    fun turningOffLiveMonthClearsTheIntervalAndPreservesFixedYears() {
        val previous = SmartAlbumEntity(
            "a", "Album", null, null, null, null, "UTC", 10L, 20L, false, "r", 1L, 1L, thisMonth = true,
        )
        val live = SmartAlbumRule(zoneId = "UTC", thisMonth = true)
        assertEquals(null to null, live.storedBounds())
        assertEquals(null to null, live.copy(thisMonth = false).storedBounds(previous))
        val fixed = previous.copy(year = 2026, thisMonth = false)
        assertEquals(10L to 20L, SmartAlbumRule(year = 2026, zoneId = "UTC").storedBounds(fixed))
    }

    @Test
    fun namesAndCanonicalTopicsNormalizeWithoutSqlInterpolation() {
        assertEquals("My album", SmartAlbumRule.normalizeName("  My   album  "))
        val rule = SmartAlbumRule(topic = "  BEACH  ")
        assertEquals("beach", rule.normalized().topic)
        val hostile = "x' OR 1=1 --"
        val query =
            SmartAlbumQuery.build(
                SmartAlbumRule(
                    topic = hostile,
                    personClusterId = hostile,
                    personAlgorithmVersion = hostile,
                ),
                hostile,
                hostile,
                excluded = listOf(MediaKey(hostile, 1)),
            )
        assertFalse(query.sql.contains(hostile))
        assertEquals(9, query.argCount)
    }

    @Test
    fun invalidNamesAndPartialIdentityAreRejected() {
        for (name in listOf("", "  ", "a".repeat(81))) assertThrows(
            IllegalArgumentException::class.java
        ) {
            SmartAlbumRule.normalizeName(name)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SmartAlbumRule(personClusterId = "id")
        }
        assertThrows(IllegalArgumentException::class.java) {
            SmartAlbumRule(personAlgorithmVersion = "v")
        }
        assertThrows(IllegalArgumentException::class.java) { SmartAlbumRule(topic = "  ") }
        assertThrows(IllegalArgumentException::class.java) { SmartAlbumRule(year = 0) }
        assertThrows(IllegalArgumentException::class.java) { SmartAlbumRule(year = 9999) }
    }

    @Test
    fun civilYearUsesHalfOpenLocalBoundariesIncludingLeapYear() {
        val bounds = SmartAlbumRule(year = 2024, zoneId = "America/Argentina/Buenos_Aires").bounds()
        assertEquals(Instant.parse("2024-01-01T03:00:00Z").toEpochMilli(), bounds.first)
        assertEquals(366L * 24 * 60 * 60 * 1000, bounds.second!! - bounds.first!!)
        assertEquals(null to null, SmartAlbumRule().bounds())
    }

    @Test
    fun explicitZoneSurvivesDeviceTimezoneChange() {
        val old = TimeZone.getDefault()
        try {
            val rule = SmartAlbumRule(year = 2026, zoneId = "America/New_York")
            val before = rule.bounds()
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
            assertEquals(before, rule.bounds())
        } finally {
            TimeZone.setDefault(old)
        }
    }

    @Test
    fun savedBoundsOverrideRecomputedZoneRules() {
        val query = SmartAlbumQuery.build(SmartAlbumRule(year = 2026), bounds = 10L to 20L)
        assertEquals(2, query.argCount)
        assertTrue(query.sql.contains("timelineSortMillis>=? AND m.timelineSortMillis<?"))
        assertThrows(IllegalArgumentException::class.java) {
            SmartAlbumQuery.build(SmartAlbumRule(), bounds = 20L to 10L)
        }
    }

    @Test
    fun allCriteriaAndEligibilityAreConjunctiveAndCurrent() {
        val sql =
            SmartAlbumQuery.build(SmartAlbumRule("beach", "person", "v1", 2026, "UTC", true)).sql
        for (part in
            listOf(
                "m.isAccessible=1",
                "m.isTrashed=0",
                "m.mediaType=1",
                "archived_media",
                "m.isFavorite=1",
                "r.generationModified=m.generationModified",
                "r.modelVersion=l.modelVersion",
                "label_suppressions",
                "p.algorithmVersion=c.algorithmVersion",
                "e.detectionModelVersion=r.modelVersion",
            )) assertTrue(part, sql.contains(part))
        assertFalse(sql.contains(" OR "))
    }

    @Test
    fun previewLimitStaysBelowLegacySqliteParameterLimit() {
        val keys = (1L..200L).map { MediaKey("external_primary", it) }
        val query =
            SmartAlbumQuery.build(
                SmartAlbumRule("beach", "person", "v1", 2026, "UTC", true),
                "album",
                "revision",
                keys,
            )
        assertTrue(query.argCount < 999)
        assertThrows(IllegalArgumentException::class.java) {
            SmartAlbumQuery.build(SmartAlbumRule(), excluded = keys + MediaKey("v", 201))
        }
        assertThrows(IllegalArgumentException::class.java) {
            SmartAlbumQuery.build(SmartAlbumRule(), albumId = "id")
        }
    }

    @Test
    fun resultOrderingIsTotalAcrossVolumesAndCountHasNoOrder() {
        assertTrue(
            SmartAlbumQuery.build(SmartAlbumRule())
                .sql
                .endsWith("m.timelineSortMillis DESC,m.mediaStoreId DESC,m.volumeName DESC")
        )
        val count = SmartAlbumQuery.build(SmartAlbumRule(), count = true).sql
        assertTrue(count.startsWith("SELECT COUNT(*)"))
        assertFalse(count.contains("ORDER BY"))
    }

    @Test
    fun mediaKindAndDurationValidation() {
        assertEquals(SmartMediaKind.Photos, SmartAlbumRule().mediaKind)
        SmartAlbumRule(mediaKind = SmartMediaKind.Video, minDurationMillis = 86_400_000L)
        for (bad in listOf(0L, -1L, 86_400_001L)) assertThrows(IllegalArgumentException::class.java) {
            SmartAlbumRule(mediaKind = SmartMediaKind.Video, minDurationMillis = bad)
        }
        assertThrows(IllegalArgumentException::class.java) { SmartAlbumRule(minDurationMillis = 1000) }
        assertThrows(IllegalArgumentException::class.java) {
            SmartAlbumRule(topic = "beach", mediaKind = SmartMediaKind.Video)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SmartAlbumRule("", mediaKind = SmartMediaKind.Video)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SmartAlbumRule(personClusterId = "p", personAlgorithmVersion = "v", mediaKind = SmartMediaKind.Video)
        }
        assertThrows(IllegalArgumentException::class.java) { SmartAlbumRule(year = 2026, thisMonth = true) }
    }

    @Test
    fun mediaKindSelectsTheMediaPredicate() {
        fun sql(rule: SmartAlbumRule) = SmartAlbumQuery.build(rule)
        assertTrue(sql(SmartAlbumRule()).sql.contains("m.mediaType=1"))
        assertEquals(0, sql(SmartAlbumRule()).argCount)
        val raw = sql(SmartAlbumRule(mediaKind = SmartMediaKind.Raw)).sql
        assertTrue(raw.contains("m.mediaType=1 AND (LOWER(COALESCE(m.mimeType"))
        assertTrue(sql(SmartAlbumRule(mediaKind = SmartMediaKind.Selfie)).sql.contains("LIKE '%selfie%'"))
        assertTrue(
            sql(SmartAlbumRule(mediaKind = SmartMediaKind.Screenshot)).sql.contains("LIKE '%screenshot%'")
        )
        val video = sql(SmartAlbumRule(mediaKind = SmartMediaKind.Video, minDurationMillis = 60_000))
        assertTrue(video.sql.contains("m.mediaType=3 AND m.durationMillis>=?"))
        assertFalse(video.sql.contains("m.mediaType=1"))
        assertEquals(1, video.argCount)
    }

    @Test
    fun thisMonthIsLiveHalfOpenAndZoneAware() {
        val rule = SmartAlbumRule(zoneId = "UTC", thisMonth = true)
        val dec = rule.bounds(Instant.parse("2026-12-31T23:59:59Z"))
        assertEquals(Instant.parse("2026-12-01T00:00:00Z").toEpochMilli(), dec.first)
        assertEquals(Instant.parse("2027-01-01T00:00:00Z").toEpochMilli(), dec.second)
        val jan = rule.bounds(Instant.parse("2027-01-01T00:00:00Z"))
        assertEquals(dec.second, jan.first)
        assertEquals(Instant.parse("2027-02-01T00:00:00Z").toEpochMilli(), jan.second)
        // 02:00Z on Jan 1 is still December in Buenos Aires (UTC-3).
        val ba = SmartAlbumRule(zoneId = "America/Argentina/Buenos_Aires", thisMonth = true)
            .bounds(Instant.parse("2027-01-01T02:00:00Z"))
        assertEquals(Instant.parse("2026-12-01T03:00:00Z").toEpochMilli(), ba.first)
        assertEquals(Instant.parse("2027-01-01T03:00:00Z").toEpochMilli(), ba.second)
        assertEquals(2, SmartAlbumQuery.build(rule).argCount)
    }
}
