package com.librestatic.lightforge.core.model

import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/**
 * File-instance identity is deliberately independent of content identity: equal bytes may have
 * different decisions.
 */
data class PortableSourceFacts(
    val sourceId: String,
    val sha256: String,
    val sizeBytes: Long,
    val kind: PortableMediaKind,
    val timelineSortMillis: Long,
    val dateTakenMillis: Long?,
    val isFavorite: Boolean,
    val relativePath: String?,
)

enum class PortableMediaKind {
    Image,
    Video,
    Document,
}

data class PortableOrganizationScope(
    val selectedSourceCount: Int,
    val librarySourceCount: Long,
    val omittedReferences: Long,
) {
    val partial: Boolean
        get() = selectedSourceCount.toLong() < librarySourceCount || omittedReferences > 0
}

data class PortablePersonIdentity(
    val identityId: String,
    val displayName: String?,
    val algorithmVersion: String,
)

data class PortableAlbumMember(val sourceId: String, val addedAtMillis: Long)

data class PortableVirtualAlbum(
    val entityId: String,
    val name: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val members: List<PortableAlbumMember>,
    val coverSourceId: String? = null,
)

data class PortableMemoryMember(
    val sourceId: String,
    val ordinal: Int,
    val origin: String,
    val score: Float,
)

data class PortableMemory(
    val entityId: String,
    val origin: String,
    val state: String,
    val algorithmVersion: String,
    val title: String?,
    val titleMode: String,
    val isUserEdited: Boolean,
    val startMillis: Long,
    val endMillis: Long,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val members: List<PortableMemoryMember>,
    val coverSourceId: String?,
    val userSelectedCover: Boolean,
    val includeSpecialMedia: Boolean = false,
)

/** A device album (MediaStore bucket) placed in a folder; [nameHint] is informational only. */
data class PortableDeviceAlbumRef(val volumeName: String, val bucketId: Long, val nameHint: String?)

/** A folder grouping albums. [parentEntityId] null means top level; folders form a forest. */
data class PortableAlbumFolder(
    val entityId: String,
    val parentEntityId: String?,
    val name: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val virtualAlbumEntityIds: List<String>,
    val deviceAlbums: List<PortableDeviceAlbumRef>,
)

data class PortableSmartExclusion(val sourceId: String, val excludedAtMillis: Long)

data class PortableSmartAlbum(
    val entityId: String,
    val name: String,
    val topic: String?,
    val personIdentityId: String?,
    val year: Int?,
    val zoneId: String,
    val fromMillis: Long?,
    val untilMillis: Long?,
    val favoritesOnly: Boolean,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val exclusions: List<PortableSmartExclusion>,
)

data class PortableStackMember(val sourceId: String, val ordinal: Int)

data class PortablePhotoStack(
    val entityId: String,
    val title: String?,
    val coverSourceId: String?,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val members: List<PortableStackMember>,
)

data class PortableMediaDecision(
    val sourceId: String,
    val archivedAtMillis: Long?,
    val documentCategory: String?,
    val documentUpdatedAtMillis: Long?,
    val stackSeparatedAtMillis: Long?,
    val similarityExcludedAtMillis: Long?,
    val autoArchiveHistoryPresent: Boolean,
    val autoArchiveWrittenAtMillis: Long?,
)

data class PortableMemoryDateRule(
    val entityId: String,
    val startDay: Long,
    val endDay: Long,
    val zoneId: String,
    val fromMillis: Long,
    val untilMillis: Long,
    val createdAtMillis: Long,
)

data class PortableMemoryPersonRule(
    val entityId: String,
    val personIdentityId: String,
    val createdAtMillis: Long,
    val knownSourceIds: List<String>,
)

/**
 * A singleton automation configuration is preserved for review, never activated by organization
 * import.
 */
data class PortableAutoArchiveReview(
    val enabled: Boolean,
    val category: String,
    val minimumAgeDays: Int,
)

/** One user tag of an item: the normalized key and what the user typed. */
data class PortableMediaTag(val tag: String, val displayTag: String?)

/**
 * Tags, star rating and description of one verified source instance (schema 5). Keyed by [sourceId] like
 * every other per-file fact; destination MediaStore keys are never portable. At least one of rating,
 * description or tags is set.
 */
data class PortableMediaAnnotation(
    val sourceId: String,
    val rating: Int,
    val description: String,
    val updatedAtMillis: Long,
    val tags: List<PortableMediaTag>,
) {
    companion object {
        const val MaximumTags = 32
        const val MaximumRating = 5
        const val MaximumDescriptionBytes = 16 * 1024
    }
}

