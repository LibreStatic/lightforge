package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.PortableOrganizationCodec
import com.librestatic.lightforge.core.model.PortableOrganizationScope
import com.librestatic.lightforge.core.model.PortableOrganizationSnapshot
import com.librestatic.lightforge.core.preferences.GalleryBackupCodec
import com.librestatic.lightforge.core.remotestorage.RemoteAuthKind
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.photos.PhotosGrouping
import java.io.File
import java.util.Base64
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteServersBackupTest {
    @get:Rule val folder = TemporaryFolder()

    private val password = "Sup3r-s3cret/password\"42"
    private val passphrase = "correct horse battery staple"
    private val keyContent = "-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXktdjEAAAAAbm9uZQ\n-----END OPENSSH PRIVATE KEY-----"
    private val identity = "SHA256:3q2+7wAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"

    private val nas =
        RemoteProfile(name = "NAS", protocol = RemoteProtocol.SFTP, host = "nas.home", port = 22, username = "ana", root = "/home/ana", trustedHostKey = identity)
    private val keyed =
        RemoteProfile(name = "Keyed", protocol = RemoteProtocol.SFTP, host = "keys.example", username = "ana", root = "", authKind = RemoteAuthKind.PRIVATE_KEY)
    private val share =
        RemoteProfile(name = "Office", protocol = RemoteProtocol.SMB, host = "office", port = 445, username = "ana", root = "scans", share = "docs", domain = "WORK", tls = false)

    private val trip =
        RemoteAlbum(
            connectionId = nas.id,
            path = RemotePath(listOf("photos", "trip ñ")),
            name = "Trip",
            excluded = setOf(RemotePath(listOf("photos", "trip ñ", "raw"))),
            sort = RemoteMediaSort.Name,
            mode = RemoteAlbumMode.AllFiles,
            inPhotos = false,
            grouping = PhotosGrouping.Month,
        )
    private val keyedAlbum = RemoteAlbum(connectionId = keyed.id, path = RemotePath(listOf("dcim")), name = "Camera")

    private val data =
        RemoteAlbumsData(
            albums = listOf(trip, keyedAlbum),
            settings = RemoteAlbumSettings(levels = 3, readTypes = false, showHidden = true, hideEmptyFolders = false, keepOtherFiles = true),
            overrides = mapOf(nas.id to RemoteServerOverrides(allowChanges = true, levels = 1, playVideos = RemoteNetworkUse(true, false))),
            cacheLimitMb = 5_000,
            inPhotos = false,
            folderView = RemoteFolderView(RemoteFolderList.Compact, separate = true),
        )
    private val servers = listOf(nas, keyed, share)

    /** What the app keeps: the same files and objects the export reads, with the secrets in the vault. */
    private fun exported(): JSONObject {
        val file = File(folder.root, "albums.json")
        RemoteAlbumsStore(file).update { data }
        val vault =
            mapOf(
                nas.id to RemoteCredentials.Password(password.toCharArray()),
                keyed.id to RemoteCredentials.PrivateKey(keyContent.toByteArray(), passphrase.toCharArray()),
                share.id to RemoteCredentials.Password(password.toCharArray()),
            )
        assertEquals(3, vault.size)
        return RemoteServersBackup.export(RemoteAlbumsStore(file).data.value, servers)!!
    }

    private fun assertNoSecret(bytes: ByteArray) {
        val text = String(bytes, Charsets.ISO_8859_1)
        for (secret in listOf(password, passphrase, keyContent, "b3BlbnNzaC1rZXktdjEAAAAAbm9uZQ", "OPENSSH")) {
            val raw = String(secret.toByteArray(), Charsets.ISO_8859_1)
            val written = JSONObject.quote(secret).drop(1).dropLast(1)
            val base64 = Base64.getEncoder().encodeToString(secret.toByteArray()).dropLast(4)
            val hex = secret.toByteArray().joinToString("") { "%02x".format(it) }
            for (form in listOf(raw, String(written.toByteArray(), Charsets.ISO_8859_1), base64, hex))
                assertFalse("A secret is in the file: $form", text.contains(form))
        }
        assertTrue("the file holds the servers", text.contains("nas.home"))
    }

    private val settings
        get() = JSONObject("""{"schemaVersion":1,"appearance":{}}""")

    @Test
    fun theSettingsExportHoldsNoPasswordKeyOrPassphrase() {
        val file = GalleryBackupCodec.encode(settings, emptyList(), remoteServers = exported())
        assertNoSecret(file.toString(2).toByteArray())
    }

    /** The complete backup on the phone and the backup to a server both put this inside their archive. */
    @Test
    fun theCompleteBackupHoldsNoPasswordKeyOrPassphrase() {
        val preferences = GalleryBackupCodec.settingsWithServers(settings, exported())
        val snapshot =
            PortableOrganizationSnapshot(
                snapshotId = UUID.randomUUID().toString(),
                originNamespace = UUID.randomUUID().toString(),
                createdAtMillis = 1,
                scope = PortableOrganizationScope(0, 0, 0),
                sources = emptyList(),
                preferencesJsonForReview = preferences,
            )
        assertNoSecret(PortableOrganizationCodec.encode(snapshot))
    }

    @Test
    fun onlyTheseThingsAreWrittenAboutAServer() {
        val allowed = setOf("id", "name", "protocol", "host", "port", "username", "root", "share", "domain", "signIn", "tls", "identity")
        val written = exported().getJSONArray("servers")
        repeat(written.length()) { index -> assertTrue(allowed.containsAll(written.getJSONObject(index).keys().asSequence().toList())) }
    }

    private fun restore(
        section: JSONObject,
        data: RemoteAlbumsData = RemoteAlbumsData(),
        here: List<RemoteProfile> = emptyList(),
        choices: (RemoteRestorePlan) -> RemoteRestoreChoices = { plan -> RemoteRestoreChoices(plan.servers.mapTo(HashSet()) { it.id }, true) },
    ): RemoteRestoreMerge {
        val plan = RemoteServersBackup.read(section)
        val merged = RemoteServersBackup.merge(plan, data, here, choices(plan))
        return RemoteRestoreMerge(merged.data, merged.newServers, merged.targets, merged.addedAlbums, plan.notes + merged.notes)
    }

    private fun RemoteRestoreMerge.kinds() = notes.map { it.kind }

    @Test
    fun whatIsSavedComesBackWhole() {
        val result = restore(JSONObject(exported().toString()))
        assertEquals(emptyList<RemoteRestoreNote>(), result.notes)
        assertEquals(3, result.newServers.size)
        val (newNas, newKeyed, newShare) = result.newServers
        assertNotEquals("a new server gets a new id", nas.id, newNas.id)
        assertEquals(nas.copy(id = newNas.id), newNas)
        assertEquals(keyed.copy(id = newKeyed.id), newKeyed)
        assertEquals(share.copy(id = newShare.id), newShare)
        assertEquals(listOf(trip.copy(connectionId = newNas.id), keyedAlbum.copy(connectionId = newKeyed.id)), result.data.albums)
        assertEquals(data.settings, result.data.settings)
        assertEquals(data.settingsFor(nas.id), result.data.settingsFor(newNas.id))
        assertEquals(5_000, result.data.cacheLimitMb)
        assertFalse(result.data.inPhotos)
        assertEquals(data.folderView, result.data.folderView)
    }

    @Test
    fun thePermissionToChangeFilesIsShownAndCanBeLeftOut() {
        val section = exported()
        val plan = RemoteServersBackup.read(section)
        val preview = RemoteServersBackup.preview(plan, RemoteAlbumsData(), emptyList())
        assertEquals(listOf(true, false, false), preview.servers.map { it.allowsChanges })
        assertEquals(listOf(false, false, true), preview.servers.map { it.unprotected })
        assertEquals(listOf("Trip"), preview.servers.first().albums)
        assertFalse(preview.allowsChangesEverywhere)
        val without = restore(section, choices = { RemoteRestoreChoices(emptySet(), false) })
        without.newServers.forEach { assertFalse(without.data.settingsFor(it.id).allowChanges) }

        val everywhere = data.copy(settings = data.settings.copy(allowChanges = true), overrides = emptyMap())
        val generalSection = RemoteServersBackup.export(everywhere, servers)!!
        val refused = restore(generalSection, choices = { RemoteRestoreChoices(emptySet(), false) })
        assertFalse(refused.data.settings.allowChanges)
        refused.newServers.forEach { assertFalse(refused.data.settingsFor(it.id).allowChanges) }
        val kept = restore(generalSection)
        assertTrue(kept.data.settings.allowChanges)
        kept.newServers.forEach { assertTrue(kept.data.settingsFor(it.id).allowChanges) }
        // Allowed on the servers of the file, but not on the ones nobody listed.
        val some = restore(generalSection, choices = { plan2 -> RemoteRestoreChoices(plan2.servers.mapTo(HashSet()) { it.id }, false) })
        assertFalse(some.data.settings.allowChanges)
        some.newServers.forEach { assertTrue(some.data.settingsFor(it.id).allowChanges) }
    }

    @Test
    fun aServerAlreadyHereIsMergedAndKeepsItsOwnThings() {
        val here = nas.copy(id = UUID.randomUUID().toString(), name = "My NAS", host = "NAS.home", root = "/home", trustedHostKey = identity.replace("3q2", "abc"))
        val existing = RemoteAlbum(connectionId = here.id, path = RemotePath(listOf("ana", "photos", "trip ñ")), name = "Mine")
        val before = RemoteAlbumsData(albums = listOf(existing), overrides = mapOf(here.id to RemoteServerOverrides(levels = 4)))
        val result = restore(exported(), before, listOf(here))
        assertEquals(2, result.newServers.size)
        assertEquals("same folder, seen from the root here", listOf("Mine", "Camera"), result.data.albums.map { it.name })
        assertTrue(RemoteRestoreNote(RemoteRestoreNote.Kind.ServerAlreadyHere, "My NAS") in result.notes)
        assertTrue(RemoteRestoreNote(RemoteRestoreNote.Kind.AlbumAlreadyHere, "Trip") in result.notes)
        assertTrue(RemoteRestoreNote(RemoteRestoreNote.Kind.IdentityKept, "My NAS") in result.notes)
        assertEquals(4, result.data.settingsFor(here.id).levels)
        assertFalse(result.data.settingsFor(here.id).playVideos.mobile)
        // Twice the same file adds nothing.
        val again = restore(exported(), result.data, listOf(here) + result.newServers)
        assertTrue(again.newServers.isEmpty())
        assertEquals(result.data.albums, again.data.albums)
    }

    @Test
    fun anAlbumOutsideTheFolderOfTheServerHereIsLeftOutWithANote() {
        val here = nas.copy(id = UUID.randomUUID().toString(), root = "/srv/other")
        val result = restore(exported(), here = listOf(here))
        assertTrue(RemoteRestoreNote(RemoteRestoreNote.Kind.AlbumOutsideFolder, "Trip") in result.notes)
        assertEquals(listOf("Camera"), result.data.albums.map { it.name })
    }

    private fun server(id: String, more: JSONObject.() -> Unit = {}) =
        JSONObject().put("id", id).put("name", "Server $id").put("protocol", "SFTP").put("host", "h$id").put("port", 22)
            .put("username", "u").put("root", "/").put("signIn", "PASSWORD").put("tls", true).apply(more)

    private fun album(server: String, name: String, vararg path: String, more: JSONObject.() -> Unit = {}) =
        JSONObject().put("id", name).put("server", server).put("name", name).put("path", JSONArray(path.toList())).apply(more)

    @Test
    fun theThumbnailChoicesComeBackAndACopyWithoutThemChangesNothing() {
        val chosen = data.copy(
            settings = data.settings.copy(connections = 6), slowWhenHot = false, slowWhenSaving = false,
            overrides = mapOf(nas.id to RemoteServerOverrides(connections = 0)),
        )
        val saved = RemoteServersBackup.export(chosen, servers)!!
        val result = restore(JSONObject(saved.toString()))
        assertEquals(emptyList<RemoteRestoreNote>(), result.notes)
        assertEquals(6, result.data.settings.connections)
        assertEquals(0, result.data.settingsFor(result.newServers.first().id).connections)
        assertFalse(result.data.slowWhenHot)
        assertFalse(result.data.slowWhenSaving)

        val old = JSONObject(saved.toString()).apply {
            remove("slowWhenHot")
            remove("slowWhenSaving")
            getJSONObject("settings").remove("connections")
            remove("overrides")
        }
        val here = RemoteAlbumsData(settings = RemoteAlbumSettings(connections = 3), slowWhenHot = false)
        val kept = restore(old, data = here)
        assertEquals(3, kept.data.settings.connections)
        assertFalse(kept.data.slowWhenHot)
        assertTrue(kept.data.slowWhenSaving)
        val file = File(folder.root, "choices.json")
        RemoteAlbumsStore(file).update { chosen }
        assertEquals(chosen.settings, RemoteAlbumsStore(file).data.value.settings)
        assertEquals(chosen.overrides, RemoteAlbumsStore(file).data.value.overrides)
        assertEquals(false to false, RemoteAlbumsStore(file).data.value.run { slowWhenHot to slowWhenSaving })
    }

    private fun file(servers: List<Any>, albums: List<Any>, more: JSONObject.() -> Unit = {}) =
        JSONObject().put("version", 1).put("servers", JSONArray(servers)).put("albums", JSONArray(albums)).apply(more)

    @Test
    fun oneBadEntryGetsANoteAndTheRestGoesOn() {
        val section =
            file(
                listOf(
                    server("ok"),
                    server("newer") { put("protocol", "NFS") },
                    server("broken") { put("port", "lots") },
                    JSONObject.NULL,
                ),
                listOf(
                    album("ok", "Good", "a") { put("sort", "ByMagic") },
                    album("newer", "Orphan", "a"),
                    album("ok", "Up", "a", "..", "b"),
                    album("ok", "Slash", "a/b"),
                    "text",
                ),
            ) {
                put("settings", JSONObject().put("levels", 2).put("teleport", true).put("showHidden", "yes"))
                put("notSaved", 3)
            }
        val result = restore(section)
        assertEquals(listOf("Good"), result.data.albums.map { it.name })
        assertEquals(1, result.newServers.size)
        assertEquals(RemoteMediaSort.Newest, result.data.albums.single().sort)
        assertEquals(2, result.data.settings.levels)
        assertFalse(result.data.settings.showHidden)
        val kinds = result.kinds()
        assertTrue(RemoteRestoreNote(RemoteRestoreNote.Kind.UnknownServerType, "Server newer") in result.notes)
        assertTrue(RemoteRestoreNote(RemoteRestoreNote.Kind.DamagedServer, "Server broken") in result.notes)
        assertTrue(RemoteRestoreNote(RemoteRestoreNote.Kind.AlbumWithoutServer, "Orphan") in result.notes)
        assertTrue(RemoteRestoreNote(RemoteRestoreNote.Kind.DamagedAlbum, "Up") in result.notes)
        assertTrue(RemoteRestoreNote(RemoteRestoreNote.Kind.DamagedAlbum, "Slash") in result.notes)
        assertTrue(RemoteRestoreNote(RemoteRestoreNote.Kind.UnknownOption, "Good") in result.notes)
        assertTrue(RemoteRestoreNote(RemoteRestoreNote.Kind.UnknownOption) in result.notes)
        assertTrue(RemoteRestoreNote(RemoteRestoreNote.Kind.NotInBackup, count = 3) in result.notes)
        assertTrue(RemoteRestoreNote.Kind.DamagedServer in kinds)
    }

    @Test
    fun anEntryWithoutAProtocolIsDamagedAndNotAKindTheAppDoesNotKnow() {
        val result =
            restore(
                file(
                    listOf(
                        server("none") { remove("protocol") },
                        server("number") { put("protocol", 7) },
                        server("unsigned") { remove("signIn") },
                        server("newer") { put("protocol", "NFS") },
                    ),
                    emptyList(),
                ),
            )

        assertEquals(
            listOf("Server none", "Server number", "Server unsigned").map { RemoteRestoreNote(RemoteRestoreNote.Kind.DamagedServer, it) } +
                RemoteRestoreNote(RemoteRestoreNote.Kind.UnknownServerType, "Server newer"),
            result.notes.filter { it.kind == RemoteRestoreNote.Kind.DamagedServer || it.kind == RemoteRestoreNote.Kind.UnknownServerType },
        )
    }

    @Test
    fun anAlbumStopsAskingForThePasswordAsSoonAsItIsSaved() {
        val checks = RemoteAlbumChecks(File(folder.root, "marks.json"))
        val albums = listOf("mine", "other").map { RemoteAlbum(id = it, connectionId = it, path = RemotePath(listOf(it)), name = it) }
        checks.add(albums.map { it.id })
        checks.run(albums, connected = false, hasSecret = { false }) { }

        checks.secretSaved(setOf("mine"))

        assertEquals(RemoteAlbumCheck.Pending, checks.all.value["mine"])
        assertEquals(RemoteAlbumCheck.PasswordNeeded, checks.all.value["other"])
    }

    @Test
    fun aHostileFileStaysWithinItsLimits() {
        val bad =
            listOf(
                server("control") { put("name", "a\u0007b") },
                server("bidi") { put("name", "a\u202eb") },
                server("host") { put("host", "evil.example/@nas") },
                server("root") { put("root", "/a/../../etc") },
                server("long") { put("name", "x".repeat(100_000)) },
                server("key") { put("identity", "whatever") },
                server("number") { put("username", 7) },
            )
        val many = List(5_000) { server("s$it") }
        val albums =
            listOf(
                album("s1", "Deep", *Array(200) { "d" }),
                album("s1", "New\nline", "a"),
                album("s1", "Many", "a") { put("leftOut", JSONArray(List(10_000) { JSONArray(listOf("a", "$it")) })) },
            ) + List(5_000) { album("s2", "a$it", "p$it") }
        val result = restore(file(bad + many, albums))
        assertEquals(RemoteServersBackup.MaxServers - bad.size, result.newServers.size)
        assertTrue(result.data.albums.size <= RemoteServersBackup.MaxAlbums)
        assertTrue(result.data.albums.none { it.name == "Deep" || it.name == "Many" })
        assertTrue(result.notes.size <= 201)
        assertTrue(RemoteRestoreNote.Kind.TooManyServers in result.kinds())
        assertTrue(RemoteRestoreNote.Kind.TooManyAlbums in result.kinds())
        // Nothing at all that can be read is still not a crash.
        listOf("""{}""", """{"version":1,"servers":5,"albums":{},"overrides":[],"settings":3}""").forEach {
            assertTrue(restore(JSONObject(it)).data.albums.isEmpty())
        }
    }

    @Test
    fun aDeeplyNestedFileIsRefusedBeforeItIsRead() {
        val nested = "{\"a\":".repeat(100_000) + "1" + "}".repeat(100_000)
        assertTrue(runCatching { GalleryBackupCodec.parse(nested) }.isFailure)
        assertEquals("[{[", GalleryBackupCodec.parse("""{"a":"[{[","b":[[1]]}""").getString("a"))
    }

    @Test
    fun aFileMadeBeforeHoldsNoServers() {
        val old = GalleryBackupCodec.encode(settings, emptyList())
        assertNull(GalleryBackupCodec.decode(old).remoteServers)
        val new = GalleryBackupCodec.encode(settings, emptyList(), remoteServers = exported())
        // The version stays: version 252 reads it and skips what it does not know.
        assertEquals(1, new.getInt("schemaVersion"))
        assertEquals(1, GalleryBackupCodec.decode(new).settings.getInt("schemaVersion"))
    }

    @Test
    fun whatDoesNotFitIsLeftOutWholeAndCounted() {
        val whole = exported().toString().toByteArray().size
        val tight = RemoteServersBackup.export(data, servers, maxBytes = whole + 700)!!
        assertTrue(tight.toString().toByteArray().size <= whole + 700)
        val albums = tight.getJSONArray("albums")
        assertEquals(data.albums.size, albums.length() + (if (tight.has("notSaved")) tight.getInt("notSaved") else 0))
        val none = RemoteServersBackup.export(data, servers, maxBytes = 2_000)!!
        assertTrue(none.getInt("notSaved") > 0)
        assertNull(RemoteServersBackup.export(RemoteAlbumsData(), emptyList()))
    }

    @Test
    fun restoredAlbumsAreLookedAtWhenTheServerCanBeReached() {
        val file = File(folder.root, "checks.json")
        val checks = RemoteAlbumChecks(file)
        val albums = listOf("ok", "gone", "denied", "silent", "locked").map { RemoteAlbum(id = it, connectionId = it, path = RemotePath(listOf(it)), name = it) }
        checks.add(albums.map { it.id } + "removed")
        fun run(connected: Boolean) =
            checks.run(albums, connected, hasSecret = { it != "locked" }) { album ->
                when (album.id) {
                    "gone" -> throw RemoteStorageException(RemoteFailure.NOT_FOUND)
                    "denied" -> throw RemoteStorageException(RemoteFailure.PERMISSION)
                    "silent" -> throw RemoteStorageException(RemoteFailure.CONNECTION)
                }
            }
        // Without a connection nothing is claimed about the folders.
        run(connected = false)
        assertEquals(RemoteAlbumCheck.PasswordNeeded, checks.all.value["locked"])
        assertEquals(RemoteAlbumCheck.Pending, checks.all.value["gone"])
        assertFalse("removed" in checks.all.value)
        run(connected = true)
        val found = RemoteAlbumChecks(file).all.value
        assertEquals(
            mapOf(
                "gone" to RemoteAlbumCheck.FolderMissing,
                "denied" to RemoteAlbumCheck.NoAccess,
                "silent" to RemoteAlbumCheck.NoAnswer,
                "locked" to RemoteAlbumCheck.PasswordNeeded,
            ),
            found,
        )
    }
}
