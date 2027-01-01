package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteAuthKind
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.photos.PhotosGrouping
import com.librestatic.lightforge.feature.photos.PhotosSort
import java.io.File
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Something a restore could not do as the file says. [name] is the server or album; [count] is for totals. */
data class RemoteRestoreNote(val kind: Kind, val name: String = "", val count: Int = 0) {
    enum class Kind {
        Damaged,
        DamagedServer,
        DamagedAlbum,
        UnknownServerType,
        UnknownOption,
        AlbumWithoutServer,
        AlbumOutsideFolder,
        TooManyServers,
        TooManyAlbums,
        NotInBackup,
        ServerAlreadyHere,
        AlbumAlreadyHere,
        IdentityKept,
        ServerNotAdded,
        PasswordNeeded,
        KeyNeeded,
    }
}

/** What a file holds, after leaving out what could not be read. Nothing here has been saved anywhere. */
class RemoteRestorePlan internal constructor(
    internal val servers: List<RemoteProfile>,
    internal val albums: List<RemoteAlbum>,
    internal val general: RemoteServerOverrides,
    internal val overrides: Map<String, RemoteServerOverrides>,
    internal val cacheLimitMb: Int?,
    internal val inPhotos: Boolean?,
    internal val slowWhenHot: Boolean?,
    internal val slowWhenSaving: Boolean?,
    internal val libraryView: RemoteLibraryView?,
    internal val folderView: RemoteFolderView?,
    val notes: List<RemoteRestoreNote>,
)

/** One server of the file, as the person sees it before restoring. */
data class RemoteRestoreServer(
    val id: String,
    val name: String,
    val address: String,
    val username: String,
    val albums: List<String>,
    val alreadyHere: Boolean,
    /** The file lets the app rename, move and delete there. */
    val allowsChanges: Boolean,
    val unprotected: Boolean,
)

data class RemoteRestorePreview(
    val servers: List<RemoteRestoreServer>,
    /** The file lets the app rename, move and delete on every server that does not say otherwise. */
    val allowsChangesEverywhere: Boolean,
    val notes: List<RemoteRestoreNote>,
)

/** What a restore did: servers and albums added, and what it could not do. */
data class RemoteRestoreSummary(val servers: Int, val albums: Int, val notes: List<RemoteRestoreNote>)

/** Which of the permissions in the file the person keeps; [servers] are ids of the file. */
data class RemoteRestoreChoices(val servers: Set<String>, val everywhere: Boolean)

internal class RemoteRestoreMerge(
    val data: RemoteAlbumsData,
    val newServers: List<RemoteProfile>,
    /** The servers of the file as they are on this device: their ids here. */
    val targets: List<RemoteProfile>,
    val addedAlbums: List<RemoteAlbum>,
    val notes: List<RemoteRestoreNote>,
)

/**
 * The servers and albums inside a backup of the settings. Passwords, keys and key files are never written: this only
 * takes what [RemoteProfile] and [RemoteAlbumsData] hold, and nothing of the vault.
 *
 * A file can come from anywhere, so reading it has limits and never throws for one bad entry.
 */
object RemoteServersBackup {
    const val MaxServers = 100
    const val MaxAlbums = 500
    private const val MaxLeftOut = 200
    private const val MaxNameLength = 200
    private const val MaxNotes = 200
    private const val Version = 1

    /** Only its writers and readers of single values are used; it never opens a file. */
    private val codec = RemoteAlbumsStore(File("unused"))

