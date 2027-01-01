package com.librestatic.lightforge.core.search

/** Stable search concepts used by localized suggestions and recognition routing. */
enum class SearchConcept(internal val canonicalTerm: String? = null) {
    Me("me"),
    People("person"),
    Image,
    Video,
    Dog("dog"),
    Cat("cat"),
    Beach("beach"),
    Mountain("mountain"),
    City("city"),
    Rain("rain"),
    Document("document"),
    Screenshot("screenshot"),
    Camera("camera"),
    Landscape("landscape"),
    Food("food"),
}

/**
 * Maps user-facing search vocabulary to stable English concepts.
 *
 * Stored ML/AppSearch labels intentionally remain locale-independent. Aliases cover the
 * application's supported locales (English, Spanish, French, Portuguese, Italian, German)
 * and are normalized before lookup, so accents and case do not affect matching.
 */
object SearchVocabulary {
    private val aliases: Map<String, SearchConcept> = buildMap {
        register(SearchConcept.Me, "me", "yo", "moi", "eu", "io", "ich")
        register(
            SearchConcept.People,
            "person", "people", "face", "faces",
            "persona", "personas", "cara", "caras", "rostro", "rostros",
            "personne", "personnes", "visage", "visages",
            "pessoa", "pessoas", "rosto", "rostos",
            "persone", "volto", "volti",
            "Person", "Personen", "Gesicht", "Gesichter",
        )
        register(SearchConcept.Image, "image", "images", "photo", "photos", "foto", "fotos", "imagen", "imágenes")
        register(SearchConcept.Video, "video", "videos", "vídeo", "vídeos")
        register(
            SearchConcept.Dog,
            "dog", "dogs", "puppy", "puppies",
            "perro", "perros", "chien", "chiens", "cão", "cães",
            "cane", "cani", "Hund", "Hunde",
            "perra", "perras", "perrito", "perritos", "perrita", "perritas",
            "cachorro", "cachorros", "cachorra", "cachorras", "cachorrinho", "cachorrinhos", "cachorrinha", "cachorrinhas",
            "cadela", "cadelas", "chienne", "chiennes", "chiot", "chiots",
            "cucciolo", "cuccioli", "cagnolino", "cagnolini", "cagnolina", "cagnoline",
            "Hündin", "Hündinnen", "Hündchen", "Welpe", "Welpen",
        )
        register(
            SearchConcept.Cat,
            "cat", "cats", "kitten", "kittens",
            "gato", "gatos", "chat", "chats", "gatto", "gatti", "Katze", "Katzen",
            "gata", "gatas", "gatito", "gatitos", "gatita", "gatitas", "gatinho", "gatinhos", "gatinha", "gatinhas",
            "chatte", "chattes", "chaton", "chatons", "gatta", "gatte", "gattino", "gattini", "gattina", "gattine",
            "Kätzchen", "Kater",
        )
        register(SearchConcept.Beach, "beach", "beaches", "coast", "coasts", "playa", "playas", "costa", "costas", "côte", "côtes", "Küste", "Küsten")
        register(SearchConcept.Mountain, "mountain", "mountains", "montaña", "montañas", "montagne", "montagnes", "montanha", "montanhas", "montagna", "montagne", "Berg", "Berge")
        register(SearchConcept.City, "city", "cities", "ciudad", "ciudades", "ville", "villes", "cidade", "cidades", "città", "Stadt", "Städte")
        register(SearchConcept.Rain, "rain", "rains", "lluvia", "lluvias", "pluie", "pluies", "chuva", "chuvas", "pioggia", "piogge", "Regen")
        register(
            SearchConcept.Document,
            "document", "documents", "documento", "documentos", "documenti", "Dokument", "Dokumente",
        )
        register(
            SearchConcept.Screenshot,
            "screenshot", "screenshots", "screen shot", "screen shots",
            "captura", "capturas", "captura de pantalla", "capturas de pantalla", "pantallazo", "pantallazos",
            "capture d’écran", "captures d’écran", "captura de tela", "capturas de tela",
            "schermata", "schermate", "Bildschirmfoto", "Bildschirmfotos",
        )
        register(SearchConcept.Camera, "camera", "cámara", "câmera", "appareil photo", "fotocamera", "Kamera")
        register(
            SearchConcept.Landscape,
            "landscape", "landscapes", "paisaje", "paisajes", "paysage", "paysages",
            "paisagem", "paisagens", "paesaggio", "paesaggi", "Landschaft", "Landschaften",
        )
        register(SearchConcept.Food, "food", "foods", "comida", "comidas", "cuisine", "cibo", "Essen")
    }

