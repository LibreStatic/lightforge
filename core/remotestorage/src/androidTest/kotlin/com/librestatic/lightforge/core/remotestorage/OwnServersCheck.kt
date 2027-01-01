package com.librestatic.lightforge.core.remotestorage

import android.util.Base64
import com.librestatic.lightforge.core.remotestorage.browse.OwnStorageBrowserFactory
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import java.security.MessageDigest
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * The same copy, read and refusal to replace on every server of a base64 JSON list with name, protocol, port, share,
 * tls, and either password or key (base64) with passphrase. "fails" is what has to be said instead, for a wrong
 * password or a server that cannot be used. It needs nothing from the test libraries, so [main] can also run it on a
 * phone with app_process, without installing anything.
 */
internal object OwnServersCheck {
    /** Longer than the time a request may take: reading a large video before sending it takes this long. */
    private const val Pause = 16_000L

    @JvmStatic
    fun main(args: Array<String>) {
        val problems = run(args[0], ::println)
        println("PROBLEMS ${problems.size}")
        System.exit(if (problems.isEmpty()) 0 else 1)
    }

    fun run(servers: String, log: (String) -> Unit): List<String> {
        val list = JSONArray(String(Base64.decode(servers, Base64.DEFAULT)))
        val problems = mutableListOf<String>()
        for (index in 0 until list.length()) {
            val server = Server(list.getJSONObject(index))
            val started = System.currentTimeMillis()
            val result =
                try {
                    check(server)
                    null
                } catch (error: RemoteStorageException) {
                    error.failure.name + error.refusal?.let { "/$it" }.orEmpty()
                } catch (error: Throwable) {
                    val cause = generateSequence(error.cause) { it.cause }.lastOrNull()
                    "${error.javaClass.simpleName} ${error.message}" + cause?.let { " <- $it" }.orEmpty()
                }
            val fine = result == server.expected
            log("${server.name}: ${result ?: "OK"}${if (fine) "" else " UNEXPECTED"} (${System.currentTimeMillis() - started} ms)")
            if (!fine) problems += "${server.name}: $result"
        }
        return problems
    }

    private class Server(json: JSONObject) {
        val name: String = json.getString("name")
        val expected: String? = json.optString("fails").ifEmpty { null }
        private val key = json.optString("key").ifEmpty { null }
        private val secret = json.optString("password")
        private val passphrase = json.optString("passphrase")
        var profile =
            RemoteProfile(
                name = name,
                protocol = RemoteProtocol.valueOf(json.getString("protocol")),
                host = json.optString("host", "10.0.2.2"),
                port = json.getInt("port"),
                username = json.optString("username", "ana"),
                root = json.optString("root", "/"),
                share = json.optString("share"),
                tls = json.optBoolean("tls", true),
                authKind = if (key == null) RemoteAuthKind.PASSWORD else RemoteAuthKind.PRIVATE_KEY,
            )

        fun credentials() =
            if (key == null) RemoteCredentials.Password(secret.toCharArray())
            else RemoteCredentials.PrivateKey(Base64.decode(key, Base64.DEFAULT), passphrase.toCharArray())

        /** Confirms the identity the server shows, as the person does on the screen. */
        fun trust() {
            try {
                OwnStorageBrowserFactory().connect(profile, credentials(), RemoteCancellation()).close()
            } catch (error: RemoteStorageException) {
                if (error.failure != RemoteFailure.IDENTITY_REQUIRED) throw error
                // A code that is not the one of this server has to stop everything, before the password.
                expect("another code", RemoteFailure.IDENTITY_CHANGED, failure {
                    val other = profile.copy(trustedHostKey = "SHA256:" + "A".repeat(43))
                    OwnStorageBrowserFactory().connect(other, credentials(), RemoteCancellation()).close()
                })
                profile = profile.copy(trustedHostKey = error.observedHostKey)
            }
        }
    }

