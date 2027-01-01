package com.librestatic.lightforge.feature.viewer

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class Mp4RepairTest {
    private class Input(val bytes: ByteArray) : Mp4Repair.Source {
        override fun size() = bytes.size.toLong()
        override fun read(position: Long, dest: ByteArray, offset: Int, length: Int) {
            check(position >= 0 && position <= size() - length)
            bytes.copyInto(dest, offset, position.toInt(), position.toInt() + length)
        }
    }

    private val original = File("src/androidTest/assets/h264.mp4").readBytes()
    private val text = original.toString(Charsets.ISO_8859_1)
    private fun withoutConfig(): ByteArray {
        val tag = text.indexOf("avcC")
        val end = tag - 4 + ByteBuffer.wrap(original, tag - 4, 4).int
        return original.clone().apply { fill(0, tag + 4, end) }
    }

    @Test fun configurationRepairRestoresSamplesAndRandomAccessWithoutChangingInputs() {
        val broken = withoutConfig()
        val control = original.clone()
        val reference = original.clone()
        // Alter a reference sample. It must never appear in the repaired movie.
        val sample = text.indexOf("mdat") + 99
        reference[sample] = reference[sample].inc()
        assertTrue(AssistedMp4.candidate(Input(broken)))
        val fixed = AssistedMp4.repair(Input(broken), Input(reference))
        assertEquals(original.size.toLong(), fixed.size())
        val result = ByteArray(original.size)
        fixed.read(0, result, 0, result.size)
        assertArrayEquals(control, result)
        val rng = Random(73)
        repeat(100) {
            val length = rng.nextInt(1, 4096)
            val from = rng.nextInt(result.size - length)
            val block = ByteArray(length + 2)
            fixed.read(from.toLong(), block, 1, length)
            assertArrayEquals(control.copyOfRange(from, from + length), block.copyOfRange(1, length + 1))
        }
        assertArrayEquals(withoutConfig(), broken)
        assertEquals(control[sample].inc(), reference[sample])
    }

    @Test fun noPromptForJunkEmptyPayloadOrTruncatedHeaders() {
        val start = text.indexOf("mdat") + 4
        val empty = original.copyOf().apply { fill(0, start) }
        for (bytes in listOf(ByteArray(0), ByteArray(24), "ftypisommdat".repeat(500).toByteArray(),
                original.copyOf(start), empty)) {
            assertFalse(runCatching { AssistedMp4.candidate(Input(bytes)) }.getOrDefault(false))
        }
    }

    @Test fun hevcRestoresParameterSetsButNotMetadataFromTheReference() {
        val donor = File("src/androidTest/assets/hevc.mp4").readBytes()
        val tag = donor.toString(Charsets.ISO_8859_1).indexOf("hvcC")
        val end = tag - 4 + ByteBuffer.wrap(donor, tag - 4, 4).int
        val broken = donor.clone().apply { fill(0, tag + 4, end) }
        assertTrue(AssistedMp4.candidate(Input(broken)))
        val fixed = AssistedMp4.repair(Input(broken), Input(donor))
        val result = ByteArray(donor.size)
        fixed.read(0, result, 0, result.size)
        assertFalse(AssistedMp4.candidate(Input(result)))
        assertArrayEquals(donor.copyOfRange(end, donor.size), result.copyOfRange(end, result.size))
        assertEquals(3, result[tag + 4 + 22].toInt())
        assertFalse(result.toString(Charsets.ISO_8859_1).contains("x265 - core"))
    }

    @Test fun unrelatedCodecCannotSupplyAVCConfiguration() {
        val other = File("src/androidTest/assets/hevc.mp4").readBytes()
        assertThrows(IOException::class.java) { AssistedMp4.repair(Input(withoutConfig()), Input(other)) }
    }
}
