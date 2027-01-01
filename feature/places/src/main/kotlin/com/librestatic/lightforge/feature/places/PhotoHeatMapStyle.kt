package com.librestatic.lightforge.feature.places

import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** The colors of the map under the photos. They are map colors, not interface ones, so they stay out of the theme. */
private class MapInk(
    val land: String,
    val green: String,
    val water: String,
    val building: String,
    val road: String,
    val highway: String,
    val border: String,
    val label: String,
    val faintLabel: String,
)

private val DarkInk =
    MapInk("#1f2a38", "#22372f", "#101a28", "#283547", "#3a4858", "#506176", "#4a5a6c", "#d3dce6", "#9fb0c2")
private val LightInk =
    MapInk("#f3f1ec", "#cfe3c4", "#a9d3e6", "#e4dfd6", "#ffffff", "#f7d9a0", "#b4aea2", "#30363c", "#5d666f")

/**
 * The style of the photo map: the bundled world, a more detailed map over it if there is one, and the photos as heat.
 * Like the other styles it only reads files of this device.
 */
internal fun OfflineMapStyle.heat(
    world: File,
    pack: OfflineMapPackage?,
    file: File?,
    dark: Boolean,
    language: String,
    cities: List<OfflineGazetteer.CityEntry> = BundledGazetteer.load(),
    names: PlaceNames = PlaceNames(java.util.Locale.forLanguageTag(language)),
): String {
    val ink = if (dark) DarkInk else LightInk
    val detail = pack?.takeIf { file != null }
    val sources = JSONObject().put("world", tiles("vector", "pmtiles://file://${world.absolutePath}"))
    val layers = JSONArray()
    layers.put(layer("background", "background").put("paint", json("background-color" to ink.land)))
    layers.addVector("world", "protomaps-v4", ink, language, streets = false)
    if (detail != null && file != null) {
        val pmtiles = detail.format.name.startsWith("PM")
        val vector = detail.format.name.endsWith("Vector")
        val url = (if (pmtiles) "pmtiles://file://" else "mbtiles://") + file.absolutePath
        sources.put("detail", tiles(if (vector) "vector" else "raster", url))
        if (vector) {
            // The land of the detailed map hides the rough coast of the world one.
            if (detail.schema == "protomaps-v4") {
                layers.put(vectorLayer("detail-earth", "fill", "detail", "earth").put("paint", json("fill-color" to ink.land)))
            }
            layers.addVector("detail", detail.schema, ink, language, streets = true)
        } else layers.put(layer("detail", "raster").put("source", "detail"))
    }
    if (detail == null) {
        sources.put("cities", json("type" to "geojson", "data" to cityPoints(cities, names)))
        layers.put(
            layer("city-labels", "symbol").put("source", "cities").put("minzoom", 7)
                .put("layout", labelLayout(JSONObject(), 13).put("text-field", expression("get", "name")).put("symbol-sort-key", expression("-", 0, expression("get", "population"))))
                .put("paint", labelPaint(ink.label, ink.land))
        )
    }
    sources.put("photos", json("type" to "geojson", "data" to json("type" to "FeatureCollection", "features" to JSONArray())))
    layers.put(heatLayer())
    return JSONObject()
        .put("version", 8)
        .put("glyphs", "asset://places/fonts/{fontstack}/{range}.pbf")
        .put("sources", sources)
        .put("layers", layers)
        .toString()
        .also(::requireLocal)
}

/** From violet where there are few photos to red where there are many. */
private fun heatLayer(): JSONObject =
    layer("photo-heat", "heatmap").put("source", "photos").put(
        "paint",
        json(
            "heatmap-radius" to byZoom(0, 7, 6, 11, 12, 15, 18, 24),
            // The closer the map, the fewer photos share a spot, so each one counts more.
            "heatmap-intensity" to byZoom(0, 0.25, 8, 0.5, 14, 1.1, 18, 1.6),
            "heatmap-opacity" to 0.9,
            "heatmap-color" to
                JSONArray().put("interpolate").put(JSONArray().put("linear")).put(JSONArray().put("heatmap-density"))
                    .put(0).put("rgba(108,76,255,0)")
                    .put(0.06).put("rgba(108,76,255,0.55)")
                    .put(0.3).put("rgba(140,82,255,0.85)")
                    .put(0.55).put("rgba(206,74,214,0.92)")
                    .put(0.8).put("rgba(248,76,122,0.96)")
                    .put(1).put("rgba(255,68,48,1)"),
        ),
    )

