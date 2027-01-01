package com.librestatic.lightforge.feature.places

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import java.util.Locale

/**
 * What cities, regions and countries are called in the language the app shows.
 *
 * The bundled city list keeps its English names: they are the identity of a place (row ids, grouping), so
 * nothing stored or grouped depends on the language. Only what is shown goes through here.
 *
 * Countries come from the platform's own locale data by country code. Cities and regions come from
 * [LocalizedCityNames]; one that is not listed there keeps its bundled name.
 */
data class PlaceNames(val locale: Locale) {
    private val language: String get() = locale.language

    fun city(city: OfflineGazetteer.CityEntry): String =
        LocalizedCityNames.city(city.name, city.countryCode, locale) ?: city.name

    fun region(city: OfflineGazetteer.CityEntry): String =
        LocalizedCityNames.region(city.admin1, city.countryCode, locale) ?: city.admin1

    fun country(city: OfflineGazetteer.CityEntry): String {
        if (language == Locale.ENGLISH.language) return city.country
        val name = runCatching {
            Locale.Builder().setRegion(city.countryCode).build().getDisplayCountry(locale)
        }.getOrNull()
        return name?.takeUnless { it.isBlank() || it == city.countryCode } ?: city.country
    }

    /** "Catalonia, Spain" under a city; just the country when the region says nothing new. */
    fun regionAndCountry(city: OfflineGazetteer.CityEntry): String {
        val region = region(city)
        return if (region.isBlank() || city.admin1 == city.name || region == city(city)) country(city)
        else "$region, ${country(city)}"
    }

    companion object {
        /** The languages the app is translated to; keep in step with res/xml/locales_config.xml. */
        private val AppLanguages = setOf("en", "es", "fr", "pt", "it", "de")

        val English = PlaceNames(Locale.ENGLISH)

        /** The first of the person's languages the app is translated to, as for its texts; English when there is none. */
        fun of(locales: List<Locale>): PlaceNames =
            locales.firstOrNull { it.language in AppLanguages }?.let(::PlaceNames) ?: English

        fun of(configuration: android.content.res.Configuration): PlaceNames =
            of(List(configuration.locales.size()) { configuration.locales[it] })
    }
}

/** Follows the app language: a language change gives new names on the next composition. */
@Composable
fun rememberPlaceNames(): PlaceNames {
    val configuration = LocalConfiguration.current
    return remember(configuration) { PlaceNames.of(configuration) }
}
