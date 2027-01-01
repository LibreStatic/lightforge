package com.librestatic.lightforge.core.model.work

import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream

/**
 * The finished parts of one long job, kept on disk so that an app that is closed half way goes on from them.
 *
 * A part counts only once it is completely written, synced, renamed into place and noted in the manifest, so a kill at
 * any moment leaves either the whole part or nothing that will be used. Everything belongs to one [open] signature
 * (source, recipe and app version): with another one the directory starts empty, and an old part is never mixed in.
 *
 * Not safe for two writers: whoever runs a job must make sure only one run of it is active.
 */
class PartialWork private constructor(val directory: File, private val manifest: DurableProperties) {
    private val verified = HashSet<String>()

    /** Grows with every finished part, across restarts. Equal numbers mean that nothing was achieved in between. */
    val progress: Long get() = manifest[ProgressKey]?.toLongOrNull() ?: 0L

    fun value(key: String): String? = manifest["value.$key"]

    /** Notes a small result, or forgets it with null. */
    fun record(key: String, value: String?) = manifest.update { put("value.$key", value) }

    /** The finished part [name], or null when it was never finished or its bytes are not the ones that were written. */
    fun finished(name: String): File? {
        val note = manifest["file.$name"] ?: return null
        val file = File(directory, name)
        if (name in verified && file.isFile) return file
        if (file.isFile && note == describe(file)) return file.also { verified += name }
        discard(name)
        return null
    }

    /** Makes the part [name] unless it is already there. [make] writes to a file that only becomes the part at the end. */
    inline fun part(name: String, make: (File) -> Unit): File {
        finished(name)?.let { return it }
        val draft = draft(name)
        make(draft)
        return complete(name, draft)
    }

    /** An empty place to write the part [name]; whatever an earlier run left there is gone. */
    fun draft(name: String): File = File(directory, "$name$DraftSuffix").also { it.delete() }

    fun complete(name: String, draft: File): File {
        check(draft.isFile && draft.length() > 0) { "Part $name is empty" }
        FileChannel.open(draft.toPath(), StandardOpenOption.WRITE).use { it.force(true) }
        val note = describe(draft)
        val file = File(directory, name)
        check(draft.renameTo(file)) { "Part $name could not be kept" }
        syncDirectory(directory)
        manifest.update { put("file.$name", note); put(ProgressKey, (progress + 1).toString()) }
        verified += name
        return file
    }

    /** Lets go of a part that is no longer needed, to give its space back early. */
    fun discard(name: String) {
        verified -= name
        manifest.update { put("file.$name", null) }
        File(directory, name).delete()
        File(directory, "$name$DraftSuffix").delete()
    }

    /** A part that grows in steps and can go on from the last step; see [GrowingPart]. */
    fun growing(name: String): GrowingPart = GrowingPart(name)

    /** Lets go of everything that was made, for a job that goes on but has to start over. */
    fun reset() {
        verified.clear()
        directory.listFiles().orEmpty().filter { it.name != ManifestName }.forEach { it.deleteRecursively() }
        manifest.update { keepOnly(setOf(SignatureKey, ProgressKey)) }
    }

    /** Removes the job's files. */
    fun clear() {
        directory.deleteRecursively()
    }

    /**
     * A file written front to back in steps. [commit] makes everything written so far permanent together with a note;
     * after a restart the file is cut back to the last commit and [note] and [steps] say where to go on.
     */
    inner class GrowingPart internal constructor(private val name: String) : AutoCloseable {
        private val file = File(directory, "$name$DraftSuffix")
        private val access: RandomAccessFile
        private val crc = CRC32()
        private var length = 0L
        var steps = 0
            private set
        var note: String? = null
            private set

        /** Writes at the end. Not buffered: hand it blocks. */
        val output: OutputStream = object : OutputStream() {
            override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)
            override fun write(bytes: ByteArray, offset: Int, count: Int) {
                access.write(bytes, offset, count)
                crc.update(bytes, offset, count)
                length += count
            }
        }

        init {
            val saved = manifest["grow.$name"]?.split('|', limit = 4)
            val committed = saved?.getOrNull(1)?.toLongOrNull()
            if (saved != null && committed != null && file.length() >= committed && crcOf(committed) == saved[2]) {
                steps = saved[0].toInt()
                length = committed
                note = saved.getOrNull(3)
            } else {
                crc.reset()
                file.delete()
                if (saved != null) manifest.update { put("grow.$name", null) }
            }
            access = RandomAccessFile(file, "rw")
            access.setLength(length)
            access.seek(length)
        }