    /** Null when there is nothing to keep. What does not fit in [maxBytes] is left out and counted. */
    fun export(data: RemoteAlbumsData, servers: List<RemoteProfile>, maxBytes: Int = Int.MAX_VALUE): JSONObject? {
        if (servers.isEmpty() && data == RemoteAlbumsData()) return null
        val settings = data.settings.run {
            codec.encode(levels, openPhotos, playVideos, loadAhead, autoLoad, allowChanges, readTypes, showHidden, keepOtherFiles, hideEmptyFolders, connections)
        }
        val root =
            JSONObject()
                .put("version", Version)
                .put("settings", settings)
                .put("thumbnailLimitMb", data.cacheLimitMb)
                .put("inPhotos", data.inPhotos)
                .put("slowWhenHot", data.slowWhenHot)
                .put("slowWhenSaving", data.slowWhenSaving)
                .put("libraryView", JSONObject().put("sort", data.libraryView.sort.name).put("grouping", data.libraryView.grouping.name))
                .put("folderView", JSONObject().put("list", data.folderView.list.name).put("separate", data.folderView.separate))
        var size = root.bytes() + 1_024
        var left = 0
        val kept = JSONArray()
        val overrides = JSONObject()
        val ids = HashSet<String>()
        for (server in servers) {
            val json = encode(server)
            val own =
                data.overrides[server.id]?.run {
                    codec.encode(levels, openPhotos, playVideos, loadAhead, autoLoad, allowChanges, readTypes, showHidden, keepOtherFiles, hideEmptyFolders, connections)
                }
            val more = json.bytes() + (own?.bytes() ?: 0) + 64
            if (kept.length() >= MaxServers || size + more > maxBytes) {
                left++
                continue
            }
            size += more
            kept.put(json)
            own?.let { overrides.put(server.id, it) }
            ids += server.id
        }
        val albums = JSONArray()
        for (album in data.albums) {
            val json = encode(album)
            // Never with fewer folders left out than the person chose: better without the album.
            if (album.connectionId !in ids || albums.length() >= MaxAlbums || album.excluded.size > MaxLeftOut || size + json.bytes() + 1 > maxBytes) {
                left++
                continue
            }
            size += json.bytes() + 1
            albums.put(json)
        }
        root.put("servers", kept).put("albums", albums).put("overrides", overrides)
        if (left > 0) root.put("notSaved", left)
        return root
    }

    private fun JSONObject.bytes() = toString().toByteArray(Charsets.UTF_8).size

    private fun encode(server: RemoteProfile) =
        JSONObject()
            .put("id", server.id)
            .put("name", server.name)
            .put("protocol", server.protocol.name)
            .put("host", server.host)
            .put("port", server.port)
            .put("username", server.username)
            .put("root", server.root)
            .put("share", server.share)
            .put("domain", server.domain)
            .put("signIn", server.authKind.name)
            .put("tls", server.tls)
            .putOpt("identity", server.trustedHostKey)

    private fun encode(album: RemoteAlbum) =
        JSONObject()
            .put("id", album.id)
            .put("server", album.connectionId)
            .put("path", JSONArray(album.path.segments))
            .put("name", album.name)
            .put("leftOut", JSONArray(album.excluded.map { JSONArray(it.segments) }))
            .put("sort", album.sort.name)
            .put("foldersSort", album.foldersSort.name)
            .put("mode", album.mode.name)
            .putOpt("inPhotos", album.inPhotos)
            .putOpt("grouping", album.grouping?.name)

    private class Notes {
        val all = ArrayList<RemoteRestoreNote>()

        fun add(kind: RemoteRestoreNote.Kind, name: String = "", count: Int = 0) {
            val note = RemoteRestoreNote(kind, name, count)
            if (all.size < MaxNotes && note !in all) all += note
        }
    }

    /** Text that may be shown: without characters that change how what is around it looks. */
    private fun shown(value: Any?, longest: Int = MaxNameLength): String? =
        (value as? String)?.takeIf { text ->
            text.isNotBlank() && text.length <= longest &&
                text.none { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }
        }

