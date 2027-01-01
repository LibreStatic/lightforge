package com.librestatic.lightforge.core.remotestorage.webdav

import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import okhttp3.Credentials
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer

/** Enough of WebDAV over real sockets, with switches for the ways real servers stray from the standard. */
internal class FakeWebDavServer(private val root: File) : Dispatcher() {
    val web = MockWebServer().also { it.dispatcher = this }
    var honoursConditions = true
    var honoursRanges = true
    var readOnly = false

    override fun dispatch(request: RecordedRequest): MockResponse {
        if (request.getHeader("Authorization") != Credentials.basic("ana", "contraseña", Charsets.UTF_8)) return status(401)
        val file = file(request.requestUrl!!.encodedPath)
        val writes = request.method in setOf("PUT", "MOVE", "MKCOL", "DELETE")
        if (writes && readOnly) return status(403)
        return when (request.method) {
            "PROPFIND" -> if (!file.exists()) status(404) else status(207).setBody(describe(file, request.getHeader("Depth")!!))
            "GET" -> read(file, request.getHeader("Range"))
            "PUT" -> {
                if (honoursConditions && file.exists() && request.getHeader("If-None-Match") == "*") return status(412)
                file.writeBytes(request.body.readByteArray())
                status(201)
            }
            "MOVE" -> {
                val target = file(request.getHeader("Destination")!!.substringAfter("//").substringAfter('/', "").let { "/$it" })
                if (target.exists()) {
                    if (honoursConditions && request.getHeader("Overwrite") == "F") return status(412)
                    target.deleteRecursively()
                }
                status(if (file.renameTo(target)) 201 else 409)
            }
            "MKCOL" -> status(if (file.mkdir()) 201 else 405)
            "DELETE" -> status(if (file.deleteRecursively()) 204 else 404)
            else -> status(501)
        }
    }

    private fun status(code: Int) = MockResponse().setResponseCode(code)

    private fun file(encoded: String) =
        File(root, encoded.split('/').filter { it.isNotEmpty() }.joinToString("/") { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") })

    private fun read(file: File, range: String?): MockResponse {
        if (!file.isFile) return status(404)
        val bytes = file.readBytes()
        val match = range?.let { Regex("bytes=(\\d+)-(\\d*)").matchEntire(it) }
        if (match == null || !honoursRanges) return status(200).setBody(Buffer().write(bytes))
        val from = match.groupValues[1].toInt()
        val to = minOf(match.groupValues[2].toIntOrNull() ?: Int.MAX_VALUE, bytes.size - 1)
        return status(206).setBody(Buffer().write(bytes, from, to - from + 1))
    }

    private fun describe(file: File, depth: String): String {
        val all = listOf(file) + if (depth == "1") file.listFiles().orEmpty().toList() else emptyList()
        return all.joinToString("", """<?xml version="1.0"?><D:multistatus xmlns:D="DAV:">""", "</D:multistatus>") {
            val path = it.relativeTo(root).path.split('/').filter(String::isNotEmpty)
                .joinToString("/") { name -> URLEncoder.encode(name, "UTF-8").replace("+", "%20") }
            val kind = if (it.isDirectory) "<D:collection/>" else ""
            val date = DateTimeFormatter.RFC_1123_DATE_TIME.format(Instant.ofEpochMilli(it.lastModified()).atOffset(ZoneOffset.UTC))
            "<D:response><D:href>/$path${if (it.isDirectory && path.isNotEmpty()) "/" else ""}</D:href><D:propstat><D:prop>" +
                "<D:resourcetype>$kind</D:resourcetype><D:getcontentlength>${it.length()}</D:getcontentlength>" +
                "<D:getlastmodified>$date</D:getlastmodified></D:prop></D:propstat></D:response>"
        }
    }
}
