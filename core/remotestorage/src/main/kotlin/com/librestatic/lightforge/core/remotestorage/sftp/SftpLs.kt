package com.librestatic.lightforge.core.remotestorage.sftp

import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemoteFingerprint
import com.librestatic.lightforge.core.remotestorage.browse.RemoteListing
import com.librestatic.lightforge.core.remotestorage.browse.RemoteOrder
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.RemoteRows
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.connection.channel.Channel
import net.schmizz.sshj.connection.channel.direct.Session
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.SFTPClient

/**
 * How to ask one kind of `ls` for rows that can be read without doubt. The text of the commands is fixed here: nothing
 * but the path of the folder is ever added to it, by [LsCommand.quoted].
 */
internal enum class LsKind(
    val flags: String,
    val clock: LsClock,
    /** Every row ends with a zero byte, which no name can hold. With line ends, a name can hold one. */
    val zero: Boolean = false,
    val environment: String = "LC_ALL=C",
) {
    /** GNU since 9.0. */
    GnuZero("-lnA --full-time --zero", LsClock.Full, zero = true),
    /** GNU before that, BusyBox and uutils. */
    Full("-lnA --full-time", LsClock.Full),
    /** Apple and FreeBSD. */
    BsdSeconds("-lnA -D '%s'", LsClock.Seconds),
    /** The same before they had `-D`. The time comes without its zone, so the zone is given. */
    BsdWords("-lnA -T", LsClock.Words, environment = "LC_ALL=C TZ=UTC0"),
}

internal enum class LsClock { Full, Seconds, Words }

/** One way of listing a folder that was seen to work on this connection. */
internal data class LsCommand(val kind: LsKind, val natural: Boolean) {
    /** `-v` means another thing on a Mac, where it is accepted all the same. */
    val orders: Set<RemoteOrder.By>
        get() = if (natural) RemoteOrder.By.entries.toSet() else RemoteOrder.By.entries.toSet() - RemoteOrder.By.Name

    private fun flags(order: RemoteOrder): String {
        val by =
            when (order.by) {
                RemoteOrder.By.Name -> " -v"
                RemoteOrder.By.ExactName -> ""
                RemoteOrder.By.Modified -> " -t"
                RemoteOrder.By.Size -> " -S"
            }
        return kind.flags + by + if (order.reversed) " -r" else ""
    }

    fun rows(folder: String, order: RemoteOrder) = "${kind.environment} ls ${flags(order)} -- $folder"

    /** What [rows] prints is the same text each time, so its hash tells whether anything changed. */
    fun print(order: RemoteOrder) = "ls ${flags(order)}"

    companion object {
        /** The same names alone, to notice one with a line end in it. */
        fun names(folder: String) = "LC_ALL=C ls -1A -- $folder"

        /**
         * Null when the path cannot be given to a shell. Between single quotes every shell takes everything as it is,
         * except the backslash, which some (fish) read as an escape: those folders are listed without a command.
         * The quote itself goes between double ones and not after a backslash, for the same reason.
         */
        fun quoted(folder: RemotePath): String? {
            val path = folder.toString().trimEnd('/') + "/"
            // RemotePath already refuses every control character, line ends among them.
            if ('\\' in path || path.any { it.code < 32 || it.code == 127 }) return null
            return "'" + path.replace("'", "'\"'\"'") + "'"
        }

        /** Which kind of `ls` refused a long option, by how it says it; null when it is none of Apple's family. */
        fun bsd(complaint: String): LsKind? {
            val usage = complaint.lineSequence().firstOrNull { it.startsWith("usage: ls [-") } ?: return null
            return if ("[-D format]" in usage) LsKind.BsdSeconds else LsKind.BsdWords
        }
    }
}

/**
 * Reads the rows of `ls -l`. Whatever is not exactly a row ends it with [Unreadable]: a listing is right or it is not
 * used at all.
 */