    fun read(section: JSONObject): RemoteRestorePlan {
        val notes = Notes()
        if (section.optInt("version", 0) < 1) notes.add(RemoteRestoreNote.Kind.Damaged)
        else if (section.optInt("version") > Version) notes.add(RemoteRestoreNote.Kind.UnknownOption)

        fun list(name: String, most: Int, tooMany: RemoteRestoreNote.Kind): List<Any?> {
            val array = section.optJSONArray(name)
            if (array == null) {
                if (section.has(name)) notes.add(RemoteRestoreNote.Kind.Damaged)
                return emptyList()
            }
            if (array.length() > most) notes.add(tooMany, count = array.length() - most)
            return List(minOf(array.length(), most)) { array.opt(it) }
        }

        val servers = LinkedHashMap<String, RemoteProfile>()
        val skipped = HashMap<String, String>()
        list("servers", MaxServers, RemoteRestoreNote.Kind.TooManyServers).forEach { item ->
            val json = item as? JSONObject
            val name = shown(json?.opt("name"), 120)
            val id = shown(json?.opt("id"), 64)
            if (json == null || name == null || id == null || id in servers) {
                notes.add(RemoteRestoreNote.Kind.DamagedServer, name.orEmpty())
                return@forEach
            }
            // Without a word at all the entry is damaged; only a word this version does not have is a newer kind.
            val protocolName = (json.opt("protocol") as? String)?.ifBlank { null }
            val signInName = (json.opt("signIn") as? String)?.ifBlank { null }
            val protocol = RemoteProtocol.entries.firstOrNull { it.name == protocolName }
            val signIn = RemoteAuthKind.entries.firstOrNull { it.name == signInName }
            if (protocol == null || signIn == null) {
                skipped[id] = name
                val damaged = protocolName == null || signInName == null
                notes.add(if (damaged) RemoteRestoreNote.Kind.DamagedServer else RemoteRestoreNote.Kind.UnknownServerType, name)
                return@forEach
            }
            val server =
                runCatching {
                        val port = json.get("port") as Int
                        val tls = json.get("tls") as Boolean
                        val profile =
                            RemoteProfile(
                                // Only to check it: it gets one of this device if it is added.
                                id = UUID.randomUUID().toString(),
                                name = name,
                                protocol = protocol,
                                host = shown(json.opt("host"), 253)!!,
                                port = port,
                                username = shown(json.opt("username"), 256)!!,
                                root = json.get("root") as String,
                                share = json.optString("share"),
                                domain = json.optString("domain"),
                                authKind = signIn,
                                trustedHostKey = (json.opt("identity") as? String)?.ifEmpty { null },
                                tls = tls,
                            )
                        profile.validate()
                        require(profile.share.length <= 255 && profile.share.none { it.isISOControl() })
                        profile.copy(id = id, root = normalized(profile.root))
                    }
                    .getOrNull()
            if (server == null) {
                skipped[id] = name
                notes.add(RemoteRestoreNote.Kind.DamagedServer, name)
            } else servers[id] = server
        }

        val albums = ArrayList<RemoteAlbum>()
        list("albums", MaxAlbums, RemoteRestoreNote.Kind.TooManyAlbums).forEach { item ->
            val json = item as? JSONObject
            val name = shown(json?.opt("name"))
            if (json == null || name == null) {
                notes.add(RemoteRestoreNote.Kind.DamagedAlbum)
                return@forEach
            }
            val server = json.opt("server") as? String
            if (server == null || server !in servers) {
                notes.add(RemoteRestoreNote.Kind.AlbumWithoutServer, name)
                return@forEach
            }
            val path = path(json.opt("path"))
            val leftOut = json.optJSONArray("leftOut") ?: JSONArray()
            val excluded = if (leftOut.length() > MaxLeftOut) null else List(leftOut.length()) { path(leftOut.opt(it)) }
            if (path == null || excluded == null || excluded.any { it == null }) {
                notes.add(RemoteRestoreNote.Kind.DamagedAlbum, name)
                return@forEach
            }
            fun <T : Enum<T>> choice(key: String, choices: List<T>): T? {
                val value = json.opt(key) ?: return null
                return choices.firstOrNull { it.name == value }.also { if (it == null) notes.add(RemoteRestoreNote.Kind.UnknownOption, name) }
            }
            albums +=
                RemoteAlbum(
                    id = shown(json.opt("id"), 64) ?: UUID.randomUUID().toString(),
                    connectionId = server,
                    path = path,
                    name = name,
                    excluded = excluded.filterNotNull().toSet(),
                    sort = choice("sort", RemoteMediaSort.entries) ?: RemoteMediaSort.Newest,
                    foldersSort = choice("foldersSort", RemoteMediaSort.entries) ?: RemoteMediaSort.Name,
                    mode = choice("mode", RemoteAlbumMode.entries) ?: RemoteAlbumMode.Folders,
                    inPhotos = json.opt("inPhotos") as? Boolean,
                    grouping = choice("grouping", PhotosGrouping.entries),
                )
        }

        val saved = section.optJSONObject("overrides")
        val overrides =
            servers.keys.mapNotNull { id ->
                val own = saved?.optJSONObject(id) ?: return@mapNotNull null
                id to options(own, servers.getValue(id).name, notes)
            }.toMap()
        section.optInt("notSaved").takeIf { it > 0 }?.let { notes.add(RemoteRestoreNote.Kind.NotInBackup, count = it) }

        val limit = section.opt("thumbnailLimitMb") as? Int
        if (limit != null && limit !in RemoteAlbumsData.CacheLimitsMb) notes.add(RemoteRestoreNote.Kind.UnknownOption)
        val library = section.optJSONObject("libraryView")
        val folders = section.optJSONObject("folderView")
        return RemoteRestorePlan(
            servers = servers.values.toList(),
            albums = albums,
            general = section.optJSONObject("settings")?.let { options(it, "", notes) } ?: RemoteServerOverrides(),
            overrides = overrides,
            cacheLimitMb = limit?.takeIf { it in RemoteAlbumsData.CacheLimitsMb },
            inPhotos = section.opt("inPhotos") as? Boolean,
            slowWhenHot = section.opt("slowWhenHot") as? Boolean,
            slowWhenSaving = section.opt("slowWhenSaving") as? Boolean,
            libraryView =
                library?.let {
                    RemoteLibraryView(
                        sort = PhotosSort.entries.firstOrNull { sort -> sort.name == it.opt("sort") } ?: PhotosSort.Newest,
                        grouping = PhotosGrouping.entries.firstOrNull { grouping -> grouping.name == it.opt("grouping") } ?: PhotosGrouping.Day,
                    )
                },
            folderView =
                folders?.let {
                    RemoteFolderView(
                        list = RemoteFolderList.entries.firstOrNull { list -> list.name == it.opt("list") } ?: RemoteFolderList.Full,
                        separate = it.opt("separate") == true,
                    )
                },
            notes = notes.all,
        )
    }

