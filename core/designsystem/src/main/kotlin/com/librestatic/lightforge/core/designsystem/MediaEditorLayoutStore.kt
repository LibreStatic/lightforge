package com.librestatic.lightforge.core.designsystem

import android.content.Context
import android.content.SharedPreferences

/**
 * What a media editor remembers of the preview layout, per media shape bucket (see `mediaAspectBucket`):
 * the arrangement the person last picked and whether the preview fills its pane. Null means they
 * never chose, so the editor uses its default for that media.
 */
interface MediaEditorLayoutStore {
    fun arrangement(bucket: String): MediaEditorArrangement?

    fun fill(bucket: String): Boolean?

    fun saveArrangement(bucket: String, arrangement: MediaEditorArrangement)

    fun saveFill(bucket: String, fill: Boolean)

    /** The preview's share of the split in [arrangement], or null when the person never dragged it. */
    fun mediaFraction(bucket: String, arrangement: MediaEditorArrangement): Float?

    fun saveMediaFraction(bucket: String, arrangement: MediaEditorArrangement, fraction: Float)
}

/** Keeps the choices in the small SharedPreferences file [fileName], one per editor. */
class MediaEditorLayoutPrefs(context: Context, fileName: String) : MediaEditorLayoutStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(fileName, Context.MODE_PRIVATE)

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

    override fun mediaFraction(bucket: String, arrangement: MediaEditorArrangement): Float? {
        val key = splitKey(bucket, arrangement)
        return prefs.takeIf { it.contains(key) }?.getFloat(key, Float.NaN)?.takeIf(Float::isFinite)
    }

    override fun saveMediaFraction(bucket: String, arrangement: MediaEditorArrangement, fraction: Float) {
        prefs.edit().putFloat(splitKey(bucket, arrangement), fraction).apply()
    }

    private fun splitKey(bucket: String, arrangement: MediaEditorArrangement) = "split_${arrangement.name}_$bucket"

    private fun arrangementKey(bucket: String) = "arrangement_$bucket"

    private fun fillKey(bucket: String) = "fill_$bucket"
}

/** A store that forgets everything with the process: for previews and tests. */
class InMemoryMediaEditorLayoutStore(
    private val arrangements: MutableMap<String, MediaEditorArrangement> = mutableMapOf(),
    private val fills: MutableMap<String, Boolean> = mutableMapOf(),
    private val mediaFractions: MutableMap<Pair<String, MediaEditorArrangement>, Float> = mutableMapOf(),
) : MediaEditorLayoutStore {
    override fun arrangement(bucket: String): MediaEditorArrangement? = arrangements[bucket]

    override fun fill(bucket: String): Boolean? = fills[bucket]

    override fun saveArrangement(bucket: String, arrangement: MediaEditorArrangement) {
        arrangements[bucket] = arrangement
    }

    override fun saveFill(bucket: String, fill: Boolean) {
        fills[bucket] = fill
    }

    override fun mediaFraction(bucket: String, arrangement: MediaEditorArrangement): Float? =
        mediaFractions[bucket to arrangement]?.takeIf(Float::isFinite)

    override fun saveMediaFraction(bucket: String, arrangement: MediaEditorArrangement, fraction: Float) {
        mediaFractions[bucket to arrangement] = fraction
    }
}
