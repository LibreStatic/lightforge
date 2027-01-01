package com.librestatic.lightforge.feature.petrecognition

/** Rows requested per page. */
internal const val PetPageSize = 40

/** Items still hidden below the viewport that trigger loading the next page. */
internal const val PetPrefetchDistance = 8

/** Appends [next] to this accumulated page, skipping ids already present, and carries the new cursor. */
internal fun <T> PetPage<T>.appended(next: PetPage<T>, id: (T) -> String): PetPage<T> {
    val seen = items.mapTo(HashSet(), id)
    return PetPage(items + next.items.filter { seen.add(id(it)) }, next.nextId)
}

/** True when the last visible item is within [distance] items of the end of a list of [total] items. */
internal fun petNearEnd(lastVisible: Int, total: Int, distance: Int = PetPrefetchDistance): Boolean =
    total > 0 && lastVisible >= total - 1 - distance
