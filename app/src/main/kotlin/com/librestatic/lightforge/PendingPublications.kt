package com.librestatic.lightforge

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.librestatic.lightforge.feature.collage.CreationCollageExporter
import com.librestatic.lightforge.feature.collage.CreationGifExporter
import com.librestatic.lightforge.feature.motionphotos.MotionPhotoPublication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Merges a fresh per-family count into the previous ones. A family whose listing failed (`null`)
 * keeps its previous count, so a transient read error never hides interrupted saves.
 */
internal fun mergePendingCounts(previous: Map<String, Int>, fresh: Map<String, Int?>): Map<String, Int> =
    (previous.keys + fresh.keys).associateWith { family -> fresh[family] ?: previous[family] ?: 0 }

/** Counts the publications that were started and not finished: every listed entry, in every family. */
internal class PendingPublicationsMonitor(private val families: Map<String, suspend () -> Int>) {
    private var counts: Map<String, Int> = emptyMap()
    private val mutableCount = MutableStateFlow(0)
    val count: StateFlow<Int> = mutableCount.asStateFlow()

    suspend fun refresh() {
        val fresh = families.mapValues { (_, list) ->
            try { list() } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
        }
        counts = mergePendingCounts(counts, fresh)
        mutableCount.value = counts.values.sum()
    }

    companion object {
        fun forContext(context: Context): PendingPublicationsMonitor {
            val app = context.applicationContext
            val collage = CreationCollageExporter(app)
            val gif = CreationGifExporter(app)
            val motion = MotionPhotoPublication(app)
            return PendingPublicationsMonitor(mapOf(
                "collage" to { collage.listPublications().size },
                "gif" to { gif.listPublications().size },
                "motion" to { motion.listPublications().size },
            ))
        }
    }
}

/**
 * Number of interrupted saves, refreshed when the app starts, when it resumes and whenever
 * [refreshKey] changes (the caller passes whether the recoveries screen is open, so leaving it
 * re-counts).
 */
@Composable
internal fun rememberInterruptedSaves(refreshKey: Any?): State<Int> {
    val context = LocalContext.current
    val monitor = remember { PendingPublicationsMonitor.forContext(context) }
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumes++ }
    LaunchedEffect(monitor, refreshKey, resumes) { monitor.refresh() }
    return monitor.count.collectAsState()
}
