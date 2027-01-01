package com.librestatic.lightforge.core.database

/**
 * Lower-case mime types the thumbnail loader cannot decode. A folder cover prefers the newest item
 * outside this list, and falls back to the newest item overall when every item is on it.
 */
internal const val FolderCoverUndecodableMimes = "'image/svg+xml'"