    /**
     * What [raw] as a whole asks for. With a [language], a word that only means an animal in another one ("chat" in
     * English) is an ordinary word; without it, the words of every language count.
     */
    fun resolve(raw: String, language: String? = null): SearchConcept? = conceptOf(SearchTextNormalizer.normalize(raw), language)

    private fun conceptOf(word: String, language: String?): SearchConcept? = aliases[word]?.takeIf {
        language == null || homographLanguages[word]?.equals(language, ignoreCase = true) ?: true
    }

    /** What the word at [index] of a longer query asks for; null inside a name such as "hot dog", which is no animal. */
    internal fun resolveWithin(words: List<String>, index: Int, language: String?): SearchConcept? {
        val concept = conceptOf(words[index], language)?.takeIf { it.isPet } ?: return conceptOf(words[index], language)
        val partOfName = notAnimals.any { name ->
            name.indices.any { at ->
                val start = index - at
                name[at] == words[index] && start >= 0 && start + name.size <= words.size && words.subList(start, start + name.size) == name
            }
        }
        return concept.takeUnless { partOfName }
    }

    /** Whether the query asks for [SearchConcept.Dog] or [SearchConcept.Cat] and nothing else. */
    fun petAskedFor(raw: String, language: String?): SearchConcept? = resolve(raw, language)?.takeIf { it.isPet }

    /** Every word for the pet, normalized, except those that mean something else in [language]. */
    fun wordsFor(pet: SearchConcept, language: String): Set<String> = aliases.keys.filterTo(linkedSetOf()) { conceptOf(it, language) == pet }

    /**
     * The typed word and the forms of it a person may have written instead, normalized: "perro" also gives
     * "perros" and "perrito". Words of the same concept in other languages are left out, because they were not asked for.
     */
    fun spellings(raw: String): Set<String> {
        val typed = SearchTextNormalizer.normalize(raw)
        if (typed.isEmpty()) return emptySet()
        val concept = aliases[typed] ?: return setOf(typed)
        return aliases.filterValues { it == concept }.keys.filterTo(linkedSetOf(typed)) { alias ->
            val shared = alias.commonPrefixWith(typed).length
            shared >= MinSharedStem && shared >= minOf(alias.length, typed.length) - 1
        }
    }

    /**
     * The pets a query of several words names ("my dog at the beach"). "Chat" and "cane" are ordinary words
     * in other languages, so they only count in the [language] where they mean the animal, and a "hot dog" is food.
     */
    fun petsNamedIn(raw: String, language: String): Set<SearchConcept> {
        val words = SearchTextNormalizer.normalize(raw).split(' ')
        return words.indices.mapNotNullTo(linkedSetOf()) { index -> resolveWithin(words, index, language)?.takeIf { it.isPet } }
    }

    private val SearchConcept.isPet get() = this == SearchConcept.Dog || this == SearchConcept.Cat

    /** Names of food and other animals that contain a word for a pet, normalized. */
    private val notAnimals: List<List<String>> = listOf(
        "hot dog", "hot dogs", "corn dog", "corn dogs", "chili dog", "chili dogs", "prairie dog", "prairie dogs",
        "perro caliente", "perros calientes", "perrito caliente", "perritos calientes", "pez gato", "peces gato",
        "cachorro quente", "cachorros quentes", "peixe gato", "peixes gato",
        "chien chaud", "chiens chauds", "poisson chat", "poissons chats", "pesce gatto", "pesci gatto",
    ).map { it.split(' ') }

    private val homographLanguages = mapOf("chat" to "fr", "chats" to "fr", "cane" to "it")
    private const val MinSharedStem = 3

    private fun MutableMap<String, SearchConcept>.register(concept: SearchConcept, vararg values: String) {
        values.forEach { value ->
            val normalized = SearchTextNormalizer.normalize(value)
            val previous = put(normalized, concept)
            check(previous == null || previous == concept) {
                "Search alias '$normalized' maps to both $previous and $concept"
            }
        }
    }
}
