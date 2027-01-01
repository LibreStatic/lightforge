package com.librestatic.lightforge.feature.places

import java.util.Locale

/**
 * Names of the bundled cities (and their regions) in the app's languages: about 70 places, some 6 KB.
 *
 * Origin: the name:es, name:fr, name:pt, name:it and name:de labels of the bundled world map
 * (assets/places/basemap/world-z5.pmtiles, (c) OpenStreetMap contributors, ODbL), checked by hand against common
 * usage; regions and the native spelling of South American names were added by hand. Portuguese is Brazilian, like the
 * app's texts, with the names that differ in Portugal in [PortugalCities].
 *
 * A dash means the name is the same as the bundled English one. A place that is not listed is written the same way
 * in every language, or has no common translated name. English always shows the bundled names.
 */
internal object LocalizedCityNames {
    private val Columns = listOf("es", "fr", "pt", "it", "de")

    /** English name, country code | es | fr | pt | it | de */
    private val Cities = table(
        """
        Mexico City,MX|Ciudad de México|Mexico|Cidade do México|Città del Messico|Mexiko-Stadt
        New York,US|Nueva York|-|Nova York|-|-
        Los Angeles,US|Los Ángeles|-|-|-|-
        San Francisco,US|-|-|São Francisco|-|-
        Sao Paulo,BR|São Paulo|São Paulo|São Paulo|San Paolo|São Paulo
        Rio de Janeiro,BR|Río de Janeiro|-|-|-|-
        Brasilia,BR|-|-|Brasília|-|Brasília
        Santiago,CL|-|-|-|Santiago del Cile|-
        Montevideo,UY|-|-|Montevidéu|-|-
        Ushuaia,AR|-|Ushuaïa|-|-|-
        London,GB|Londres|Londres|Londres|Londra|-
        Paris,FR|París|-|-|Parigi|-
        Barcelona,ES|-|Barcelone|-|Barcellona|-
        Rome,IT|Roma|-|Roma|Roma|Rom
        Milan,IT|Milán|-|Milão|Milano|Mailand
        Berlin,DE|Berlín|-|Berlim|Berlino|-
        Munich,DE|Múnich|-|Munique|Monaco di Baviera|München
        Amsterdam,NL|Ámsterdam|-|Amsterdã|-|-
        Vienna,AT|Viena|Vienne|Viena|-|Wien
        Lisbon,PT|Lisboa|Lisbonne|Lisboa|Lisbona|Lissabon
        Athens,GR|Atenas|Athènes|Atenas|Atene|Athen
        Stockholm,SE|Estocolmo|-|Estocolmo|Stoccolma|-
        Copenhagen,DK|Copenhague|Copenhague|Copenhague|Copenaghen|Kopenhagen
        Helsinki,FI|-|-|Helsinque|-|-
        Dublin,IE|Dublín|-|-|Dublino|-
        Brussels,BE|Bruselas|Bruxelles|Bruxelas|Bruxelles|Brüssel
        Zurich,CH|Zúrich|-|Zurique|Zurigo|Zürich
        Prague,CZ|Praga|-|Praga|Praga|Prag
        Warsaw,PL|Varsovia|Varsovie|Varsóvia|Varsavia|Warschau
        Tokyo,JP|Tokio|-|Tóquio|-|Tokio
        Seoul,KR|Seúl|Séoul|Seul|Seul|-
        Beijing,CN|Pekín|Pékin|Pequim|Pechino|Peking
        Shanghai,CN|Shanghái|-|Xangai|-|-
        Hong Kong,CN|-|-|-|-|Hongkong
        Singapore,SG|Singapur|Singapour|Singapura|-|Singapur
        Mumbai,IN|Bombay|-|-|-|-
        Istanbul,TR|Estambul|-|Istambul|-|-
        Dubai,AE|Dubái|Dubaï|-|-|-
        Cairo,EG|El Cairo|Le Caire|-|Il Cairo|Kairo
        Nairobi,KE|-|-|Nairóbi|-|-
        Cape Town,ZA|Ciudad del Cabo|Le Cap|Cidade do Cabo|Città del Capo|Kapstadt
        Johannesburg,ZA|Johannesburgo|-|Joanesburgo|-|-
        Marrakech,MA|-|-|-|-|Marrakesch
        Sydney,AU|Sídney|-|-|-|-
        """,
    )

    /** Names used in Portugal where they differ from the Brazilian ones above. */
    private val PortugalCities = mapOf(
        "New York,US" to "Nova Iorque",
        "Montevideo,UY" to "Montevideu",
        "Amsterdam,NL" to "Amesterdão",
        "Copenhagen,DK" to "Copenhaga",
        "Helsinki,FI" to "Helsínquia",
        "Bangkok,TH" to "Banguecoque",
        "Nairobi,KE" to "Nairobi",
        "Marrakech,MA" to "Marraquexe",
    )

