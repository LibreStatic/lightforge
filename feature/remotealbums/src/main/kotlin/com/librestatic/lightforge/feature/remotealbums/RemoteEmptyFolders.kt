package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext

/** The folders that are left out because nothing is in them, by the folder that holds them. Nothing is deleted. */
data class RemoteEmptyFolders(val connectionId: String, val inside: Map<RemotePath, Set<String>>) {
    /** Null when it was not looked at yet. */
    fun of(connectionId: String, parent: RemotePath): Set<String>? = inside[parent].takeIf { connectionId == this.connectionId }
}

/** Which folders are on screen, and what makes theirs stay in sight. */
internal data class RemoteEmptyQuestion(
    val connectionId: String,
    /** The ones that show what they hold. */
    val parents: Set<RemotePath>,
    /** The setting. */
    val hides: Boolean,
    val keepOthers: Boolean,
    /** Where the person asked to see them all. */
    val shown: Set<RemotePath> = emptySet(),
    /** Made a moment ago, to put something in them. */
    val made: Set<RemotePath> = emptySet(),
)

/** Answers with what is saved, again each time that something else is known; never by asking the server. */
internal suspend fun RemoteFolders.watchEmpty(questions: Flow<RemoteEmptyQuestion?>, io: CoroutineDispatcher, tell: (RemoteEmptyFolders?) -> Unit) =
    questions.distinctUntilChanged().collectLatest { asked ->
        if (asked == null) return@collectLatest tell(null)
        changes.collect {
            val inside = withContext(io) { asked.parents.associateWith { parent -> emptyFor(asked, parent) } }
            tell(RemoteEmptyFolders(asked.connectionId, inside))
            // Many folders are checked one after another: they leave together and not one by one.
            delay(TogetherMillis)
        }
    }

private fun RemoteFolders.emptyFor(asked: RemoteEmptyQuestion, parent: RemotePath): Set<String> =
    if (!asked.hides || parent in asked.shown) emptySet()
    else emptyOnes(asked.connectionId, parent, asked.keepOthers).filterTo(HashSet()) { parent.child(it) !in asked.made }

private const val TogetherMillis = 1_000L