    /** One option at a time, so that one that is wrong does not take the others with it. */
    private fun options(json: JSONObject, name: String, notes: Notes): RemoteServerOverrides {
        var result = RemoteServerOverrides()
        for (key in json.keys()) {
            val value = json.opt(key)
            val one = runCatching {
                val alone = codec.overrides(JSONObject().put(key, value), null)
                when (key) {
                    "levels" -> alone.takeIf { value in RemoteAlbumSettings.LevelChoices }?.let { result.copy(levels = it.levels) }
                    "openPhotos" -> result.copy(openPhotos = alone.openPhotos!!)
                    "playVideos" -> result.copy(playVideos = alone.playVideos!!)
                    "loadAhead" -> result.copy(loadAhead = alone.loadAhead!!)
                    "autoLoad" -> result.copy(autoLoad = alone.autoLoad!!)
                    "allowChanges" -> result.copy(allowChanges = value as Boolean)
                    "readTypes" -> result.copy(readTypes = value as Boolean)
                    "showHidden" -> result.copy(showHidden = value as Boolean)
                    "keepOtherFiles" -> result.copy(keepOtherFiles = value as Boolean)
                    "hideEmptyFolders" -> result.copy(hideEmptyFolders = value as Boolean)
                    "connections" -> alone.takeIf { value in RemoteAlbumSettings.ConnectionChoices }?.let { result.copy(connections = it.connections) }
                    else -> null
                }
            }.getOrNull()
            if (one == null) notes.add(RemoteRestoreNote.Kind.UnknownOption, name) else result = one
        }
        return result
    }

