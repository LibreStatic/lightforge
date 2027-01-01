package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.MediaHeader
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

internal val JpegHead = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 16)

internal fun container(brand: String, vararg others: String): ByteArray {
    val size = 16 + others.size * 4
    return byteArrayOf(0, 0, 0, size.toByte()) + "ftyp$brand".toByteArray() + ByteArray(4) + others.joinToString("").toByteArray() + ByteArray(64)
}

class RemoteFileTypesTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun type(head: ByteArray, name: String) = MediaHeader.mimeType(head, name)

    @Test
    fun theContentCountsMoreThanTheName() {
        assertEquals("image/jpeg", type(JpegHead, "photo.txt"))
        assertEquals("image/jpeg", type(JpegHead, "photo"))
        assertEquals("image/jpeg", type(JpegHead, "photo.mp4"))
        assertEquals("image/png", type(byteArrayOf(0x89.toByte()) + "PNG\r\n".toByteArray(), "a.jpg"))
        assertEquals("video/mp4", type(container("isom", "mp42"), "clip.jpg"))
        assertEquals("image/heic", type(container("mif1", "heic"), "IMG_1.JPG"))
        assertEquals("image/avif", type(container("avif"), "x"))
        assertEquals("image/x-canon-cr3", type(container("crx "), "x.dat"))
        assertEquals("video/webm", type(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + ByteArray(8) + "webm".toByteArray(), "x"))
        val transport = ByteArray(600).also { bytes -> listOf(0, 188, 376).forEach { bytes[it] = 0x47 } }
        assertEquals("video/mp2t", type(transport, "x"))
    }

    @Test
    fun variantsOfOneFormatKeepTheNameTheyHave() {
        assertEquals("video/quicktime", type(container("isom"), "a.mov"))
        assertEquals("image/heif", type(container("heic"), "a.heif"))
    }

    @Test
    fun whatIsNeitherPhotoNorVideoIsLeftOut() {
        assertNull(type("%PDF-1.7".toByteArray() + ByteArray(20), "scan.jpg"))
        assertNull(type("export const a = 1\n".toByteArray(), "code.ts"))
        assertNull(type(container("M4A "), "song.m4a"))
        assertNull(type(container("isom"), "song.m4a"))
        assertNull(type("ID3".toByteArray() + ByteArray(40), "song.mp3"))
        assertNull(type(ByteArray(40), "data.bin"))
    }

    @Test
    fun aPhotoThatIsNotRecognizedIsNeverHidden() {
        assertEquals("image/jpeg", type(ByteArray(40), "damaged.jpg"))
        assertEquals("video/mp4", type(ByteArray(40), "odd.mp4"))
    }

    @Test
    fun rawPhotosAreToldApartInsideTheirCommonContainer() {
        fun tiff(tag: Int, value: ByteArray = ByteArray(4), extra: ByteArray = ByteArray(0)) =
            byteArrayOf('I'.code.toByte(), 'I'.code.toByte(), 42, 0, 8, 0, 0, 0, 1, 0, tag.toByte(), (tag shr 8).toByte(), 2, 0, 6, 0, 0, 0) +
                value + ByteArray(4) + extra
        assertEquals("image/x-adobe-dng", type(tiff(0xC612), "a.tif"))
        assertEquals("image/x-nikon-nef", type(tiff(0x010F, byteArrayOf(26, 0, 0, 0), "NIKON\u0000".toByteArray()), "a"))
        assertEquals("image/x-sony-arw", type(tiff(0x0100), "a.arw"))
        assertEquals("image/tiff", type(tiff(0x0100), "a"))
    }

    @Test
    fun eachFileIsLookedAtOnce() {
        val server = FakeServer()
        server.file("/a/photo.txt", JpegHead, date = 5)
        server.file("/a/notes.txt", "hello".toByteArray(), date = 5)
        server.file("/a/real.jpg", JpegHead, date = 5)
        val sessions = RemoteSessions { _, _ -> server.connect() }
        val types = RemoteFileTypes(temporary.newFolder(), sessions)
        val folders = RemoteFolders(sessions, RemoteFolderCache(temporary.newFolder()), types)
        val path = RemotePath.parse("/a")

        val first = folders.load("s", path)
        assertEquals(listOf("real.jpg"), first.media.map { it.name })
        assertEquals("real.jpg", first.unchecked.last().name)
        val corrected = first.corrected("s", path, first.unchecked, folders.findTypes("s", path, first.unchecked))
        assertEquals(listOf("photo.txt", "real.jpg"), corrected.media.map { it.name })
        assertEquals("image/jpeg", corrected.media.first().mimeType)

        val again = folders.load("s", path)
        assertEquals(corrected.media, again.media)
        assertEquals(emptyList<Any>(), again.unchecked)
        assertEquals(3, server.opened.size)

        // Another version of the file is another file.
        server.file("/a/photo.txt", "now it is text".toByteArray(), date = 6)
        assertEquals(listOf("photo.txt"), folders.load("s", path).unchecked.map { it.name })
    }

    @Test
    fun whatWasFoundAddsUpAndSurvivesAWriteCutShort() {
        val server = FakeServer()
        repeat(6) { server.file("/a/$it.dat", JpegHead, date = 5) }
        val sessions = RemoteSessions { _, _ -> server.connect() }
        val folder = temporary.newFolder()
        val types = RemoteFileTypes(folder, sessions)
        val path = RemotePath.parse("/a")
        val items = sessions.use("s") { it.list(path) }.items.sortedBy { it.name }

        types.find("s", path, items.take(2))
        val file = folder.walk().single { it.isFile }
        val first = file.length()
        types.find("s", path, items.subList(2, 4))
        assertEquals(setOf("0.dat", "1.dat", "2.dat", "3.dat"), types.saved("s", path).keys)

        file.writeBytes(file.readBytes().copyOf(((first + file.length()) / 2).toInt()))
        assertEquals(setOf("0.dat", "1.dat"), types.saved("s", path).keys)
        types.find("s", path, items.drop(4))
        assertEquals(setOf("0.dat", "1.dat", "4.dat", "5.dat"), types.saved("s", path).keys)

        // Files that change again and again do not make it grow for ever.
        repeat(20) { types.find("s", path, items.take(2)) }
        val grown = file.length()
        assertEquals(4, types.saved("s", path).size)
        assertTrue(file.length() < grown / 4)
    }

    @Test
    fun withoutTheSettingOnlyNamesCount() {
        val server = FakeServer()
        server.file("/a/photo.txt", JpegHead)
        val sessions = RemoteSessions { _, _ -> server.connect() }
        val folders =
            RemoteFolders(sessions, RemoteFolderCache(temporary.newFolder()), RemoteFileTypes(temporary.newFolder(), sessions), { false })
        val folder = folders.load("s", RemotePath.parse("/a"))
        assertEquals(emptyList<Any>(), folder.media)
        assertEquals(emptyList<Any>(), folder.unchecked)
    }
}
