package com.librestatic.lightforge.core.remotestorage.sftp

import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemoteBrowser
import com.librestatic.lightforge.core.remotestorage.browse.RemoteFingerprint
import com.librestatic.lightforge.core.remotestorage.browse.RemoteItem
import com.librestatic.lightforge.core.remotestorage.browse.RemoteListing
import com.librestatic.lightforge.core.remotestorage.browse.RemoteOrder
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.core.remotestorage.browse.RemoteReadable
import com.librestatic.lightforge.core.remotestorage.browse.RemoteRows
import com.hierynomus.sshj.sftp.RemoteResourceSelector
import java.io.OutputStream
import java.util.EnumSet
import java.util.concurrent.atomic.AtomicReference
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.sftp.FileAttributes
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.sftp.RenameFlags
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.sftp.SFTPException

/** SSHJ matches answers to requests by id, so one session serves several readers. */
internal class SftpRemoteBrowser(
    private val ssh: SSHClient,
    private val sftp: SFTPClient,
    private val sockets: SftpSocketFactory,
    private val cancellation: RemoteCancellation,
    /** What names the server and the account. */
    account: String,
) : RemoteBrowser {
    private val command = SftpLs(ssh, sftp, cancellation, account)
    override val concurrent = true
    override val lostByAsking: Boolean
        get() = command.hungUp
    override val connected: Boolean
        get() = ssh.isConnected && ssh.isAuthenticated

    private inline fun <T> operation(writingIn: String? = null, block: () -> T): T {
        cancellation.check()
        return try {
            block()
        } catch (error: Exception) {
            cancellation.check()
            throw if (writingIn == null) sftpFailure(error) else sftpFailure(error) { sftpIsFull(sftp, writingIn) }
        }
    }

    override fun list(folder: RemotePath, limit: Int): RemoteListing = read(folder, null, limit, null)

    override fun orders(): Set<RemoteOrder.By> = operation { command.command()?.orders.orEmpty() }

    override fun read(folder: RemotePath, order: RemoteOrder?, limit: Int, onPart: ((RemoteRows) -> Unit)?): RemoteListing = operation {
        var denied = false
        val peek = onPart?.let { Peek(folder, it) }
        try {
            command.list(folder, order, limit, onQuiet = { peek?.look() }, onPart)?.let { return@operation it }
        } catch (_: SftpLs.Denied) {
            denied = true
        } finally {
            peek?.stop()
        }
        val listing = ask(folder, limit, onPart)
        // A Mac can refuse a folder by showing it empty.
        if (denied && listing.items.isEmpty()) throw RemoteStorageException(RemoteFailure.PERMISSION)
        listing
    }

    /**
     * `ls` says nothing until it looked at every file, which in a large folder of a slow disk takes many seconds. This
     * asks for the first names meanwhile, over the same connection, and gives them from the thread that waits.
     */
    private inner class Peek(private val folder: RemotePath, private val onPart: (RemoteRows) -> Unit) {
        private val from = System.nanoTime()
        private val found = AtomicReference<RemoteRows?>()
        private var started = false
        @Volatile private var stopped = false

        fun look() {
            if (!started && System.nanoTime() - from > PeekNanos) {
                started = true
                Thread({
                    // What goes wrong here is seen by the listing itself.
                    runCatching { found.set(ask(folder, PeekRows, { found.set(it) }, { stopped }).items as RemoteRows) }
                }, "sftp-peek").apply { isDaemon = true }.start()
            }
            found.getAndSet(null)?.takeIf { it.isNotEmpty() }?.let { onPart(it.asLoose()) }
        }

        fun stop() {
            stopped = true
        }
    }

    /** With the questions of SFTP itself, which every server answers, a hundred names at a time and in no order. */
    internal fun ask(folder: RemotePath, limit: Int, onPart: ((RemoteRows) -> Unit)?, stopped: () -> Boolean = { false }): RemoteListing {
        val rows = RemoteRows.Builder()
        var truncated = false
        val each = RemoteResourceSelector { entry ->
            cancellation.check()
            if (stopped()) return@RemoteResourceSelector RemoteResourceSelector.Result.BREAK
            if (!RemotePath.isSafeName(entry.name)) return@RemoteResourceSelector RemoteResourceSelector.Result.CONTINUE
            if (rows.size == limit) {
                truncated = true
                return@RemoteResourceSelector RemoteResourceSelector.Result.BREAK
            }
            val before = rows.size
            if (entry.attributes.type == FileMode.Type.SYMLINK) {
                // Reads what the link says. What it leads to can be out of the folder the person chose.
                val target = runCatching { sftp.readlink(folder.child(entry.name).toString()) }.getOrNull()
                rows.add(entry.name, false, 0, entry.attributes.mtime * 1000, link = true, target = target)
            } else item(entry.name, entry.attributes)?.let(rows::add)
            if (rows.size > before && RemoteBrowser.isPart(rows.size)) onPart?.invoke(rows.rows())
            RemoteResourceSelector.Result.CONTINUE
        }
        sftp.ls(folder.toString(), each)
        return RemoteListing(rows.rows(), truncated)
    }

    override fun folderTime(folder: RemotePath): Long? = operation {
        sftp.stat(folder.toString()).takeIf { it.has(FileAttributes.Flag.ACMODTIME) }?.let { it.mtime * 1000 }?.takeIf { it > 0 }
    }

    override fun fingerprint(folder: RemotePath, kind: String): RemoteFingerprint? = operation { command.fingerprint(folder, kind) }

    override fun stat(path: RemotePath): RemoteItem? = operation {
        try {
            item(path.name, sftp.stat(path.toString()))
        } catch (error: SFTPException) {
            if (error.statusCode == Response.StatusCode.NO_SUCH_FILE) null else throw error
        }
    }

    override fun open(path: RemotePath): RemoteReadable = operation {
        // Asked at once: the size and the handle cost one wait instead of two.
        val opening = SftpPieces.ask(sftp.sftpEngine, path.toString())
        val size = try {
            stat(path)?.takeUnless { it.directory }?.size ?: throw RemoteStorageException(RemoteFailure.NOT_FOUND)
        } catch (error: Exception) {
            // What the server opened meanwhile is not left open.
            runCatching { opening.opened().close() }
            throw error
        }
        val handle = opening.opened()
        object : RemoteReadable {
            override val size = size

            override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int = operation {
                if (position >= size) return@operation -1
                val wanted = minOf(length.toLong(), size - position).toInt()
                handle.read(position, buffer, offset, wanted, cancellation::check)
            }

            override fun close() {
                runCatching { handle.close() }
            }
        }
    }

    override fun create(path: RemotePath): OutputStream = operation(path.toString().substringBeforeLast('/').ifEmpty { "/" }) {
        val folder = path.toString().substringBeforeLast('/').ifEmpty { "/" }
        // Some servers, rclone among them, ignore EXCL and would write over the file.
        requireFree(path)
        val handle = try {
            sftp.open(path.toString(), EnumSet.of(OpenMode.WRITE, OpenMode.CREAT, OpenMode.EXCL))
        } catch (error: SFTPException) {
            if (runCatching { sftp.lstat(path.toString()) }.isSuccess)
                throw RemoteStorageException(RemoteFailure.ALREADY_EXISTS)
            throw error
        }
        object : OutputStream() {
            private var position = 0L
            private var ended = false

            override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)

            override fun write(bytes: ByteArray, start: Int, length: Int) = operation(folder) {
                var at = start
                val end = start + length
                while (at < end) {
                    cancellation.check()
                    val count = minOf(32_768, end - at)
                    handle.write(position, bytes, at, count)
                    position += count
                    at += count
                }
            }

            override fun close() {
                if (!ended) {
                    ended = true
                    operation(folder) { handle.close() }
                }
            }
        }
    }

    override fun createFolder(path: RemotePath) = operation {
        requireFree(path)
        sftp.mkdir(path.toString())
    }

    override fun move(from: RemotePath, to: RemotePath) = operation {
        requireFree(to)
        // Without flags the server has to refuse an existing destination.
        sftp.rename(from.toString(), to.toString(), emptySet<RenameFlags>())
    }

    override fun delete(path: RemotePath, directory: Boolean) = operation {
        if (directory) sftp.rmdir(path.toString()) else sftp.rm(path.toString())
    }

    override fun setModified(path: RemotePath, millis: Long) = operation {
        val seconds = millis / 1000
        sftp.setattr(path.toString(), FileAttributes.Builder().withAtimeMtime(seconds, seconds).build())
    }

    private fun requireFree(path: RemotePath) {
        if (runCatching { sftp.lstat(path.toString()) }.isSuccess)
            throw RemoteStorageException(RemoteFailure.ALREADY_EXISTS)
    }

    override fun close() {
        runCatching { sftp.close() }
        runCatching { ssh.close() }
        sockets.close()
    }

    private companion object {
        /** Most folders are listed before this. */
        const val PeekNanos = 700_000_000L
        const val PeekRows = 5_000
    }

    private fun item(name: String, attributes: FileAttributes): RemoteItem? {
        val directory = when (attributes.type) {
            FileMode.Type.DIRECTORY -> true
            FileMode.Type.REGULAR -> false
            else -> return null
        }
        return RemoteItem(name, directory, attributes.size.coerceAtLeast(0), attributes.mtime * 1000)
    }
}
