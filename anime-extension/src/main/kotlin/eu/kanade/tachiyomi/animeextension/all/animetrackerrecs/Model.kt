package eu.kanade.tachiyomi.animeextension.all.animetrackerrecs

/** One anime from AniList. Independent of the app's SAnime so the logic is testable. */
class AnimeRec(
    val alId: Int,
    var title: String = "",
    var altTitles: List<String> = emptyList(),
    var cover: String? = null,
    var banner: String? = null,
    /** AniList community average, 0-100. Never the user's own score. */
    var rating: Double? = null,
    var format: String? = null, // TV, TV_SHORT, MOVIE, OVA, ONA, SPECIAL, MUSIC
    var status: String? = null, // RELEASING, FINISHED, NOT_YET_RELEASED, CANCELLED, HIATUS
    var year: Int? = null,
    var isAdult: Boolean = false,
    var genres: Set<String> = emptySet(),
    var studios: List<String> = emptyList(),
    var description: String? = null,
    var episodes: Int? = null,
    /** Number of the next episode to air, when AniList has a schedule. */
    var nextEpisode: Int? = null,
) {
    val url: String get() = "/al/$alId"

    // ---- scoring (filled by the ranker)
    var raw = 0.0
    var votes = 0
    val because = LinkedHashSet<String>()
    var score = 0.0

    fun mergeFrom(o: AnimeRec) {
        if (title.isBlank()) title = o.title
        if (cover == null) cover = o.cover
        if (rating == null) rating = o.rating
        raw += o.raw
        votes += o.votes
        because += o.because
    }
}

/** Genres AniList knows. [adult] ones only appear when the content setting is 18+. */
class Genre(val name: String, val adult: Boolean = false)

val GENRES = listOf(
    "Action", "Adventure", "Comedy", "Drama", "Ecchi", "Fantasy", "Horror", "Mahou Shoujo", "Mecha",
    "Music", "Mystery", "Psychological", "Romance", "Sci-Fi", "Slice of Life", "Sports", "Supernatural", "Thriller",
).map { Genre(it) } + Genre("Hentai", adult = true)

/** Filter value -> (label, AniList MediaFormat values). */
val FORMATS = listOf(
    Triple("tv", "TV", listOf("TV", "TV_SHORT")),
    Triple("movie", "Movie", listOf("MOVIE")),
    Triple("ova", "OVA", listOf("OVA")),
    Triple("ona", "ONA", listOf("ONA")),
    Triple("special", "Special", listOf("SPECIAL")),
)

val STATUSES = listOf(
    "RELEASING" to "Releasing",
    "FINISHED" to "Finished",
    "NOT_YET_RELEASED" to "Not yet released",
    "HIATUS" to "Hiatus",
    "CANCELLED" to "Cancelled",
)

/** The content setting. */
enum class ContentMode(val key: String, val label: String, val adult: Boolean) {
    SFW("sfw", "SFW", false),
    ADULT("adult", "18+ only", true),
    ;

    companion object {
        fun of(key: String?) = values().firstOrNull { it.key == key } ?: SFW
    }
}

/** Settings the logic needs. Implemented over SharedPreferences by the source. */
interface Settings {
    val aniListUser: String
    val titleLanguage: String // "en" | "romaji" | "native"
    val adult: Boolean
    val hideListed: Boolean
    val seedCount: Int
}
