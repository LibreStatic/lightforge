package com.librestatic.lightforge.core.selection

import com.librestatic.lightforge.core.preferences.FolderSelectionTarget
import java.io.Serializable

/** Immutable description of the rows covered by a select-all operation. */
data class MediaQuery(
    val scope: Scope = Scope.Timeline,
    val kindFilter: KindFilter = KindFilter.ImagesAndVideos,
    /** More kinds shown together with [kindFilter] (the Photos type chips are multi-select). */
    val extraKinds: Set<KindFilter> = emptySet(),
    val favoriteOnly: Boolean = false,
    val trashedOnly: Boolean = false,
    val archiveMode: ArchiveMode = ArchiveMode.Exclude,
    val fromTimelineMillisInclusive: Long? = null,
    val toTimelineMillisExclusive: Long? = null,
    val sort: Sort = Sort.NewestFirst,
    val sortField: SortField = SortField.DateTaken,
    /** Which shuffle [SortField.Random] stands for: the one of the grid this query describes. */
    val shuffleSeed: Long = 0,
    val grouping: Grouping = Grouping.Day,
    val folderMode: FolderMode = FolderMode.AllExceptExcluded,
    val folderRules: Map<FolderSelectionTarget, Boolean> = emptyMap(),
) : Serializable {
    init {
        require(
            fromTimelineMillisInclusive == null ||
                toTimelineMillisExclusive == null ||
                fromTimelineMillisInclusive < toTimelineMillisExclusive,
        ) { "The query time range must not be empty or inverted" }
    }

    enum class KindFilter { Images, Videos, Animated, Raw, ImagesAndVideos }

    /** Archive is Lightforge-local metadata; it never changes the underlying MediaStore row. */
    enum class ArchiveMode { Exclude, Include, Only }

    /** [Name] reads numbers by value; [NameExact] goes character by character. */
    enum class SortField { DateTaken, DateModified, Name, NameExact, Path, Size, Random }
    enum class Grouping { Day, Month, Year, None }
    enum class FolderMode { AllExceptExcluded, OnlyIncluded }
    /** The scope is data, never SQL, so restored state cannot inject a query. */
    sealed interface Scope : Serializable {
        data object Timeline : Scope
        data class PhysicalAlbum(val volumeName: String, val bucketId: Long) : Scope {
            init {
                require(volumeName.isNotBlank())
            }
        }
        /** Media stored in one folder by relative path ("A/B/"), optionally with every subfolder below it. */
        data class Folder(val volumeName: String, val relativePath: String, val includeSubfolders: Boolean = false) : Scope {
            init {
                require(volumeName.isNotBlank())
                require(relativePath.isNotBlank())
            }
        }
        data class VirtualAlbum(val albumId: Long) : Scope {
            init {
                require(albumId >= 0)
            }
        }
        data class Search(val normalizedQuery: String) : Scope {
            init {
                require(normalizedQuery.isNotBlank())
            }
        }
        data class LargeVideos(val minimumBytes: Long) : Scope {
            init { require(minimumBytes > 0) }
        }
        data object Screenshots : Scope
        data class BlurryCandidates(val maximumScore: Float, val algorithmVersion: String) : Scope {
            init {
                require(maximumScore >= 0f)
                require(algorithmVersion.matches(Regex("[a-zA-Z0-9._-]{1,80}")))
            }
        }
        data class ExactDuplicateGroup(
            val sha256: String,
            val sizeBytes: Long,
            val hashVersion: String,
        ) : Scope {
            init {
                require(sha256.matches(Regex("[a-fA-F0-9]{64}")))
                require(sizeBytes > 0)
                require(hashVersion.matches(Regex("[a-zA-Z0-9._-]{1,80}")))
            }
        }
    }

    enum class Sort { NewestFirst, OldestFirst }
}