internal class LsRows(private val kind: LsKind, private val limit: Int, private val onPart: ((RemoteRows) -> Unit)? = null) {
    class Unreadable : IOException()

    private val rows = RemoteRows.Builder()
    /** A folder with nothing in it has this line too, except on a Mac. */
    var started = false
        private set
    private var at = 0
    private var line = ByteArray(0)
    private var end = 0
    var truncated = false
        private set

    /** Of every row, also of what is not kept, to compare with the names alone. */
    var count = 0L
        private set
    var nameBytes = 0L
        private set

    fun rows(): RemoteRows = rows.rows()

    val size: Int
        get() = rows.size

    /** One row without its end. */
    fun add(bytes: ByteArray, length: Int) {
        line = bytes
        end = length
        at = 0
        if (!started) {
            started = true
            if (!isTotal()) throw Unreadable()
            return
        }
        row()
    }

    private fun isTotal(): Boolean {
        if (end < 7 || String(line, 0, 6, Charsets.ISO_8859_1) != "total ") return false
        return (6 until end).all { line[it] in Digits }
    }

    private fun row() {
        if (end < 11) throw Unreadable()
        val type = line[0].toInt().toChar()
        if (type !in "-dlbcpsw") throw Unreadable()
        // "rwxr-xr-x", and one more mark for special permissions: "@" and "+" on a Mac, "." and "+" on Linux.
        for (index in 1..9) if (line[index].toInt().toChar() !in "rwxsStT-") throw Unreadable()
        at = 10
        while (at < end && line[at] != Space) if (line[at++].toInt().toChar() !in "@+.%") throw Unreadable()
        repeat(3) { number() }
        var size = number(comma = type == 'b' || type == 'c')
        // For a device there are two numbers instead of a size.
        if (at < end && line[at] == Comma) {
            at++
            size = number()
        }
        val seconds =
            when (kind.clock) {
                LsClock.Full -> fullTime()
                LsClock.Seconds -> number(sign = true)
                LsClock.Words -> wordTime()
            }
        // Exactly one space: the name can begin with more.
        if (at >= end - 1 || line[at] != Space) throw Unreadable()
        at++
        count++
        if (type != 'l') {
            nameBytes += end - at
            if (type != '-' && type != 'd') return
            keep(String(line, at, end - at, Charsets.UTF_8), type == 'd', size, seconds, null)
            return
        }
        val arrow = arrow(size)
        nameBytes += arrow - at
        keep(
            String(line, at, arrow - at, Charsets.UTF_8), false, 0, seconds,
            String(line, arrow + Arrow.size, end - arrow - Arrow.size, Charsets.UTF_8),
        )
    }

    /**
     * Where " -> " is. A name can hold one too, but the size of a link is the length of what it says. Where a server
     * gives another size, only a row with a single arrow is clear.
     */
    private fun arrow(size: Long): Int {
        val bySize = end - size - Arrow.size
        if (size > 0 && bySize > at && isArrow(bySize.toInt())) return bySize.toInt()
        val found = (at + 1..end - Arrow.size).filter(::isArrow)
        return found.singleOrNull() ?: throw Unreadable()
    }

    private fun isArrow(position: Int) = Arrow.indices.all { line[position + it] == Arrow[it] }

    private fun keep(name: String, folder: Boolean, size: Long, seconds: Long, target: String?) {
        if (!RemotePath.isSafeName(name)) return
        if (rows.size == limit) {
            truncated = true
            return
        }
        // The same as what SFTP says, whose date is a number without a sign: a file is the same one in both.
        rows.add(name, folder, size, (seconds and 0xffffffffL) * 1000, link = target != null, target = target)
        if (onPart != null && RemoteBrowser.isPart(rows.size)) onPart.invoke(rows.rows())
    }

    private fun spaces() {
        if (at >= end || line[at] != Space) throw Unreadable()
        while (at < end && line[at] == Space) at++
    }

