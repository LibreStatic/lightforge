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

/** Rebuild the visible range before attaching the grid, keeping only its position in saved state. */
internal suspend fun <T> loadPetPages(
    firstVisible: Int,
    id: (T) -> String,
    load: suspend (String?) -> PetPage<T>,
): PetPage<T> {
    val first = load(null)
    if (firstVisible == 0 || !petNearEnd(firstVisible, first.items.size)) return first
    val items = first.items.toMutableList()
    val seen = items.mapTo(HashSet(), id)
    val cursors = mutableSetOf<String>()
    var after = first.nextId
    while (after != null && petNearEnd(firstVisible, items.size) && cursors.add(after)) {
        val page = load(after)
        page.items.filterTo(items) { seen.add(id(it)) }
        after = page.nextId
    }
    return PetPage(items, after)
}
