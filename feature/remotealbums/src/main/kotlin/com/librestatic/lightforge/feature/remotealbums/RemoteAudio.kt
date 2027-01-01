package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.MediaEndings


/** The audio files that can be played, by how their names end. */
object RemoteAudioTypes {
    /** Null when the name does not end like one of them. */
    fun known(name: String): String? = MediaEndings.audio(name)
}

/** Audio travels as any other file of a folder, but it is never in [RemoteFolder.media]: see [RemoteFolder.sounds]. */
val RemoteMediaRef.isAudio: Boolean
    get() = mimeType.startsWith("audio/")

/** What a file that is neither photo nor video sounds like, by its contents if they were looked at. */
internal fun soundType(name: String, type: RemoteFileType?): String? =
    when {
        type?.mimeType != null -> null
        // What earlier versions looked at says nothing about sound.
        type?.sound == null -> RemoteAudioTypes.known(name)
        else -> type.sound.ifEmpty { null }
    }

/** The rows of [found] by name, each one with its type when its name does not say it. */
internal fun soundRows(table: RemoteTable, found: IntArray, types: Map<Int, String>): RemoteMediaRows =
    RemoteMediaRows(table, if (found.size < 2) found else sorted(table.rows, found, RemoteMediaSort.Name), types)

/** These sounds once the contents of some files were looked at. This runs for every few files, so it only sorts if one came. */
internal fun List<RemoteMediaRef>.correctedSounds(looked: Map<String, RemoteFileType>): List<RemoteMediaRef> {
    if (this !is RemoteMediaRows) return this
    val now = HashMap<Int, String?>()
    for ((name, type) in looked) table.indexOf(name).takeIf { it >= 0 }?.let { now[it] = soundType(name, type) }
    if (now.isEmpty() || picked.isEmpty() && now.values.all { it == null }) return this
    val here = picked.filterTo(HashSet()) { it in now }
    val come = now.keys.filter { now[it] != null && it !in here }
    val types = HashMap(this.types)
    var different = come.isNotEmpty()
    for ((row, type) in now) {
        val before = if (row in here) types[row] ?: RemoteAudioTypes.known(table.rows.name(row)) else null
        if (type != before) different = true
        if (type == null || type == RemoteAudioTypes.known(table.rows.name(row))) types.remove(row) else types[row] = type
    }
    if (!different) return this
    val kept = picked.pick { it !in now || now[it] != null }
    return if (come.isEmpty()) RemoteMediaRows(table, kept, types) else soundRows(table, kept + come.toIntArray(), types)
}
