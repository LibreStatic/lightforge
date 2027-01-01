package com.librestatic.lightforge

import android.net.Uri
import com.librestatic.lightforge.core.editing.video.MemoryVideoRequest
import com.librestatic.lightforge.core.editing.video.MemoryVideoSource
import com.librestatic.lightforge.feature.collage.CreationCollageCrop
import com.librestatic.lightforge.feature.collage.CreationCollageLayout
import com.librestatic.lightforge.feature.collage.CreationCollageOrder
import com.librestatic.lightforge.feature.collage.CreationCollageSource
import com.librestatic.lightforge.feature.collage.CreationCollageTemplate
import com.librestatic.lightforge.feature.collage.CreationGifOrder
import com.librestatic.lightforge.feature.collage.CreationGifRequest
import com.librestatic.lightforge.feature.collage.CreationGifSource
import com.librestatic.lightforge.feature.collage.CreationOrder
import org.json.JSONArray
import org.json.JSONObject

/** How a creation is written down in the pending operations. */
internal object CreationOrderCodec {
    fun firstSource(order: CreationOrder): Uri = when (order) {
        is CreationGifOrder -> order.request.sources.first().uri
        is CreationCollageOrder -> order.sources.first().uri
    }

    fun encode(order: CreationOrder): String = when (order) {
        is CreationGifOrder -> JSONObject()
            .put("type", "gif").put("session", order.sessionId)
            .put("sources", sources(order.request.sources.map { Triple(it.uri, it.expectedGeneration, it.expectedGenerationAdded) }))
            .put("timing", order.request.frameTiming).put("order", JSONArray(order.order))
        is CreationCollageOrder -> JSONObject()
            .put("type", "collage").put("session", order.sessionId)
            .put("sources", sources(order.sources.map { Triple(it.uri, it.expectedGeneration, it.expectedGenerationAdded) }))
            .put("template", order.layout.template.name).put("order", JSONArray(order.layout.order))
            .put("crops", JSONArray(order.layout.crops.flatMap { listOf(it.zoom.toDouble(), it.horizontal.toDouble(), it.vertical.toDouble()) }))
    }.toString()

    fun decode(text: String): CreationOrder {
        val json = JSONObject(text)
        val session = json.getString("session")
        val sources = json.getJSONArray("sources")
        val order = json.getJSONArray("order").let { values -> List(values.length(), values::getInt) }
        return if (json.getString("type") == "gif") CreationGifOrder(
            session,
            CreationGifRequest(sources.map { uri, modified, added -> CreationGifSource(uri, modified, added) }, json.getInt("timing")),
            order,
        ) else {
            val crops = json.getJSONArray("crops")
            fun crop(at: Int) = crops.getDouble(at).toFloat()
            CreationCollageOrder(
                session,
                sources.map { uri, modified, added -> CreationCollageSource(uri, modified, added) },
                CreationCollageLayout(
                    CreationCollageTemplate.valueOf(json.getString("template")), order,
                    List(crops.length() / 3) { CreationCollageCrop(crop(it * 3), crop(it * 3 + 1), crop(it * 3 + 2)) },
                ),
            )
        }
    }

    fun encode(request: MemoryVideoRequest): String = JSONObject()
        .put("sources", sources(request.sources.map { Triple(it.uri, it.expectedGeneration, it.expectedGenerationAdded) }))
        .put("seconds", request.secondsPerPhoto).put("music", request.music?.toString()).toString()

    fun decodeMemoryVideo(text: String): MemoryVideoRequest {
        val json = JSONObject(text)
        return MemoryVideoRequest(
            json.getJSONArray("sources").map { uri, modified, added -> MemoryVideoSource(uri, modified, added) },
            json.getInt("seconds"),
            json.optString("music").takeIf { it.isNotEmpty() }?.let(Uri::parse),
        )
    }

    private fun sources(values: List<Triple<Uri, Long?, Long?>>) = JSONArray().apply {
        values.forEach { (uri, modified, added) ->
            put(JSONObject().put("uri", uri.toString()).put("modified", modified).put("added", added))
        }
    }

    private fun <T> JSONArray.map(make: (Uri, Long?, Long?) -> T): List<T> = List(length()) { at ->
        val source = getJSONObject(at)
        fun generation(name: String) = if (source.has(name)) source.getLong(name) else null
        make(Uri.parse(source.getString("uri")), generation("modified"), generation("added"))
    }
}
