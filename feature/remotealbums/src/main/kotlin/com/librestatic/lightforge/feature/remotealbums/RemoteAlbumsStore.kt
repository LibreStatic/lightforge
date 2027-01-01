package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import com.librestatic.lightforge.feature.photos.PhotosGrouping
import com.librestatic.lightforge.feature.photos.PhotosSort
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Added albums and their settings. Passwords are never here; they stay in the encrypted vault. */
class RemoteAlbumsStore(private val file: File) {
    private val state by lazy { MutableStateFlow(read()) }

    /** The first read touches the disk: ask for it off the main thread. */
    val data: StateFlow<RemoteAlbumsData>
        get() = state.asStateFlow()

    @Synchronized
    fun update(change: (RemoteAlbumsData) -> RemoteAlbumsData) {
        val next = change(state.value)
        if (next == state.value) return
        write(next)
        state.value = next
    }

    /**
     * Gives the connections that were kept here to [save]. Each one leaves this file only once it is there, so
     * a failure loses none: what is left still works from here and is tried again at the next start.
     */
    fun moveConnections(save: (RemoteProfile) -> Unit) {
        for (connection in state.value.ownConnections) {
            try {
                save(connection)
                update { it.copy(ownConnections = it.ownConnections - connection) }
            } catch (_: Exception) {
                continue
            }
        }
    }

    private fun read(): RemoteAlbumsData {
        if (!file.isFile) return RemoteAlbumsData()
        return try {
            decode(JSONObject(file.readText()))
        } catch (_: Exception) {
            // Keeps what could not be read instead of saving over it.
            file.renameTo(File(file.parentFile, file.name + ".unreadable"))
            RemoteAlbumsData()
        }
    }

    private fun write(data: RemoteAlbumsData) {
        file.parentFile?.mkdirs()
        val next = File(file.parentFile, file.name + ".new")
        FileOutputStream(next).use {
            it.write(encode(data).toString().toByteArray())
            it.fd.sync()
        }
        if (!next.renameTo(file)) throw IOException("Could not save the albums")
    }

    private fun encode(data: RemoteAlbumsData) =
        JSONObject()
            .put("version", 1)
            .put(
                "albums",
                JSONArray(
                    data.albums.map {
                        JSONObject()
                            .put("id", it.id)
                            .put("connection", it.connectionId)
                            .put("path", JSONArray(it.path.segments))
                            .put("name", it.name)
                            .put("sort", it.sort.name)
                            .put("foldersSort", it.foldersSort.name)
                            .put("mode", it.mode.name)
                            .putOpt("inPhotos", it.inPhotos)
                            .putOpt("grouping", it.grouping?.name)
                            .put("excluded", JSONArray(it.excluded.map { path -> JSONArray(path.segments) }))
                    }
                ),
            )
            .put(
                "settings",
                data.settings.run { encode(levels, openPhotos, playVideos, loadAhead, autoLoad, allowChanges, readTypes, showHidden, keepOtherFiles, hideEmptyFolders, connections) },
            )
            .put(
                "overrides",
                JSONObject().also { all ->
                    data.overrides.forEach { (id, it) ->
                        all.put(id, it.run { encode(levels, openPhotos, playVideos, loadAhead, autoLoad, allowChanges, readTypes, showHidden, keepOtherFiles, hideEmptyFolders, connections) })
                    }
                },
            )
            // The number stays one that earlier versions understand.
            .put("thumbnailLimitMb", if (data.cacheLimitMb == RemoteAlbumsData.NoLimitMb) RemoteAlbumsData.CacheLimitsMb.max() else data.cacheLimitMb)
            .put("noLimit", data.cacheLimitMb == RemoteAlbumsData.NoLimitMb)
            .put(LimitMark, true)
            .put(
                "libraryView",
                JSONObject().put("sort", data.libraryView.sort.name).put("grouping", data.libraryView.grouping.name),
            )
            .put(
                "folderView",
                JSONObject().put("list", data.folderView.list.name).put("separate", data.folderView.separate)
                    .put("asList", bits(data.folderView.last))
                    .put("asListAt", JSONObject().apply { data.folderView.places.forEach { (place, choice) -> put(place, bits(choice)) } }),
            )
            .put("inPhotos", data.inPhotos)
            .put("slowWhenHot", data.slowWhenHot)
            .put("slowWhenSaving", data.slowWhenSaving)
            .put("connections", JSONArray(data.ownConnections.map(::encode)))

