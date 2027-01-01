package com.librestatic.lightforge

import android.content.Context
import android.net.Uri
import android.util.Log
import com.librestatic.lightforge.core.database.PendingOperationEntity
import com.librestatic.lightforge.core.database.PendingOperationsDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The slow-motion clips saved from the viewer, written down while they are made. If the app is closed first, the next
 * launch hands them over to the export queue, which goes on with the parts they have.
 */
internal class QuickVideoSaves(private val context: Context) {
    private val dao by lazy { PendingOperationsDatabase.open(context).operations() }

    suspend fun add(id: Long, job: VideoExportJob) = quietly {
        dao.put(
            PendingOperationEntity(
                id = id, kind = Kind, sourceUri = job.inputUri, sourceVolume = "", sourceMediaId = 0,
                payload = job.toJson().toString(), createdAtMillis = System.currentTimeMillis(), attempts = 1,
            ),
        )
    }

    suspend fun remove(id: Long) = quietly { dao.remove(id) }

    /** Only those of an earlier process: one of this process may still be running. */
    suspend fun handOver(store: VideoExportStore) = quietly {
        dao.all().filter { it.kind == Kind && it.createdAtMillis < processStartMillis() }.forEach { row ->
            runCatching { videoExportJob(row.payload) }.getOrNull()?.let(store::adopt)
            dao.remove(row.id)
        }
    }

    private suspend fun quietly(block: suspend () -> Unit) = withContext(Dispatchers.IO) {
        try { block() } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) {
            Log.w("LightforgePending", "Could not use the notes about slow-motion clips", failure)
        }
        Unit
    }

    private companion object { const val Kind = "quick-slow-motion" }
}