    private fun expect(what: String, expected: Any?, found: Any?) {
        if (expected != found) throw AssertionError("$what: $found, not $expected")
    }

    private fun sameBytes(what: String, expected: ByteArray, found: ByteArray) {
        if (!expected.contentEquals(found)) throw AssertionError("$what: ${found.size} bytes that are not the ${expected.size} sent")
    }

    private fun digest(bytes: ByteArray) =
        RemoteDigest(
            bytes.size.toLong(),
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) },
        )

    private fun failure(block: () -> Unit): RemoteFailure =
        try {
            block()
            throw AssertionError("It did not fail")
        } catch (error: RemoteStorageException) {
            error.failure
        }

    private fun check(server: Server) {
        server.trust()
        val id = UUID.randomUUID().toString().take(8)
        val folder = "prueba $id"
        val name = "Foto de mamá $id (1).jpg"
        val photo = ByteArray(3_000_000) { (it * 31 + it / 977).toByte() }
        OwnStorageConnectionFactory().connect(server.profile, server.credentials(), RemoteCancellation()).use { connection ->
            expect("no-replace", true, connection.capabilities.atomicPublish)
            expect("encrypted", server.profile.encrypted, connection.capabilities.encrypted)
            expect("leftovers", emptyList<String>(), connection.residualNames)
            (connection as RemoteManagedConnection).directory(listOf(folder), create = true).use { inside ->
                inside.createExclusive(".a.partial").use { out -> for (at in photo.indices step 65_536) out.write(photo, at, minOf(65_536, photo.size - at)) }
                inside.publishNoReplace(".a.partial", name, digest(photo))
                expect("staging gone", null, inside.stat(".a.partial"))
                inside.createExclusive(".b.partial").use { it.write(byteArrayOf(1, 2, 3)) }
                expect("replaced", RemoteFailure.ALREADY_EXISTS, failure { inside.publishNoReplace(".b.partial", name, digest(byteArrayOf(1, 2, 3))) })
                // One after another and with nothing read in between, as a backup of many small files.
                if (server.profile.protocol == RemoteProtocol.SMB) Thread.sleep(Pause)
                val many = (1..12).map { ".c$it.partial" to ByteArray(200 * it) { at -> (at * it).toByte() } }
                for ((small, bytes) in many) inside.createExclusive(small).use { it.write(bytes) }
                for ((small, bytes) in many) sameBytes(small, bytes, inside.openRead(small).use { it.readBytes() })
                sameBytes("bytes", photo, inside.openRead(name).use { it.readBytes() })
                sameBytes("part", photo.copyOfRange(2_000_000, photo.size), inside.openRead(name, 2_000_000).use { it.readBytes() })
            }
        }
        // What the restore and the server's days use.
        OwnStorageBrowserFactory().connect(server.profile, server.credentials(), RemoteCancellation()).use { browser ->
            val path = RemotePath.parse(server.profile.root).child(folder)
            val names = browser.list(path).items.map { it.name }
            expect("listed in $names", true, name in names)
            expect("leftovers in $names", false, names.any { it.startsWith(".lightforge") })
            if (server.profile.protocol == RemoteProtocol.SMB) {
                Thread.sleep(Pause)
                expect("still connected", true, browser.connected)
            }
            expect("size", photo.size.toLong(), browser.stat(path.child(name))!!.size)
            browser.open(path.child(name)).use { file ->
                val part = ByteArray(5000)
                expect("read", 5000, file.read(2_500_000, part, 0, 5000))
                sameBytes("middle", photo.copyOfRange(2_500_000, 2_505_000), part)
            }
            browser.list(path).items.forEach { browser.delete(path.child(it.name), directory = false) }
            // Not every server lists a name that begins with a dot.
            for (hidden in listOf(".b.partial") + (1..12).map { ".c$it.partial" })
                if (browser.stat(path.child(hidden)) != null) browser.delete(path.child(hidden), directory = false)
            browser.delete(path, directory = true)
        }
    }
}