    internal fun encode(
        levels: Int?,
        openPhotos: RemoteNetworkUse?,
        playVideos: RemoteNetworkUse?,
        loadAhead: RemoteNetworkUse?,
        autoLoad: RemoteAutoLoads?,
        allowChanges: Boolean?,
        readTypes: Boolean?,
        showHidden: Boolean?,
        keepOtherFiles: Boolean?,
        hideEmptyFolders: Boolean?,
        connections: Int?,
    ) =
        JSONObject()
            .putOpt("levels", levels)
            .putOpt("openPhotos", openPhotos?.let(::encode))
            .putOpt("playVideos", playVideos?.let(::encode))
            .putOpt("loadAhead", loadAhead?.let(::encode))
            .putOpt("autoLoad", autoLoad?.let(::encode))
            .putOpt("allowChanges", allowChanges)
            .putOpt("readTypes", readTypes)
            .putOpt("showHidden", showHidden)
            .putOpt("keepOtherFiles", keepOtherFiles)
            .putOpt("hideEmptyFolders", hideEmptyFolders)
            .putOpt("connections", connections)

    private fun encode(use: RemoteNetworkUse) = JSONObject().put("wifi", use.wifi).put("mobile", use.mobile).put("roaming", use.roaming)

    private fun encode(loads: RemoteAutoLoads) =
        JSONObject().put("wifi", encode(loads.wifi)).put("mobile", encode(loads.mobile)).put("roaming", encode(loads.roaming))

    private fun encode(load: RemoteAutoLoad) =
        JSONObject().put("photos", load.photos).put("small", load.small).put("videos", load.videos).put("maxMb", load.maxMb)

    private fun encode(profile: RemoteProfile) =
        JSONObject()
            .put("id", profile.id)
            .put("name", profile.name)
            .put("protocol", profile.protocol.name)
            .put("host", profile.host)
            .put("port", profile.port)
            .put("username", profile.username)
            .put("root", profile.root)
            .put("tls", profile.tls)
            .putOpt("trusted", profile.trustedHostKey)

    private fun decode(json: JSONObject): RemoteAlbumsData {
        val defaults = RemoteAlbumsData()
        val general = json.optJSONObject("settings")?.let { overrides(it, null) } ?: RemoteServerOverrides()
        val settings = general.applyTo(defaults.settings)
        val overrides = json.optJSONObject("overrides")
        return RemoteAlbumsData(
            albums =
                json.getJSONArray("albums").objects().map {
                    // Albums saved before folders could be left out have no "excluded".
                    val excluded = it.optJSONArray("excluded") ?: JSONArray()
                    RemoteAlbum(
                        id = it.getString("id"),
                        connectionId = it.getString("connection"),
                        path = path(it.getJSONArray("path")),
                        name = it.getString("name"),
                        excluded = List(excluded.length()) { index -> path(excluded.getJSONArray(index)) }.toSet(),
                        sort = sort(it, "sort") ?: RemoteMediaSort.Newest,
                        foldersSort = sort(it, "foldersSort") ?: RemoteMediaSort.Name,
                        mode = RemoteAlbumMode.entries.firstOrNull { mode -> mode.name == it.optString("mode") } ?: RemoteAlbumMode.Folders,
                        inPhotos = if (it.has("inPhotos")) it.getBoolean("inPhotos") else null,
                        grouping = PhotosGrouping.entries.firstOrNull { grouping -> grouping.name == it.optString("grouping") },
                    )
                },
            settings = settings,
            overrides =
                overrides?.keys()?.asSequence()?.associateWith { overrides(overrides.getJSONObject(it), settings) }.orEmpty(),
            cacheLimitMb =
                if (json.optBoolean("noLimit")) RemoteAlbumsData.NoLimitMb
                else
                    json.optInt("thumbnailLimitMb", defaults.cacheLimitMb)
                        // Files written before the default grew held it whether or not anybody chose it.
                        .let { if (it == OldDefaultLimitMb && !json.optBoolean(LimitMark)) defaults.cacheLimitMb else it }
                        .coerceIn(50, RemoteAlbumsData.CacheLimitsMb.max()),
            libraryView =
                json.optJSONObject("libraryView").let { view ->
                    RemoteLibraryView(
                        sort = PhotosSort.entries.firstOrNull { it.name == view?.optString("sort") } ?: PhotosSort.Newest,
                        grouping =
                            PhotosGrouping.entries.firstOrNull { it.name == view?.optString("grouping") } ?: PhotosGrouping.Day,
                    )
                },
            folderView =
                json.optJSONObject("folderView").let { view ->
                    RemoteFolderView(
                        list = RemoteFolderList.entries.firstOrNull { it.name == view?.optString("list") } ?: RemoteFolderList.Full,
                        // Up to version 250 "explore" was saved here, also by who never chose anything: it is not read.
                        separate = view?.optBoolean("separate") == true,
                        last = listChoice(view?.optInt("asList") ?: 0),
                        places =
                            view?.optJSONObject("asListAt")?.let { at -> at.keys().asSequence().associateWith { listChoice(at.optInt(it)) } }.orEmpty(),
                    )
                },
            inPhotos = json.optBoolean("inPhotos", defaults.inPhotos),
            slowWhenHot = json.optBoolean("slowWhenHot", defaults.slowWhenHot),
            slowWhenSaving = json.optBoolean("slowWhenSaving", defaults.slowWhenSaving),
            ownConnections =
                json.optJSONArray("connections")?.objects().orEmpty().map {
                    RemoteProfile(
                            id = it.getString("id"),
                            name = it.getString("name"),
                            protocol = RemoteProtocol.valueOf(it.getString("protocol")),
                            host = it.getString("host"),
                            port = it.getInt("port"),
                            username = it.getString("username"),
                            root = it.getString("root"),
                            trustedHostKey = it.optString("trusted").ifEmpty { null },
                            tls = it.getBoolean("tls"),
                        )
                        .also(RemoteProfile::validate)
                },
        )
    }