data class PortableOrganizationTotals(
    val sources: Int,
    val entities: Int,
    val relationships: Long,
    val unresolvedPeople: Int,
    val reviewOnlyItems: Int,
)

data class PortableOrganizationSnapshot(
    val schemaVersion: Int = 1,
    val snapshotId: String,
    val originNamespace: String,
    val createdAtMillis: Long,
    val scope: PortableOrganizationScope,
    val sources: List<PortableSourceFacts>,
    val people: List<PortablePersonIdentity> = emptyList(),
    val albums: List<PortableVirtualAlbum> = emptyList(),
    val memories: List<PortableMemory> = emptyList(),
    val smartAlbums: List<PortableSmartAlbum> = emptyList(),
    val stacks: List<PortablePhotoStack> = emptyList(),
    val decisions: List<PortableMediaDecision> = emptyList(),
    val memoryDates: List<PortableMemoryDateRule> = emptyList(),
    val memoryPeople: List<PortableMemoryPersonRule> = emptyList(),
    val autoArchiveReview: PortableAutoArchiveReview? = null,
    val preferencesJsonForReview: String? = null,
    val photoRecipes: List<PortablePhotoRecipe> = emptyList(),
    val annotations: List<PortableMediaAnnotation> = emptyList(),
    val albumFolders: List<PortableAlbumFolder> = emptyList(),
    val serverMarks: List<PortableServerMark> = emptyList(),
) {
    fun totals() =
        PortableOrganizationTotals(
            sources.size,
            people.size +
                albums.size +
                memories.size +
                smartAlbums.size +
                stacks.size +
                decisions.size +
                memoryDates.size +
                memoryPeople.size +
                photoRecipes.size +
                albumFolders.size,
            albums.sumOf { it.members.size.toLong() + if (it.coverSourceId == null) 0 else 1 } +
                memories.sumOf {
                    it.members.size.toLong() + if (it.coverSourceId == null) 0 else 1
                } +
                smartAlbums.sumOf { it.exclusions.size.toLong() } +
                stacks.sumOf { it.members.size.toLong() + if (it.coverSourceId == null) 0 else 1 } +
                memoryPeople.sumOf { it.knownSourceIds.size.toLong() } +
                photoRecipes.sumOf { it.operations.size.toLong() } +
                albumFolders.sumOf {
                    it.virtualAlbumEntityIds.size.toLong() + it.deviceAlbums.size +
                        if (it.parentEntityId == null) 0 else 1
                },
            people.size,
            (if (autoArchiveReview == null) 0 else 1) +
                if (preferencesJsonForReview == null) 0 else 1,
        )

    fun validate(): PortableOrganizationSnapshot = apply {
        require(schemaVersion in 1..CurrentSchema)
        require(schemaVersion >= 7 || serverMarks.isEmpty())
        require(schemaVersion >= 6 || albumFolders.isEmpty())
        require(schemaVersion >= 5 || annotations.isEmpty())
        require(schemaVersion >= 4 || albums.all { it.coverSourceId == null })
        require(schemaVersion >= 2 || photoRecipes.isEmpty())
        require(schemaVersion >= 3 || memories.none { it.includeSpecialMedia })
        uuid(snapshotId)
        uuid(originNamespace)
        require(
            scope.selectedSourceCount == sources.size &&
                scope.librarySourceCount >= 0 &&
                scope.omittedReferences >= 0
        )
        require(
            sources.size <= MaximumSources &&
                totals().entities <= MaximumEntities &&
                totals().relationships <= MaximumRelationships
        )
        unique(sources.map { it.sourceId })
        sources.forEach {
            uuid(it.sourceId)
            require(it.sha256.matches(Regex("[a-f0-9]{64}")) && it.sizeBytes >= 0)
            text(it.relativePath)
        }
        val refs = sources.map { it.sourceId }.toSet()
        fun ref(id: String) {
            require(id in refs) { "Missing source reference" }
        }
        unique(people.map { it.identityId })
        people.forEach {
            uuid(it.identityId)
            text(it.displayName)
            text(it.algorithmVersion)
            require(it.algorithmVersion.isNotBlank())
        }
        require(photoRecipes.size <= MaximumSources)
        unique(photoRecipes.map { it.sourceId })
        val sourceKinds = sources.associate { it.sourceId to it.kind }
        photoRecipes.forEach {
            it.validate()
            require(sourceKinds[it.sourceId] == PortableMediaKind.Image) {
                "Photo recipe requires an image source"
            }
        }
        require(annotations.size <= MaximumSources)
        unique(annotations.map { it.sourceId })
        annotations.forEach { a ->
            ref(a.sourceId)
            require(a.rating in 0..PortableMediaAnnotation.MaximumRating && a.updatedAtMillis >= 0)
            require(
                a.description.toByteArray(Charsets.UTF_8).size <=
                    PortableMediaAnnotation.MaximumDescriptionBytes
            )
            require(a.tags.size <= PortableMediaAnnotation.MaximumTags)
            unique(a.tags.map { it.tag })
            a.tags.forEach {
                require(it.tag.isNotBlank())
                text(it.tag)
                text(it.displayTag)
            }
            require(a.rating > 0 || a.description.isNotEmpty() || a.tags.isNotEmpty())
        }
        val identities = people.map { it.identityId }.toSet()
        fun identity(id: String) {
            require(id in identities) { "Missing person reference" }
        }
        unique(albums.map { it.entityId })
        albums.forEach {
            require(it.entityId.isNotBlank())
            text(it.entityId)
            name(it.name)
            unique(it.members.map { it.sourceId })
            it.members.forEach { m -> ref(m.sourceId) }
            it.coverSourceId?.let { cover ->
                ref(cover)
                require(it.members.any { member -> member.sourceId == cover })
            }
        }
        validateAlbumFolders()
        require(serverMarks.size <= PortableServerMark.Maximum)
        serverMarks.forEach(PortableServerMark::validate)
        unique(serverMarks.map { Triple(it.server, it.folder, it.name) })
        unique(memories.map { it.entityId })
        memories.forEach {
            require(it.entityId.isNotBlank())
            text(it.entityId)
            text(it.origin)
            text(it.state)
            text(it.algorithmVersion)
            text(it.title)
            text(it.titleMode)
            require(it.state in setOf("SAVED", "SUGGESTED", "DISMISSED"))
            unique(it.members.map { m -> m.sourceId })
            unique(it.members.map { m -> m.ordinal })
            it.members.forEach { m ->
                ref(m.sourceId)
                require(m.ordinal >= 0 && m.score.isFinite())
                text(m.origin)
            }
            it.coverSourceId?.let(::ref)
        }
        unique(smartAlbums.map { it.entityId })
        smartAlbums.forEach {
            require(it.entityId.isNotBlank())
            text(it.entityId)
            name(it.name)
            text(it.topic)
            it.personIdentityId?.let(::identity)
            ZoneId.of(it.zoneId)
            require(it.year == null || it.year in 1..9998)
            require((it.fromMillis == null) == (it.untilMillis == null))
            require((it.year == null) == (it.fromMillis == null))
            if (it.fromMillis != null) {
                require(it.fromMillis < requireNotNull(it.untilMillis))
                val firstDay = LocalDate.of(requireNotNull(it.year), 1, 1)
                plausibleCivilBound(it.fromMillis, firstDay)
                plausibleCivilBound(it.untilMillis, firstDay.plusYears(1))
            }
            unique(it.exclusions.map { x -> x.sourceId })
            it.exclusions.forEach { x -> ref(x.sourceId) }
        }
        unique(stacks.map { it.entityId })
        val stacked = mutableSetOf<String>()
        stacks.forEach {
            require(it.entityId.isNotBlank())
            text(it.entityId)
            text(it.title)
            require(it.members.size <= 500)
            unique(it.members.map { m -> m.ordinal })
            it.members.forEach { m ->
                ref(m.sourceId)
                require(m.ordinal >= 0 && stacked.add(m.sourceId))
            }
            it.coverSourceId?.let { id ->
                ref(id)
                require(it.members.any { m -> m.sourceId == id })
            }
        }
        unique(decisions.map { it.sourceId })
        decisions.forEach {
            ref(it.sourceId)
            require(
                it.documentCategory == null ||
                    it.documentCategory in setOf("Receipt", "Ticket", "Note", "Other", "Excluded")
            )
            require(it.autoArchiveHistoryPresent || it.autoArchiveWrittenAtMillis == null)
        }
        require(memoryDates.size + memoryPeople.size <= 200)
        unique(memoryDates.map { it.entityId })
        unique(memoryDates.map { Triple(it.startDay, it.endDay, it.zoneId) })
        memoryDates.forEach {
            require(it.entityId.isNotBlank())
            text(it.entityId)
            require(
                LocalDate.ofEpochDay(it.startDay).year in 1..9998 &&
                    LocalDate.ofEpochDay(it.endDay).year in 1..9998 &&
                    it.endDay >= it.startDay
            )
            ZoneId.of(it.zoneId)
            require(it.fromMillis < it.untilMillis)
            plausibleCivilBound(it.fromMillis, LocalDate.ofEpochDay(it.startDay))
            plausibleCivilBound(it.untilMillis, LocalDate.ofEpochDay(it.endDay).plusDays(1))
        }
        unique(memoryPeople.map { it.entityId })
        unique(memoryPeople.map { it.personIdentityId })
        memoryPeople.forEach {
            require(it.entityId.isNotBlank())
            text(it.entityId)
            identity(it.personIdentityId)
            unique(it.knownSourceIds)
            it.knownSourceIds.forEach(::ref)
        }
        autoArchiveReview?.let {
            require(it.minimumAgeDays in 0..3650)
            text(it.category)
        }
        require(
            preferencesJsonForReview == null ||
                preferencesJsonForReview.toByteArray(Charsets.UTF_8).size <= MaximumPreferencesBytes
        )
    }

    private fun validateAlbumFolders() {
        require(albumFolders.size <= MaximumAlbumFolders)
        unique(albumFolders.map { it.entityId })
        val byId = albumFolders.associateBy { it.entityId }
        val albumIds = albums.map { it.entityId }.toSet()
        val placedVirtual = mutableSetOf<String>()
        val placedDevice = mutableSetOf<Pair<String, Long>>()
        albumFolders.forEach { f ->
            require(f.entityId.isNotBlank())
            text(f.entityId)
            require(f.name.isNotBlank() && f.name.length <= MaximumAlbumFolderNameLength)
            text(f.name)
            require(f.parentEntityId == null || f.parentEntityId in byId) { "Missing folder parent" }
            f.virtualAlbumEntityIds.forEach {
                require(it in albumIds) { "Folder references a missing album" }
                require(placedVirtual.add(it)) { "Album placed in more than one folder" }
            }
            f.deviceAlbums.forEach {
                text(it.volumeName)
                text(it.nameHint)
                require(placedDevice.add(it.volumeName to it.bucketId)) {
                    "Album placed in more than one folder"
                }
            }
        }
        // Depth (top level = 1) doubles as the cycle check: a cycle never reaches a root.
        albumFolders.forEach { f ->
            var depth = 1
            var current = f
            while (current.parentEntityId != null) {
                depth++
                require(depth <= MaximumAlbumFolderDepth) { "Folders nested too deeply or cyclic" }
                current = byId.getValue(current.parentEntityId!!)
            }
        }
    }

    companion object {
        /** The newest one that can be written and read. */
        const val CurrentSchema = 7
        const val MaximumAlbumFolders = 1_000
        const val MaximumAlbumFolderNameLength = 200
        /** Mirrors AlbumFolderRules.MAX_FOLDER_DEPTH in core:data. */
        const val MaximumAlbumFolderDepth = 8
        const val MaximumSources = 10_000
        const val MaximumEntities = 10_000
        const val MaximumRelationships = 100_000L
        const val MaximumBytes = 32 * 1024 * 1024
        const val MaximumPreferencesBytes = 1024 * 1024

        internal fun uuid(value: String) {
            require(UUID.fromString(value).toString() == value)
        }

        private fun text(value: String?) {
            require(value == null || value.toByteArray(Charsets.UTF_8).size <= 4096)
        }

        /**
         * Java timezone offsets lie within +/-18 hours. Check civil plausibility without applying
         * this device timezone database to frozen instants (historical/DST rules may have changed).
         * Comparing a bounded range rather than subtracting the input also avoids Long overflow.
         */
        private fun plausibleCivilBound(value: Long, day: LocalDate) {
            val nominalUtcMidnight = Math.multiplyExact(day.toEpochDay(), 86_400_000L)
            val largestOffset = 18 * 60 * 60 * 1000L
            require(
                value in (nominalUtcMidnight - largestOffset)..(nominalUtcMidnight + largestOffset)
            ) {
                "Stored instant does not correspond to its declared civil date"
            }
        }

        private fun name(value: String) {
            require(value.isNotBlank() && value.length <= 80)
            text(value)
        }

        private fun <T> unique(items: List<T>) {
            require(items.size == items.toSet().size) { "Duplicate organization identity" }
        }
    }
}