    private fun path(value: Any?): RemotePath? {
        val array = value as? JSONArray ?: return null
        if (array.length() > RemotePath.MaxDepth) return null
        val segments = List(array.length()) { array.opt(it) as? String ?: return null }
        if (segments.any { !RemotePath.isSafeName(it) }) return null
        return RemotePath(segments)
    }

    private fun segments(root: String) = root.split('/', '\\').filter { it.isNotEmpty() && it != "." }

    private fun normalized(root: String): String {
        val joined = segments(root).joinToString("/")
        return if (root.startsWith("/") || root.startsWith("\\")) "/$joined" else joined
    }

    /** Two of these are the same server: the same type, address, port and user, and for SMB the same shared folder. */
    private fun same(server: RemoteProfile) =
        listOf(
            server.protocol.name,
            server.host.lowercase(Locale.ROOT),
            server.port.toString(),
            server.username,
            if (server.protocol == RemoteProtocol.SMB) server.share.lowercase(Locale.ROOT) else "",
        )

    fun preview(plan: RemoteRestorePlan, data: RemoteAlbumsData, here: List<RemoteProfile>): RemoteRestorePreview {
        val all = RemoteRestoreChoices(plan.servers.mapTo(HashSet()) { it.id }, everywhere = true)
        val known = here.mapTo(HashSet(), ::same)
        return RemoteRestorePreview(
            servers =
                plan.servers.map { server ->
                    RemoteRestoreServer(
                        id = server.id,
                        name = server.name,
                        address = "${server.protocol.name} ${server.host}:${server.port}",
                        username = server.username,
                        albums = plan.albums.filter { it.connectionId == server.id }.map { it.name },
                        alreadyHere = same(server) in known,
                        allowsChanges = plan.overrides[server.id]?.allowChanges ?: (plan.general.allowChanges == true),
                        unprotected = !server.encrypted,
                    )
                },
            allowsChangesEverywhere = plan.general.allowChanges == true,
            notes = plan.notes + merge(plan, data, here, all).notes,
        )
    }