    /** [general] for what one server does differently from it; null for the general settings themselves. */
    internal fun overrides(json: JSONObject, general: RemoteAlbumSettings?): RemoteServerOverrides {
        val openPhotos = json.optJSONObject("openPhotos")?.let(::networkUse)
        val playVideos = json.optJSONObject("playVideos")?.let(::networkUse)
        val saved = json.optJSONObject("autoLoad")
        return RemoteServerOverrides(
            levels = if (json.has("levels")) json.getInt("levels").coerceIn(RemoteAlbumSettings.NoLevelLimit, 5) else null,
            openPhotos = openPhotos,
            playVideos = playVideos,
            loadAhead = json.optJSONObject("loadAhead")?.let(::networkUse),
            autoLoad =
                when {
                    saved != null -> autoLoads(saved)
                    openPhotos == null && playVideos == null -> null
                    // Saved before anything came by itself.
                    else -> {
                        val usual = general ?: RemoteAlbumSettings()
                        RemoteAutoLoads.after(openPhotos ?: usual.openPhotos, playVideos ?: usual.playVideos)
                    }
                },
            allowChanges = if (json.has("allowChanges")) json.getBoolean("allowChanges") else null,
            readTypes = if (json.has("readTypes")) json.getBoolean("readTypes") else null,
            showHidden = if (json.has("showHidden")) json.getBoolean("showHidden") else null,
            keepOtherFiles = if (json.has("keepOtherFiles")) json.getBoolean("keepOtherFiles") else null,
            hideEmptyFolders = if (json.has("hideEmptyFolders")) json.getBoolean("hideEmptyFolders") else null,
            connections = if (json.has("connections")) json.getInt("connections").coerceIn(RemoteAlbumSettings.ConnectionChoices) else null,
        )
    }

    private fun networkUse(json: JSONObject): RemoteNetworkUse {
        val mobile = json.getBoolean("mobile")
        return RemoteNetworkUse(json.getBoolean("wifi"), mobile, json.optBoolean("roaming", mobile))
    }

    private fun autoLoads(json: JSONObject): RemoteAutoLoads =
        RemoteNetwork.entries.zip(listOf("wifi", "mobile", "roaming")).fold(RemoteAutoLoads()) { all, (network, name) ->
            val usual = all[network]
            val it = json.optJSONObject(name) ?: return@fold all
            all.with(
                network,
                RemoteAutoLoad(
                    photos = it.optBoolean("photos", usual.photos),
                    small = it.optBoolean("small", usual.small),
                    videos = it.optBoolean("videos", usual.videos),
                    maxMb = it.optInt("maxMb", usual.maxMb).coerceIn(RemoteAutoLoad.SizesMb.first(), RemoteAutoLoad.SizesMb.last()),
                ),
            )
        }

    private fun bits(choice: RemoteListChoice) = (if (choice.folders) 1 else 0) or (if (choice.files) 2 else 0)

    private fun listChoice(bits: Int) = RemoteListChoice(folders = bits and 1 != 0, files = bits and 2 != 0)

    private fun sort(json: JSONObject, name: String) = RemoteMediaSort.entries.firstOrNull { it.name == json.optString(name) }

    private fun path(json: JSONArray) = RemotePath(List(json.length()) { json.getString(it) })

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }

    private companion object {
        const val OldDefaultLimitMb = 500
        /** Says that the limit was saved after [OldDefaultLimitMb] stopped being the default. */
        const val LimitMark = "limitChosen"
    }
}