        fun commit(note: String) {
            access.fd.sync()
            steps++
            this.note = note
            manifest.update {
                put("grow.$name", "$steps|$length|${crc.value.toString(16)}|$note")
                put(ProgressKey, (progress + 1).toString())
            }
        }

        /** Turns the file into the finished part [name]. */
        fun finish(): File {
            access.fd.sync()
            access.close()
            return complete(name, file).also { manifest.update { put("grow.$name", null) } }
        }

        override fun close() = access.close()

        private fun crcOf(count: Long): String {
            BufferedInputStream(file.inputStream(), BufferBytes).use { input ->
                val buffer = ByteArray(BufferBytes)
                var left = count
                while (left > 0) {
                    val read = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                    if (read < 0) return ""
                    crc.update(buffer, 0, read)
                    left -= read
                }
            }
            return crc.value.toString(16)
        }
    }

    companion object {
        private const val ProgressKey = "progress"
        private const val SignatureKey = "signature"
        private const val ManifestName = "parts"
        const val DraftSuffix = ".part"
        private const val BufferBytes = 256 * 1_024

        /** Opens the parts kept in [directory] for [signature]; those of any other signature are deleted. */
        fun open(directory: File, signature: String): PartialWork {
            val wanted = sha256(signature)
            val kept = DurableProperties(File(directory, ManifestName))
            if (kept[SignatureKey] != wanted) {
                directory.deleteRecursively()
                check(directory.mkdirs() || directory.isDirectory) { "No place for the unfinished work" }
                val fresh = DurableProperties(File(directory, ManifestName))
                fresh.update { put(SignatureKey, wanted) }
                return PartialWork(directory, fresh)
            }
            return PartialWork(directory, kept)
        }

        /** What [open] would report as [progress], without needing the signature. */
        fun progressIn(directory: File): Long =
            DurableProperties(File(directory, ManifestName))[ProgressKey]?.toLongOrNull() ?: 0L

        private fun describe(file: File): String {
            val crc = CRC32()
            CheckedInputStream(file.inputStream(), crc).use { input ->
                val buffer = ByteArray(BufferBytes)
                while (input.read(buffer) >= 0) Unit
            }
            return "${file.length()}|${crc.value.toString(16)}"
        }

        fun sha256(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

/** A small set of notes that is replaced as a whole: after a kill it holds either the old notes or the new ones. */
class DurableProperties(private val file: File) {
    private var values: Map<String, String> = read()

    @Synchronized
    operator fun get(key: String): String? = values[key]

    @Synchronized
    fun update(change: Editor.() -> Unit) {
        val next = Editor(LinkedHashMap(values)).apply(change).values
        if (next == values) return
        val body = next.entries.joinToString("\n") { (key, value) -> "${escape(key)}=${escape(value)}" }.toByteArray()
        val draft = File(file.path + ".new")
        FileOutputStream(draft).use { output ->
            output.write("${checksum(body)}\n".toByteArray())
            output.write(body)
            output.fd.sync()
        }
        check(draft.renameTo(file)) { "Notes could not be replaced" }
        file.parentFile?.let(::syncDirectory)
        values = next
    }

    class Editor internal constructor(internal val values: LinkedHashMap<String, String>) {
        fun put(key: String, value: String?) {
            if (value == null) values.remove(key) else values[key] = value
        }

        fun keepOnly(keys: Set<String>) {
            values.keys.retainAll(keys)
        }
    }

    private fun read(): Map<String, String> = runCatching {
        val bytes = file.readBytes()
        val split = bytes.indexOf('\n'.code.toByte())
        val body = bytes.copyOfRange(split + 1, bytes.size)
        check(split > 0 && String(bytes, 0, split) == checksum(body))
        String(body).lineSequence().filter { it.isNotEmpty() }.associate { line ->
            val at = line.indexOf('=')
            unescape(line.substring(0, at)) to unescape(line.substring(at + 1))
        }
    }.getOrDefault(emptyMap())

    private fun checksum(bytes: ByteArray) = CRC32().apply { update(bytes) }.value.toString(16)

    private fun escape(text: String) = text.replace("%", "%25").replace("=", "%3D").replace("\n", "%0A").replace("\r", "%0D")

    private fun unescape(text: String) = text.replace("%0D", "\r").replace("%0A", "\n").replace("%3D", "=").replace("%25", "%")
}

/** Makes a rename inside [directory] survive a power cut. Not every file system allows it, and a plain kill needs no sync. */
internal fun syncDirectory(directory: File) {
    runCatching { FileChannel.open(directory.toPath(), StandardOpenOption.READ).use { it.force(true) } }
}
