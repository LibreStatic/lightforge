package com.librestatic.lightforge.core.model

/**
 * What was asked of a server so far, and how long it took to answer. What comes from the device or from memory is not
 * counted, so the two tell how fast the server is. Read from any thread.
 */
interface ServerReads {
    val serverBytes: Long
    val serverNanos: Long
}
