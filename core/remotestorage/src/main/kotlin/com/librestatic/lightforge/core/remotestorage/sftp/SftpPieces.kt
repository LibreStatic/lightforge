package com.librestatic.lightforge.core.remotestorage.sftp

import java.util.concurrent.TimeUnit
import net.schmizz.concurrent.Promise
import net.schmizz.sshj.sftp.FileAttributes
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.sftp.PacketType
import net.schmizz.sshj.sftp.RemoteFile
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPEngine
import net.schmizz.sshj.sftp.SFTPException

/**
 * Reads a stretch of a file with several requests at once, because one at a time would crawl over Wi-Fi.
 *
 * The stream of SSHJ for this goes on asking after the end of the stretch, and those answers arrive and are thrown
 * away: up to three quarters more than what was wanted. This one asks for each byte once.
 */
internal class SftpPieces private constructor(engine: SFTPEngine, path: String, handle: ByteArray, private val pieceBytes: Int) :
    RemoteFile(engine, path, handle) {
    class Asking(
        private val engine: SFTPEngine,
        private val path: String,
        private val answer: Promise<Response, SFTPException>,
        private val pieceBytes: Int,
    ) {
        fun opened(): SftpPieces {
            val response = answer.retrieve(engine.timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            return SftpPieces(engine, path, response.ensurePacketTypeIs(PacketType.HANDLE).readBytes(), pieceBytes)
        }
    }

    /** Nothing was written, so what the server says to this changes nothing: it is not waited for. */
    override fun close() {
        requester.request(newRequest(PacketType.CLOSE))
    }

    private class Asked(val at: Int, val size: Int, val answer: Promise<Response, SFTPException>)

    /** How many bytes came, fewer than [length] only where the file ends; -1 at its end. */
    fun read(position: Long, buffer: ByteArray, offset: Int, length: Int, check: () -> Unit): Int {
        val asked = ArrayDeque<Asked>()
        fun ask(at: Int, size: Int) = Asked(at, size, asyncRead(position + at, size))
        var next = 0
        var end = length
        while (true) {
            while (asked.size < AtOnce && next < end) {
                val size = minOf(pieceBytes, end - next)
                asked.addLast(ask(next, size))
                next += size
            }
            val first = asked.removeFirstOrNull() ?: break
            check()
            val answer = first.answer.retrieve(requester.timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            val came = checkReadResponse(answer, buffer, offset + first.at)
            when {
                came <= 0 -> end = minOf(end, first.at)
                // The server gives less at a time: only the rest is asked for again.
                came < first.size -> asked.addFirst(ask(first.at + came, first.size - came))
            }
        }
        return if (end == 0) -1 else end
    }

    companion object {
        /** Every server gives this much at a time. */
        private const val PieceBytes = 32_768
        private const val AtOnce = 16

        fun open(engine: SFTPEngine, path: String, pieceBytes: Int = PieceBytes): SftpPieces = ask(engine, path, pieceBytes).opened()

        /** Asks for the file without waiting, so that something else can be asked meanwhile: see [Asking.opened]. */
        fun ask(engine: SFTPEngine, path: String, pieceBytes: Int = PieceBytes): Asking {
            val request = engine.newRequest(PacketType.OPEN)
                .putString(path)
                .putUInt32(OpenMode.toMask(setOf(OpenMode.READ)).toLong())
                .putFileAttributes(FileAttributes.EMPTY)
            return Asking(engine, path, engine.request(request), pieceBytes)
        }
    }
}