    /** Same layout as [Cities]. A region named like a listed city (New York, Zurich) uses that row. */
    private val Regions = table(
        """
        Buenos Aires F.D.,AR|Ciudad de Buenos Aires|Buenos Aires|Buenos Aires|Buenos Aires|Buenos Aires
        Ciudad de Mexico,MX|Ciudad de México|Mexico|Cidade do México|Città del Messico|Mexiko-Stadt
        California,US|-|Californie|Califórnia|-|Kalifornien
        Florida,US|-|Floride|Flórida|-|-
        District of Columbia,US|Distrito de Columbia|District de Columbia|Distrito de Colúmbia|Distretto di Columbia|-
        England,GB|Inglaterra|Angleterre|Inglaterra|Inghilterra|-
        Ile-de-France,FR|Isla de Francia|Île-de-France|Ilha de França|Île-de-France|Île-de-France
        Catalonia,ES|Cataluña|Catalogne|Catalunha|Catalogna|Katalonien
        Lazio,IT|Lacio|Latium|Lácio|-|Latium
        Lombardy,IT|Lombardía|Lombardie|Lombardia|Lombardia|Lombardei
        Bavaria,DE|Baviera|Bavière|Baviera|Baviera|Bayern
        North Holland,NL|Holanda Septentrional|Hollande-Septentrionale|Holanda do Norte|Olanda Settentrionale|Nordholland
        Attica,GR|Ática|Attique|Ática|-|Attika
        Capital Region,DK|Hovedstaden|Hovedstaden|Hovedstaden|Hovedstaden|Hovedstaden
        Brussels-Capital,BE|Bruselas-Capital|Bruxelles-Capitale|Bruxelas-Capital|Bruxelles-Capitale|Brüssel-Hauptstadt
        Masovian,PL|Mazovia|Mazovie|Mazóvia|Masovia|Masowien
        New South Wales,AU|Nueva Gales del Sur|Nouvelle-Galles du Sud|Nova Gales do Sul|Nuovo Galles del Sud|-
        Western Cape,ZA|Cabo Occidental|Cap-Occidental|Cabo Ocidental|Capo Occidentale|Westkap
        """,
    )

    /** The bundled list writes these without accents; every language but English shows the local spelling. */
    private val NativeSpelling = mapOf(
        "Cordoba,AR" to "Córdoba",
        "Tucuman,AR" to "Tucumán",
        "Puerto Iguazu,AR" to "Puerto Iguazú",
        "Jose C. Paz,AR" to "José C. Paz",
        "Vicente Lopez,AR" to "Vicente López",
        "San Martin,AR" to "San Martín",
        "Moron,AR" to "Morón",
        "Lujan,AR" to "Luján",
        "Zarate,AR" to "Zárate",
        "Lanus,AR" to "Lanús",
        "Junin,AR" to "Junín",
        "San Nicolas de los Arroyos,AR" to "San Nicolás de los Arroyos",
        "Olavarria,AR" to "Olavarría",
        "Bahia Blanca,AR" to "Bahía Blanca",
        "Rio Cuarto,AR" to "Río Cuarto",
        "Parana,AR" to "Paraná",
        "Gualeguaychu,AR" to "Gualeguaychú",
        "Neuquen,AR" to "Neuquén",
        "Rio Gallegos,AR" to "Río Gallegos",
        "Entre Rios,AR" to "Entre Ríos",
        "Rio Negro,AR" to "Río Negro",
        "Valparaiso,CL" to "Valparaíso",
        "Region Metropolitana,CL" to "Región Metropolitana",
        "Ceara,BR" to "Ceará",
    )

    /** Every "name,country code" listed, so a test can check each one is still in the bundled list. */
    internal val keys: Set<String> get() = Cities.keys + Regions.keys + NativeSpelling.keys + PortugalCities.keys

    fun city(name: String, countryCode: String, locale: Locale): String? {
        val key = "$name,$countryCode"
        if (locale.language == "pt" && locale.country == "PT") PortugalCities[key]?.let { return it }
        return lookup(Cities, key, locale)
    }

    fun region(name: String, countryCode: String, locale: Locale): String? {
        val key = "$name,$countryCode"
        return if (key in Regions) lookup(Regions, key, locale) else city(name, countryCode, locale)
    }

    private fun lookup(names: Map<String, List<String>>, key: String, locale: Locale): String? {
        val column = Columns.indexOf(locale.language)
        if (column < 0) return null
        return names[key]?.get(column)?.takeIf { it != "-" } ?: NativeSpelling[key]
    }

    private fun table(rows: String): Map<String, List<String>> =
        rows.trimIndent().lines().filter { it.isNotBlank() }.associate { row ->
            val cells = row.trim().split('|')
            require(cells.size == Columns.size + 1) { "Bad row: $row" }
            cells.first() to cells.drop(1)
        }
}