    private fun number(sign: Boolean = false, comma: Boolean = false): Long {
        spaces()
        val negative = sign && at < end && line[at] == Minus
        if (negative) at++
        val value = digits(18)
        if (at < end && line[at] != Space && !(comma && line[at] == Comma)) throw Unreadable()
        return if (negative) -value else value
    }

    private fun digits(most: Int, exactly: Boolean = false): Long {
        val from = at
        var value = 0L
        while (at < end && line[at] in Digits && at - from < most) value = value * 10 + (line[at++] - Zero)
        if (at == from || exactly && at - from != most) throw Unreadable()
        return value
    }

    private fun mark(expected: Char) {
        if (at >= end || line[at] != expected.code.toByte()) throw Unreadable()
        at++
    }

    private fun clock(): Long {
        val hours = digits(2, exactly = true)
        mark(':')
        val minutes = digits(2, exactly = true)
        mark(':')
        val seconds = digits(2, exactly = true)
        if (hours > 23 || minutes > 59 || seconds > 60) throw Unreadable()
        return hours * 3600 + minutes * 60 + seconds
    }

    /** "2026-12-30 10:15:30 +0100", with a fraction of a second or without it. */
    private fun fullTime(): Long {
        spaces()
        val before = line[at] == Minus
        if (before) at++
        val year = digits(9)
        mark('-')
        val month = digits(2, exactly = true)
        mark('-')
        val day = digits(2, exactly = true)
        mark(' ')
        val time = clock()
        if (at < end && line[at] == '.'.code.toByte()) {
            at++
            digits(9)
        }
        mark(' ')
        val west = at < end && line[at] == Minus
        mark(if (west) '-' else '+')
        val zone = digits(4, exactly = true)
        val offset = (zone / 100 * 60 + zone % 100) * 60
        return seconds(if (before) -year else year, month, day) + time - if (west) -offset else offset
    }

    /** "Dec 30 10:15:30 2026". */
    private fun wordTime(): Long {
        spaces()
        if (end - at < 3) throw Unreadable()
        val month = Months.indexOf(String(line, at, 3, Charsets.ISO_8859_1)) + 1
        if (month == 0) throw Unreadable()
        at += 3
        val day = number()
        spaces()
        val time = clock()
        return seconds(number(), month.toLong(), day) + time
    }

    private fun seconds(year: Long, month: Long, day: Long): Long {
        if (month !in 1..12 || day !in 1..31) throw Unreadable()
        // Days since 1970, counting years from March so that the odd day of February is the last one.
        val years = if (month <= 2) year - 1 else year
        val era = Math.floorDiv(years, 400L)
        val inEra = years - era * 400
        val inYear = (153 * (if (month > 2) month - 3 else month + 9) + 2) / 5 + day - 1
        return (era * 146_097 + inEra * 365 + inEra / 4 - inEra / 100 + inYear - 719_468) * 86_400
    }

    private companion object {
        val Zero = '0'.code.toByte()
        val Digits = Zero..'9'.code.toByte()
        val Space = ' '.code.toByte()
        val Comma = ','.code.toByte()
        val Minus = '-'.code.toByte()
        val Arrow = " -> ".toByteArray()
        val Months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    }
}

/** Cuts what arrives at each [separator] and hashes all of it on the way. */
internal class LsText(private val separator: Byte, private val hash: MessageDigest?, private val onRow: (ByteArray, Int) -> Unit) {
    private var row = ByteArray(512)
    private var filled = 0

    fun add(bytes: ByteArray, length: Int) {
        hash?.update(bytes, 0, length)
        var from = 0
        for (index in 0 until length) {
            if (bytes[index] != separator) continue
            keep(bytes, from, index)
            onRow(row, filled)
            filled = 0
            from = index + 1
        }
        keep(bytes, from, length)
    }

    /** A last row without its end was cut short. */
    val complete: Boolean
        get() = filled == 0

