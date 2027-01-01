package com.librestatic.lightforge.feature.remotealbums

import android.app.ActivityManager
import android.content.Context
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * How many whole photos are turned into thumbnails at once. Reading from the server can go on for several files at a
 * time, but each photo being opened takes memory and a processor core. What is on screen goes first, and what comes by
 * itself leaves a place free for it.
 */
class RemoteDecodes(
    private val atOnce: Int,
    private val inUse: RemoteInUse = RemoteInUse(),
    /** For all of them together. One that takes more than this goes alone. */
    private val maxBytes: Long = Long.MAX_VALUE,
) {
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val waiting = IntArray(RemoteTurn.entries.size)
    private var running = 0
    private var bytes = 0L

    init {
        require(atOnce > 0) { "At least one at a time" }
    }

    /** [cost] is the memory that it takes: see [RemoteDecodeCost]. */
    fun <T> run(turn: RemoteTurn, cost: Long = 0, block: () -> T): T {
        do inUse.awaitBlocking() while (!begin(turn, cost))
        try {
            return block()
        } finally {
            lock.withLock {
                running--
                bytes -= cost
                changed.signalAll()
            }
        }
    }

    /** False when the person left while it waited. */
    private fun begin(turn: RemoteTurn, cost: Long): Boolean =
        lock.withLock {
            waiting[turn.ordinal]++
            try {
                val places = if (turn == RemoteTurn.Last) maxOf(1, atOnce - 1) else atOnce
                while (
                    running >= places || (running > 0 && cost > maxBytes - bytes) || (0 until turn.ordinal).any { waiting[it] > 0 }
                ) changed.await()
                inUse.now.also {
                    if (it) {
                        running++
                        bytes += cost
                    }
                }
            } finally {
                waiting[turn.ordinal]--
                changed.signalAll()
            }
        }

    companion object {
        fun of(context: Context, inUse: RemoteInUse): RemoteDecodes {
            val manager = context.getSystemService(ActivityManager::class.java)
            val memory = ActivityManager.MemoryInfo().also { manager?.getMemoryInfo(it) }
            return RemoteDecodes(
                atOnce(Runtime.getRuntime().availableProcessors(), manager?.isLowRamDevice == true), inUse, maxBytes(memory.totalMem),
            )
        }

        /** Of a phone with so much memory. */
        internal fun maxBytes(total: Long): Long = (total / 16).coerceIn(128L * 1024 * 1024, 400L * 1024 * 1024)

        /** Half of the cores, so that the rest of the app stays smooth. */
        internal fun atOnce(cores: Int, lowMemory: Boolean): Int = if (lowMemory) 1 else (cores / 2).coerceIn(1, 4)
    }
}
