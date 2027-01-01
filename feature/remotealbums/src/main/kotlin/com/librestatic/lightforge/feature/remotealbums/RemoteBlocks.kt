package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.browse.RemoteReadable

/**
 * Android's video readers ask for a few bytes at a time all over the file. This reads whole blocks and keeps
 * the last ones, so those reads do not become one trip to the server each.
 */
class RemoteBlocks(
    private val source: RemoteReadable,
    private val blockBytes: Int = 512 * 1024,
    private val maxBlocks: Int = 12,
) : RemoteReadable {
    private val blocks =
        object : LinkedHashMap<Long, ByteArray>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>) = size > maxBlocks
        }

    override val size: Long
        get() = source.size

    @Synchronized
    override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        if (position < 0 || position >= size) return -1
        var copied = 0
        while (copied < length && position + copied < size) {
            val at = position + copied
            val index = at / blockBytes
            val block = blocks[index] ?: load(index).also { blocks[index] = it }
            val inside = (at - index * blockBytes).toInt()
            if (inside >= block.size) break
            val count = minOf(length - copied, block.size - inside)
            block.copyInto(buffer, offset + copied, inside, inside + count)
            copied += count
        }
        return if (copied == 0 && length > 0) -1 else copied
    }

    private fun load(index: Long): ByteArray {
        val start = index * blockBytes
        val block = ByteArray(minOf(blockBytes.toLong(), size - start).toInt())
        var filled = 0
        while (filled < block.size) {
            val read = source.read(start + filled, block, filled, block.size - filled)
            if (read <= 0) break
            filled += read
        }
        return if (filled == block.size) block else block.copyOf(filled)
    }

    override fun close() = source.close()
}