    private fun keep(bytes: ByteArray, from: Int, until: Int) {
        val needed = filled + until - from
        // A name and a link have 4096 bytes at the most each; more is not a row.
        if (needed > 16 * 1024) throw LsRows.Unreadable()
        if (needed > row.size) row = row.copyOf(maxOf(needed, row.size * 2))
        bytes.copyInto(row, filled, from, until)
        filled = needed
    }
}

/**
 * Lists folders with the `ls` of the server, over the connection that is already signed in. It sorts and it sends
 * everything at once, where SFTP sends a hundred names for each question.
 *
 * Only that command, or that command and a hash of what it prints: they read, and nothing is ever written or changed.
 * Everything that is not as expected gives null and the caller goes on with SFTP, without telling anybody.
 */
internal class SftpLs(
    private val ssh: SSHClient,
    private val sftp: SFTPClient,
    private val cancellation: RemoteCancellation,
    /** What names this server and account, to remember that it hangs up on whoever sends a command. */
    private val account: String,
    private val probeMillis: Long = 10_000,
    private val idleMillis: Long = 30_000,
) {
    /** The server let the folder be seen by nobody: not the same as an empty one. */
    class Denied : IOException()

    private class Idle : IOException()

    private class Answer(val status: Int?, val complaint: String)

    private var asked = false
    private var command: LsCommand? = null
    private var hashes = listOf("sha256sum", "shasum -a 256")

    /** Whether asking for a command is what ended this connection. Another one will not ask. */
    @Volatile
    var hungUp = false
        private set

    /** Asked for once in each connection. The first folder that is listed waits for it. */
    @Synchronized
    fun command(): LsCommand? {
        if (asked) return command
        asked = true
        if (HungUp[account]?.let { System.nanoTime() - it < TimeUnit.MINUTES.toNanos(HungUpMinutes) } == true) return null
        command =
            try {
                probe()
            } catch (error: RemoteStorageException) {
                throw error
            } catch (_: Exception) {
                null
            }
        if (!ssh.isConnected) {
            hungUp = true
            HungUp[account] = System.nanoTime()
        }
        return command
    }

    /**
     * Lists the top of the server, which is the same for everybody, both ways. Only when both say the same is the
     * command used: the folders that a NAS shows over SFTP are often in another place for its shell.
     */
    private fun probe(): LsCommand? {
        val top = LsCommand.quoted(RemotePath.Root) ?: return null
        val expected = sftp.ls("/").filter { RemotePath.isSafeName(it.name) }
        fun works(command: LsCommand, onComplaint: (String) -> Unit = {}): Boolean {
            val rows = LsRows(command.kind, Int.MAX_VALUE)
            val order = RemoteOrder(if (command.natural) RemoteOrder.By.Name else RemoteOrder.By.ExactName)
            val answer = run(command.rows(top, order), probeMillis, text(command.kind, null, rows))
            onComplaint(answer.complaint)
            if (answer.status != 0) return false
            val listed = rows.rows()
            val index = (0 until listed.size).associateBy(listed::name)
            val known = expected.filter { it.attributes.type in Known }
            if (known.isEmpty() || index.size != listed.size || index.size != known.size) return false
            var same = 0
            for (entry in known) {
                val at = index[entry.name] ?: return false
                val link = entry.attributes.type == FileMode.Type.SYMLINK
                if (listed.isLink(at) != link || listed.isFolder(at) != (entry.attributes.type == FileMode.Type.DIRECTORY)) return false
                if (listed.modified(at) == entry.attributes.mtime * 1000 && (link || listed.isFolder(at) || listed.bytes(at) == entry.attributes.size)) same++
            }
            // Some folders of the system change all the time.
            return same * 2 > known.size
        }
        var bsd: LsKind? = null
        LsCommand(LsKind.GnuZero, natural = true).let { command ->
            if (runCatching { works(command) { bsd = LsCommand.bsd(it) } }.unlessCancelled()) return command
        }
        // What kind it is decides, and not which options it takes: the same letter means other things in another one.
        val others =
            bsd?.let { listOf(LsCommand(it, natural = false)) }
                ?: listOf(LsCommand(LsKind.Full, natural = true), LsCommand(LsKind.Full, natural = false))
        return others.firstOrNull { command -> ssh.isConnected && runCatching { works(command) }.unlessCancelled() }
    }

    private fun Result<Boolean>.unlessCancelled(): Boolean =
        getOrElse { if (it is RemoteStorageException || it is Idle) throw it else false }

    private fun text(kind: LsKind, hash: MessageDigest?, rows: LsRows) =
        LsText(if (kind.zero) 0 else '\n'.code.toByte(), hash, rows::add)

    /** Null to list it with SFTP. What [onPart] throws ends it. */
    fun list(
        folder: RemotePath, order: RemoteOrder?, limit: Int,
        /** Called again and again, from this thread, while the server says nothing yet. */
        onQuiet: () -> Unit = {},
        onPart: ((RemoteRows) -> Unit)?,
    ): RemoteListing? {
        val command = command() ?: return null
        val path = LsCommand.quoted(folder) ?: return null
        val sorted = order?.takeIf { it.by in command.orders } ?: RemoteOrder(RemoteOrder.By.ExactName)
        val rows = LsRows(command.kind, limit, onPart)
        val hash = MessageDigest.getInstance("SHA-256")
        val text = text(command.kind, hash, rows)
        return unlessBroken {
            val names = if (command.kind.zero) null else start(LsCommand.names(path))
            try {
                val answer = run(command.rows(path, sorted), idleMillis, text, { if (!rows.started) onQuiet() }) { rows.truncated && names == null }
                if (answer == null) return@unlessBroken RemoteListing(rows.rows(), true, sorted.takeIf { order == it })
                if (answer.status != 0) {
                    if (Refusals.any { it in answer.complaint }) throw Denied()
                    return@unlessBroken null
                }
                if (!text.complete || !rows.started) return@unlessBroken null
                if (names != null && !names.agree(rows)) return@unlessBroken null
                RemoteListing(
                    rows.rows(), rows.truncated, sorted.takeIf { order == it },
                    if (rows.truncated) null else RemoteFingerprint(command.print(sorted), hash.digest().hex()),
                )
            } finally {
                names?.let(::end)
            }
        }
    }

    /**
     * Without zero bytes, a name with a line end in it gives two rows, and the second can be made to look like a file
     * that is not there. Then the names alone are longer than the ones of the rows, or there are more of them.
     */
    private fun Session.Command.agree(rows: LsRows): Boolean {
        var count = 0L
        var bytes = 0L
        val answer =
            finish(this, idleMillis, LsText('\n'.code.toByte(), null) { _, length ->
                count++
                bytes += length
            }) { false }
        return answer?.status == 0 && count == rows.count && bytes == rows.nameBytes
    }

    /** Null when the server cannot say it now, which is not a sign of any change. */
    fun fingerprint(folder: RemotePath, kind: String): RemoteFingerprint? {
        val command = command() ?: return null
        val path = LsCommand.quoted(folder) ?: return null
        val order =
            RemoteOrder.By.entries.flatMap { listOf(RemoteOrder(it), RemoteOrder(it, reversed = true)) }
                .firstOrNull { it.by in command.orders && command.print(it) == kind } ?: return null
        return unlessBroken {
            for (program in synchronized(this) { hashes }) {
                val said = StringBuilder()
                val answer =
                    run(command.rows(path, order) + " | " + program, idleMillis, LsText('\n'.code.toByte(), null) { bytes, length ->
                        said.append(String(bytes, 0, length, Charsets.ISO_8859_1)).append('\n')
                    })
                val value = Printed.matchEntire(said)?.groupValues?.get(1)
                // The hash ends well also when `ls` did not: it is only good when nobody complained.
                if (answer.status == 0 && value != null && value != Nothing) {
                    synchronized(this) { hashes = listOf(program) }
                    return@unlessBroken value.takeIf { answer.complaint.isEmpty() }?.let { RemoteFingerprint(kind, it) }
                }
                if (answer.status != 127) return@unlessBroken null
                synchronized(this) { hashes = hashes - program }
            }
            null
        }
    }

    private fun <T> unlessBroken(block: () -> T?): T? =
        try {
            block()
        } catch (error: RemoteStorageException) {
            throw error
        } catch (error: Denied) {
            throw error
        } catch (error: Idle) {
            // It takes the command and says nothing: not again in this connection.
            synchronized(this) { command = null }
            null
        } catch (_: IOException) {
            null
        }

    private fun run(command: String, idle: Long, text: LsText): Answer = run(command, idle, text) { false }!!

    /** Null when [enough] ended it before the server did. */
    private fun run(command: String, idle: Long, text: LsText, onQuiet: () -> Unit = {}, enough: () -> Boolean): Answer? {
        val running = start(command)
        try {
            return finish(running, idle, text, onQuiet, enough)
        } finally {
            end(running)
        }
    }

    /** Without a terminal: with one, `ls` hides the characters that cannot be shown. */
    private fun start(command: String): Session.Command {
        cancellation.check()
        val session = ssh.startSession()
        try {
            // Nothing is ever sent to it. An account that is only for files waits for something and ends with this.
            return session.exec(command).also { running -> runCatching { running.outputStream.close() } }
        } catch (error: Exception) {
            end(session)
            throw error
        }
    }

    private fun finish(running: Session.Command, idle: Long, text: LsText, onQuiet: () -> Unit = {}, enough: () -> Boolean): Answer? {
        val buffer = ByteArray(64 * 1024)
        val input = running.inputStream
        while (true) {
            val count = input.patiently(running, idle, buffer, onQuiet)
            if (count < 0) break
            text.add(buffer, count)
            if (enough()) return null
        }
        runCatching { running.join(idle, TimeUnit.MILLISECONDS) }
        val errors = running.errorStream
        val complaint = ByteArray(minOf(errors.available(), 4096))
        val read = if (complaint.isEmpty()) 0 else errors.read(complaint)
        return Answer(running.exitStatus, String(complaint, 0, maxOf(read, 0), Charsets.UTF_8))
    }

    /** The library waits for ever for what a command prints. */
    private fun InputStream.patiently(running: Session.Command, idle: Long, buffer: ByteArray, onQuiet: () -> Unit): Int {
        val limit = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(idle)
        while (available() == 0 && running.isOpen && !running.isEOF) {
            cancellation.check()
            if (System.nanoTime() > limit) throw Idle()
            onQuiet()
            try {
                Thread.sleep(2)
            } catch (error: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException().initCause(error)
            }
        }
        return read(buffer)
    }

    /** Closing waits for the answer of the server: one that is still busy is left for another thread. */
    private fun end(channel: Channel) {
        if (!channel.isOpen) return
        Thread({ runCatching { channel.close() } }, "sftp-ls-end").apply { isDaemon = true }.start()
    }

    private companion object {
        val Known = setOf(FileMode.Type.DIRECTORY, FileMode.Type.REGULAR, FileMode.Type.SYMLINK)
        val Printed = Regex("([0-9a-f]{64}) [ *]?-?\\s*")

        /** The hash of nothing at all. */
        const val Nothing = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"

        /** In the C locale. A Mac says the first one for the folders that need permission in its settings. */
        val Refusals = listOf("Operation not permitted", "Permission denied")

        /** When. The network can have been what failed, so it is asked again some time later. */
        val HungUp = ConcurrentHashMap<String, Long>()
        const val HungUpMinutes = 10L

        fun ByteArray.hex() = joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}
