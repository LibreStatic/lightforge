package com.librestatic.lightforge

import android.content.Context
import com.librestatic.lightforge.feature.places.PlaceNames
import com.librestatic.lightforge.feature.places.R as PlacesR

/** How places are named in the language the app shows: the names, and the "Near %1$s" text around one. */
internal data class PlaceWording(val names: PlaceNames, val near: String) {
    companion object {
        fun of(context: Context) =
            PlaceWording(PlaceNames.of(context.resources.configuration), context.getString(PlacesR.string.places_place_near))
    }
}
