package com.librestatic.lightforge.feature.collections

import androidx.compose.ui.graphics.vector.ImageVector
import com.librestatic.lightforge.core.designsystem.GalleryIcons

/** The shortcut to the albums from servers. Their section is "remote-albums", which is ordered and hidden apart. */
internal const val ServerAlbumsShortcut = "server-albums"

internal val DefaultCollectionLayoutOrder = listOf(
    "favorites", "people", "places", "archive", ServerAlbumsShortcut, "trash", "documents", "qr-codes", "cleanup", "all-memories", "create-album",
    "private-album", "memory-controls", "smart-albums", "photo-stacks", "pdf-studio", "collage", "import-device", "local-analysis",
    "virtual-albums", "physical-albums", "remote-albums", "dogs", "cats", "memories",
)

/** Parts of Collections with their own title and tiles. Everything else in the order is a shortcut. */
private val SectionIds = setOf("virtual-albums", "physical-albums", "remote-albums", "dogs", "cats", "memories")

/** Dogs and Cats are saved apart but shown as one section, so they are ordered and hidden together. */
internal const val PetsSection = "pets"
private val PetIds = listOf("dogs", "cats")

/**
 * The saved [order] with what it does not name at the end, or the default one if nothing was arranged.
 *
 * An order without [ServerAlbumsShortcut] comes from a version where the next shortcut took the place of a
 * [hidden] one. Now a hidden one leaves the home with one less ([homeShortcuts]), so there the hidden ones go
 * last: whoever arranged Collections keeps seeing first what they chose.
 */
internal fun normalizedCollectionLayoutOrder(order: List<String>, hidden: Set<String>): List<String> {
    val known = order.filter { it in DefaultCollectionLayoutOrder }.distinct()
    val complete = known + DefaultCollectionLayoutOrder.filterNot { it in known }
    if (ServerAlbumsShortcut in known) return complete
    val (last, first) = complete.partition { it in hidden && it !in SectionIds }
    return first + last
}

/** The shortcuts at home: the first [limit] without the hidden ones, so hiding some leaves fewer. */
internal fun <T> homeShortcuts(all: List<T>, limit: Int, hidden: (T) -> Boolean): List<T> = all.take(limit).filterNot(hidden)

/** What the person arranges: the shortcuts and the sections, each in its own list. */
internal data class CollectionLayout(val shortcuts: List<String>, val sections: List<String>, val hidden: Set<String>) {
    fun moved(id: String, target: String): CollectionLayout =
        copy(shortcuts = shortcuts.moved(id, target), sections = sections.moved(id, target))

    fun toggled(id: String): CollectionLayout = copy(hidden = if (id in hidden) hidden - id else hidden + id)

    /** The order to save. Names this version does not know, from a newer one, are kept. */
    fun savedOrder(previous: List<String>): List<String> =
        shortcuts + sections.flatMap { if (it == PetsSection) PetIds else listOf(it) } +
            previous.filterNot { it in DefaultCollectionLayoutOrder }.distinct()

    fun savedHidden(previous: Set<String>): Set<String> =
        hidden.flatMapTo(mutableSetOf()) { if (it == PetsSection) PetIds else listOf(it) } +
            previous.filterNot { it in DefaultCollectionLayoutOrder }
}

private fun List<String>.moved(id: String, target: String): List<String> {
    val from = indexOf(id)
    val to = indexOf(target)
    return if (from < 0 || to < 0 || from == to) this else toMutableList().apply { add(to, removeAt(from)) }
}

internal fun collectionLayoutOf(order: List<String>, hidden: Set<String>): CollectionLayout {
    val (sections, shortcuts) = normalizedCollectionLayoutOrder(order, hidden).partition { it in SectionIds }
    val known = hidden.filterTo(mutableSetOf()) { it in DefaultCollectionLayoutOrder && it !in PetIds }
    if (hidden.containsAll(PetIds)) known += PetsSection
    return CollectionLayout(shortcuts, sections.map { if (it in PetIds) PetsSection else it }.distinct(), known)
}

/** One icon each, so shortcuts can be told apart at a glance. */
internal fun collectionLayoutIcon(id: String): ImageVector = when (id) {
    "favorites" -> GalleryIcons.Heart
    "people" -> GalleryIcons.User
    "places" -> GalleryIcons.Place
    "archive" -> GalleryIcons.Archive
    "trash" -> GalleryIcons.Trash
    "documents" -> GalleryIcons.Description
    "qr-codes" -> GalleryIcons.QrCode
    "cleanup" -> GalleryIcons.Cleanup
    "all-memories" -> GalleryIcons.History
    "create-album" -> GalleryIcons.Plus
    "private-album" -> GalleryIcons.Lock
    "memory-controls" -> GalleryIcons.PersonOff
    "smart-albums" -> GalleryIcons.AutoAwesome
    "photo-stacks" -> GalleryIcons.Layers
    "pdf-studio" -> GalleryIcons.PictureAsPdf
    "collage" -> GalleryIcons.GridView
    "import-device" -> GalleryIcons.Download
    "local-analysis" -> GalleryIcons.Analyze
    "virtual-albums" -> GalleryIcons.Album
    "physical-albums" -> GalleryIcons.Folder
    "remote-albums", ServerAlbumsShortcut -> GalleryIcons.Server
    PetsSection -> GalleryIcons.Pet
    else -> GalleryIcons.PhotoLibrary
}
