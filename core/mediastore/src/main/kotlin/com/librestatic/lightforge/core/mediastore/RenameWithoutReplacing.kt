package com.librestatic.lightforge.core.mediastore

import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path

private val renameLock = Any()

/**
 * Whether renaming [current] to [requested] asks for the name of another file of the same folder, which [taken] tells.
 * The media store would save it with a number added, without a word. Names that only differ in capitals are the same
 * name on the phone's storage, and a name without an ending keeps the one the file has.
 */
internal fun asksForTakenName(current: String, requested: String, taken: (String) -> Boolean): Boolean {
    val ending = current.substringAfterLast('.', "")
    val name = if (ending.isNotEmpty() && '.' !in requested) "$requested.$ending" else requested
    return !name.equals(current, ignoreCase = true) && taken(name)
}

/**
 * Renames [from] to [to], throwing [FileAlreadyExistsException] where a file already has that name.
 *
 * Looking for the name and taking it are two steps, and the rename itself replaces what has the name, so only
 * one rename runs at a time: of two to one name, the second finds it taken.
 */
internal fun renameWithoutReplacing(from: Path, to: Path, move: (Path, Path) -> Unit = { a, b -> Files.move(a, b) }) =
    synchronized(renameLock) {
        if (Files.exists(to)) throw FileAlreadyExistsException(to.toString())
        move(from, to)
    }