private fun JSONArray.addVector(source: String, schema: String, ink: MapInk, language: String, streets: Boolean) {
    val protomaps = schema == "protomaps-v4"
    val name = JSONArray().put("coalesce").apply {
        listOf("name:$language", "name:en", "name").distinct().forEach { put(expression("get", it)) }
    }
    put(vectorLayer("$source-green", "fill", source, "landuse")
        .put("filter", expression("match", expression("get", if (protomaps) "kind" else "class"),
            JSONArray(listOf("park", "forest", "wood", "grass", "nature_reserve", "national_park", "protected_area", "golf_course", "cemetery")), true, false))
        .put("paint", json("fill-color" to ink.green, "fill-opacity" to 0.7)))
    put(vectorLayer("$source-water", "fill", source, "water").put("paint", json("fill-color" to ink.water))
        .put("filter", expression("==", expression("geometry-type"), "Polygon")))
    put(vectorLayer("$source-borders", "line", source, if (protomaps) "boundaries" else "boundary")
        .put("paint", json("line-color" to ink.border, "line-width" to 0.8, "line-dasharray" to JSONArray(listOf(3, 2)))))
    if (streets) {
        put(vectorLayer("$source-buildings", "fill", source, if (protomaps) "buildings" else "building").put("minzoom", 14)
            .put("paint", json("fill-color" to ink.building)))
        val main = expression("match", expression("get", if (protomaps) "kind" else "class"),
            JSONArray(listOf("highway", "major_road", "motorway", "trunk", "primary", "secondary")), true, false)
        val roads = if (protomaps) "roads" else "transportation"
        put(vectorLayer("$source-streets", "line", source, roads).put("filter", expression("!", main))
            .put("layout", json("line-cap" to "round", "line-join" to "round"))
            .put("paint", json("line-color" to ink.road, "line-width" to byZoom(11, 0.4, 14, 1.6, 18, 9))))
        put(vectorLayer("$source-avenues", "line", source, roads).put("filter", main)
            .put("layout", json("line-cap" to "round", "line-join" to "round"))
            .put("paint", json("line-color" to ink.highway, "line-width" to byZoom(6, 0.5, 11, 1.4, 14, 3, 18, 13))))
        put(vectorLayer("$source-street-names", "symbol", source, if (protomaps) "roads" else "transportation_name").put("minzoom", 13)
            .put("layout", labelLayout(json("symbol-placement" to "line"), 11).put("text-field", name))
            .put("paint", labelPaint(ink.faintLabel, ink.land)))
        put(vectorLayer("$source-spots", "symbol", source, if (protomaps) "pois" else "poi").put("minzoom", 15)
            .put("layout", labelLayout(json("text-optional" to true), 11).put("text-field", name))
            .put("paint", labelPaint(ink.faintLabel, ink.land)))
    }
    put(vectorLayer("$source-places", "symbol", source, if (protomaps) "places" else "place")
        .put("layout", labelLayout(JSONObject(), 13).put("text-field", name).apply {
            if (protomaps) put("symbol-sort-key", expression("-", 0, expression("coalesce", expression("get", "population_rank"), 0)))
        })
        .put("paint", labelPaint(ink.label, ink.land)))
}

private fun cityPoints(cities: List<OfflineGazetteer.CityEntry>, names: PlaceNames) =
    json("type" to "FeatureCollection", "features" to JSONArray(cities.map { city ->
        json(
            "type" to "Feature",
            "geometry" to json("type" to "Point", "coordinates" to JSONArray(listOf(city.lon, city.lat))),
            "properties" to json("name" to names.city(city), "population" to city.population),
        )
    }))

private fun layer(id: String, type: String) = JSONObject().put("id", id).put("type", type)

private fun vectorLayer(id: String, type: String, source: String, sourceLayer: String) =
    layer(id, type).put("source", source).put("source-layer", sourceLayer)

private fun tiles(type: String, url: String) = json("type" to type, "url" to url)

private fun labelLayout(base: JSONObject, size: Int) =
    base.put("text-font", JSONArray().put("Noto Sans Regular")).put("text-size", size).put("text-max-width", 8).put("text-padding", 6)

private fun labelPaint(color: String, halo: String) =
    json("text-color" to color, "text-halo-color" to halo, "text-halo-width" to 1.5)

private fun expression(vararg parts: Any) = JSONArray(parts.toList())

/** Zoom and value in turns: grows evenly from one to the next. */
private fun byZoom(vararg stops: Number) =
    JSONArray().put("interpolate").put(JSONArray().put("linear")).put(JSONArray().put("zoom")).apply { stops.forEach { put(it) } }

private fun json(vararg entries: Pair<String, Any?>) = JSONObject().apply { entries.forEach { (key, value) -> put(key, value) } }
