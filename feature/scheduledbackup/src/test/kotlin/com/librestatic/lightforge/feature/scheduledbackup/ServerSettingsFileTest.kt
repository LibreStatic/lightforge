package com.librestatic.lightforge.feature.scheduledbackup

import org.junit.Assert.assertEquals
import org.junit.Test

class ServerSettingsFileTest {
    private val first = ServerSettingsFile.name("first".toByteArray())
    private val second = ServerSettingsFile.name("second".toByteArray())

    private fun choices(own: String?, vararg held: Triple<String, Long, Int>): List<ServerSettingsChoice> {
        val entries = ServerSettingsFile.found(held.map { it.first to it.second }, own)
        return ServerSettingsFile.ordered(
            entries.map { entry ->
                val count = held.single { it.first == entry.name }.third
                ServerSettingsChoice(entry, servers = count, albums = 0, favorites = 0)
            },
        )
    }

    @Test
    fun afterAReinstallTheNewerEmptyFileDoesNotComeFirst() {
        val offered = choices(second, Triple(first, 1L, 1), Triple(second, 2L, 0))

        assertEquals(listOf(first, second), offered.map { it.file.name })
        assertEquals(listOf(false, true), offered.map { it.file.fromThisPhone })
    }

    @Test
    fun ofTwoRealPhonesBothAreOfferedWithTheNewestFirst() {
        val offered = choices(second, Triple(first, 1L, 1), Triple(second, 2L, 1))

        assertEquals(listOf(second, first), offered.map { it.file.name })
        assertEquals(listOf(true, false), offered.map { it.file.fromThisPhone })
    }

    @Test
    fun aSingleFileIsTheOnlyOneFound() {
        val found = ServerSettingsFile.found(listOf(first to 1L, "photo.jpg" to 3L), own = first)

        assertEquals(listOf(ServerSettingsEntry(first, 1L, fromThisPhone = true)), found)
    }
}
