package com.librestatic.lightforge.core.ml

import android.content.Context
import com.librestatic.lightforge.core.database.GalleryDatabase
import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.ServerVolume
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

enum class PetType(val canonicalLabel: String) { Dog("dog"), Cat("cat") }

data class PetCollectionSummary(
    val dogCount: Long = 0,
    val catCount: Long = 0,
    val dogCover: MediaKey? = null,
    val catCover: MediaKey? = null,
)

class PetCollectionSettings(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        "pet-collection-settings",
        Context.MODE_PRIVATE,
    )

    fun isEnabled(): Boolean = preferences.getBoolean("enabled", false)
    fun setEnabled(enabled: Boolean) { preferences.edit().putBoolean("enabled", enabled).commit() }
}

class PetCollectionRepository(database: GalleryDatabase) {
    private val dao = database.libraryDao()

    /** The cover is a photo of the device when there is one: it is always at hand. */
    fun summary(): Flow<PetCollectionSummary> = combine(dao.petCollectionSummaryFlow(), dao.serverPetsFlow()) { it, servers ->
        val dogs = servers.firstOrNull { row -> row.canonicalLabel == PetType.Dog.canonicalLabel }
        val cats = servers.firstOrNull { row -> row.canonicalLabel == PetType.Cat.canonicalLabel }
        PetCollectionSummary(
            dogCount = it.dogCount + (dogs?.photos ?: 0),
            catCount = it.catCount + (cats?.photos ?: 0),
            dogCover = it.dogCoverVolumeName?.let { volume ->
                it.dogCoverMediaStoreId?.let { id -> MediaKey(volume, id) }
            } ?: dogs?.let { row -> MediaKey(ServerVolume, row.newestId) },
            catCover = it.catCoverVolumeName?.let { volume ->
                it.catCoverMediaStoreId?.let { id -> MediaKey(volume, id) }
            } ?: cats?.let { row -> MediaKey(ServerVolume, row.newestId) },
        )
    }

    /** The photos of the device behind [summary]'s count for [type], newest first. */
    suspend fun media(type: PetType, limit: Int, offset: Int = 0): List<MediaItemEntity> =
        dao.labeledMedia(type.canonicalLabel, limit, offset)
}
