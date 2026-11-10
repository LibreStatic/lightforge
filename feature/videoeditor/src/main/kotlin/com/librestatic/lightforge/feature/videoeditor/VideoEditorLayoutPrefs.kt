package com.librestatic.lightforge.feature.videoeditor

import android.content.Context
import android.content.SharedPreferences
import com.librestatic.lightforge.core.designsystem.MediaEditorArrangement

/**
 * What the editor remembers of the preview layout, per media shape bucket (see `mediaAspectBucket`):
 * the arrangement the person last picked and whether the preview fills its pane. Null means they
 * never chose, so the editor uses its default for that video.
 */
interface VideoEditorLayoutStore {
    fun arrangement(bucket: String): MediaEditorArrangement?

    fun fill(bucket: String): Boolean?

    fun saveArrangement(bucket: String, arrangement: MediaEditorArrangement)

    fun saveFill(bucket: String, fill: Boolean)
}

/** Keeps the choices in a small SharedPreferences file, like the other per-editor panel prefs. */
class VideoEditorLayoutPrefs(context: Context) : VideoEditorLayoutStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override fun arrangement(bucket: String): MediaEditorArrangement? =
        prefs.getString(arrangementKey(bucket), null)
            ?.let { name -> MediaEditorArrangement.entries.firstOrNull { it.name == name } }

    override fun fill(bucket: String): Boolean? =
        prefs.takeIf { it.contains(fillKey(bucket)) }?.getBoolean(fillKey(bucket), false)

    override fun saveArrangement(bucket: String, arrangement: MediaEditorArrangement) {
        prefs.edit().putString(arrangementKey(bucket), arrangement.name).apply()
    }

    override fun saveFill(bucket: String, fill: Boolean) {
        prefs.edit().putBoolean(fillKey(bucket), fill).apply()
    }

    private fun arrangementKey(bucket: String) = "arrangement_$bucket"

    private fun fillKey(bucket: String) = "fill_$bucket"

    private companion object {
        const val FILE = "video_editor_layout"
    }
}

/** A store that forgets everything with the process: for previews and tests. */
class InMemoryVideoEditorLayoutStore(
    private val arrangements: MutableMap<String, MediaEditorArrangement> = mutableMapOf(),
    private val fills: MutableMap<String, Boolean> = mutableMapOf(),
) : VideoEditorLayoutStore {
    override fun arrangement(bucket: String): MediaEditorArrangement? = arrangements[bucket]

    override fun fill(bucket: String): Boolean? = fills[bucket]

    override fun saveArrangement(bucket: String, arrangement: MediaEditorArrangement) {
        arrangements[bucket] = arrangement
    }

    override fun saveFill(bucket: String, fill: Boolean) {
        fills[bucket] = fill
    }
}
