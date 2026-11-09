package com.librestatic.lightforge.core.search

import java.util.Locale

/** Countries whose population lives mostly south of the equator: their summer is December to February. */
private val SouthernRegions = setOf(
    "AR", "AU", "BO", "BR", "CL", "PY", "PE", "UY", "NZ", "ZA", "ZW", "ZM", "MZ", "MW", "MG", "NA", "BW", "LS", "SZ",
    "AO", "TZ", "RW", "BI", "PG", "FJ", "WS", "TO", "VU", "SB", "NC", "PF", "RE", "MU", "SC", "TL", "CK",
)

/** The hemisphere a locale region (ISO 3166 alpha-2, as in `Locale.getCountry`) belongs to; null for no region. */
fun hemisphereForRegion(country: String?): Hemisphere? {
    val region = country?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.length == 2 } ?: return null
    return if (region in SouthernRegions) Hemisphere.South else Hemisphere.North
}

/**
 * The hemisphere most of the geotagged photos were taken in, from (latitude, photo count) cells; null when there
 * are none. Used when the device locale carries no region.
 */
fun hemisphereFromPhotoLatitudes(cells: List<Pair<Double, Long>>): Hemisphere? {
    val south = cells.filter { it.first < 0.0 }.sumOf { it.second }
    val north = cells.filter { it.first >= 0.0 }.sumOf { it.second }
    return if (south + north == 0L) null else if (south > north) Hemisphere.South else Hemisphere.North
}