    /** What [data] and the servers of this device become. It adds; it never removes or replaces what is here. */
    internal fun merge(
        plan: RemoteRestorePlan,
        data: RemoteAlbumsData,
        here: List<RemoteProfile>,
        choices: RemoteRestoreChoices,
        newId: () -> String = { UUID.randomUUID().toString() },
    ): RemoteRestoreMerge {
        val notes = Notes()
        val known = here.associateByTo(LinkedHashMap(), ::same)
        val added = ArrayList<RemoteProfile>()
        val targets = LinkedHashMap<String, RemoteProfile>()
        var total = here.size
        for (server in plan.servers) {
            val there = known[same(server)]
            if (there != null) {
                targets[server.id] = there
                notes.add(RemoteRestoreNote.Kind.ServerAlreadyHere, there.name)
                if (there.trustedHostKey != null && server.trustedHostKey != null && there.trustedHostKey != server.trustedHostKey)
                    notes.add(RemoteRestoreNote.Kind.IdentityKept, there.name)
            } else if (total >= MaxServers) {
                notes.add(RemoteRestoreNote.Kind.ServerNotAdded, server.name)
            } else {
                // Always a new id: a password saved here for an id of the file must never be sent to its address.
                val new = server.copy(id = newId())
                known[same(new)] = new
                targets[server.id] = new
                added += new
                total++
            }
        }

        val albums = ArrayList(data.albums)
        val addedAlbums = ArrayList<RemoteAlbum>()
        for (album in plan.albums) {
            val target = targets[album.connectionId] ?: run {
                notes.add(RemoteRestoreNote.Kind.AlbumWithoutServer, album.name)
                null
            } ?: continue
            val source = plan.servers.first { it.id == album.connectionId }
            val path = rebased(album.path, source.root, target.root)
            if (path == null) {
                notes.add(RemoteRestoreNote.Kind.AlbumOutsideFolder, album.name)
                continue
            }
            if (albums.any { it.connectionId == target.id && it.path == path }) {
                notes.add(RemoteRestoreNote.Kind.AlbumAlreadyHere, album.name)
                continue
            }
            if (albums.size >= MaxAlbums) {
                notes.add(RemoteRestoreNote.Kind.TooManyAlbums, count = 1)
                continue
            }
            val new =
                album.copy(
                    id = album.id.takeIf { id -> albums.none { it.id == id } } ?: newId(),
                    connectionId = target.id,
                    path = path,
                    excluded = album.excluded.mapNotNull { rebased(it, source.root, target.root) }.filterTo(LinkedHashSet()) { path.contains(it) },
                )
            albums += new
            addedAlbums += new
        }

        val general =
            plan.general.applyTo(data.settings).let {
                if (plan.general.allowChanges == true && !choices.everywhere) it.copy(allowChanges = data.settings.allowChanges) else it
            }
        val overrides = LinkedHashMap(data.overrides)
        for (server in plan.servers) {
            val target = targets[server.id] ?: continue
            val file = plan.overrides[server.id] ?: RemoteServerOverrides()
            val own = data.overrides[target.id] ?: RemoteServerOverrides()
            val isNew = target in added
            val granted = (file.allowChanges ?: (plan.general.allowChanges == true)) && server.id in choices.servers
            val allowed = granted || !isNew && data.settingsFor(target.id).allowChanges
            val merged =
                RemoteServerOverrides(
                    levels = own.levels ?: file.levels,
                    openPhotos = own.openPhotos ?: file.openPhotos,
                    playVideos = own.playVideos ?: file.playVideos,
                    loadAhead = own.loadAhead ?: file.loadAhead,
                    autoLoad = own.autoLoad ?: file.autoLoad,
                    allowChanges = allowed.takeIf { it != general.allowChanges },
                    readTypes = own.readTypes ?: file.readTypes,
                    showHidden = own.showHidden ?: file.showHidden,
                    keepOtherFiles = own.keepOtherFiles ?: file.keepOtherFiles,
                    hideEmptyFolders = own.hideEmptyFolders ?: file.hideEmptyFolders,
                    connections = own.connections ?: file.connections,
                )
            if (merged.isEmpty) overrides -= target.id else overrides[target.id] = merged
        }
        return RemoteRestoreMerge(
            data =
                data.copy(
                    albums = albums,
                    settings = general,
                    overrides = overrides,
                    cacheLimitMb = plan.cacheLimitMb ?: data.cacheLimitMb,
                    inPhotos = plan.inPhotos ?: data.inPhotos,
                    slowWhenHot = plan.slowWhenHot ?: data.slowWhenHot,
                    slowWhenSaving = plan.slowWhenSaving ?: data.slowWhenSaving,
                    libraryView = plan.libraryView ?: data.libraryView,
                    folderView = plan.folderView ?: data.folderView,
                ),
            newServers = added,
            targets = targets.values.distinctBy { it.id },
            addedAlbums = addedAlbums,
            notes = notes.all,
        )
    }

    /** [path] below the folder [from], told again as below the folder [to] of the same server; null when outside. */
    private fun rebased(path: RemotePath, from: String, to: String): RemotePath? {
        if (from == to) return path
        if (from.startsWith("/") != to.startsWith("/")) return null
        val whole = segments(from) + path.segments
        val root = segments(to)
        if (whole.size < root.size || whole.subList(0, root.size) != root || whole.size - root.size > RemotePath.MaxDepth) return null
        return RemotePath(whole.drop(root.size))
    }
}
