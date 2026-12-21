package eu.kanade.tachiyomi.extension.all.trackerrecs

/** One title, from either tracker. Independent of the app's SManga so the logic is testable. */
class Rec(
    var mbId: Int? = null,
    var alId: Int? = null,
    var title: String = "",
    var altTitles: List<String> = emptyList(),
    var cover: String? = null,
    /** Community rating 0–100 (MangaBaka meta rating, else AniList average). Never the user's own score. */
    var rating: Double? = null,
    var alRating: Double? = null,
    var type: String? = null, // manga, manhwa, manhua, novel, oel, other
    var status: String? = null, // releasing, completed, hiatus, cancelled, upcoming, unknown
    var year: Int? = null,
    var contentRating: String? = null, // safe, suggestive, erotica, pornographic
    var genres: Set<String> = emptySet(),
    /** False when the API response carried no genre data (lean MangaBaka results). */
    var genresKnown: Boolean = false,
    var authors: List<String> = emptyList(),
    var artists: List<String> = emptyList(),
    var description: String? = null,
    var chapters: Int? = null,
    var muId: String? = null, // MangaUpdates series id (base36)
    var startDate: String? = null,
    var endDate: String? = null,
) {
    /** Candidates are merged on the AniList id when known, so the same title from both trackers counts once. */
    val key: String get() = alId?.let { "al:$it" } ?: "mb:$mbId"

    val url: String get() = mbId?.let { "/manga/$it" } ?: "/al/$alId"

    // ---- scoring (filled by the recommender)
    var mbScore = 0.0
    var alRaw = 0.0
    var alVotes = 0
    val because = LinkedHashSet<String>()
    val reasons = LinkedHashSet<String>()
    var score = 0.0

    fun mergeFrom(o: Rec) {
        if (mbId == null) mbId = o.mbId
        if (alId == null) alId = o.alId
        if (title.isBlank()) title = o.title
        if (altTitles.isEmpty()) altTitles = o.altTitles
        if (cover == null) cover = o.cover
        if (rating == null) rating = o.rating
        if (alRating == null) alRating = o.alRating
        if (type == null) type = o.type
        if (status == null) status = o.status
        if (year == null) year = o.year
        if (contentRating == null) contentRating = o.contentRating
        if (!genresKnown && o.genresKnown) {
            genres = o.genres
            genresKnown = true
        }
        if (authors.isEmpty()) authors = o.authors
        if (chapters == null) chapters = o.chapters
        if (muId == null) muId = o.muId
        if (startDate == null) startDate = o.startDate
        if (endDate == null) endDate = o.endDate
        mbScore = maxOf(mbScore, o.mbScore)
        alRaw += o.alRaw
        alVotes += o.alVotes
        because += o.because
        reasons += o.reasons
    }
}

/**
 * A genre in the filter. MangaBaka filters by tag id; AniList candidates are matched by name
 * against their genres + tags. [nsfw] genres only appear when pornographic titles are allowed.
 */
class Genre(val name: String, val mbTagId: Int, val aniList: Set<String>, val nsfw: Boolean = false)

/** Tag ids looked up from MangaBaka's /v1/tags (Dec 2026). Ids are stable database keys. */
val GENRES = listOf(
    Genre("Action", 39, setOf("Action")),
    Genre("Adventure", 37, setOf("Adventure")),
    Genre("Comedy", 6, setOf("Comedy")),
    Genre("Drama", 31, setOf("Drama")),
    Genre("Fantasy", 36, setOf("Fantasy")),
    Genre("Horror", 44, setOf("Horror")),
    Genre("Mystery", 32, setOf("Mystery")),
    Genre("Psychological", 18, setOf("Psychological")),
    Genre("Romance", 9, setOf("Romance")),
    Genre("Sci-Fi", 1, setOf("Sci-Fi")),
    Genre("Slice of Life", 7, setOf("Slice of Life")),
    Genre("Supernatural", 22, setOf("Supernatural")),
    Genre("Thriller", 19, setOf("Thriller")),
    Genre("Tragedy", 5, setOf("Tragedy")),
    Genre("Historical", 45, setOf("Historical")),
    Genre("Martial Arts", 29, setOf("Martial Arts")),
    Genre("Sports", 30, setOf("Sports")),
    Genre("Music", 27, setOf("Music")),
    Genre("Mecha", 11, setOf("Mecha")),
    Genre("Mahou Shoujo", 17, setOf("Mahou Shoujo")),
    Genre("Isekai", 94, setOf("Isekai")),
    Genre("Reincarnation", 126, setOf("Reincarnation")),
    Genre("School Life", 42, setOf("School", "School Life")),
    Genre("Iyashikei", 346, setOf("Iyashikei")),
    Genre("Harem", 20, setOf("Female Harem", "Male Harem", "Harem")),
    Genre("Boys Love", 180, setOf("Boys' Love", "Boys Love")),
    Genre("Girls Love", 4, setOf("Yuri", "Girls Love")),
    Genre("Shounen", 38, setOf("Shounen")),
    Genre("Seinen", 8, setOf("Seinen")),
    Genre("Shoujo", 40, setOf("Shoujo")),
    Genre("Josei", 43, setOf("Josei")),
    Genre("Ecchi", 21, setOf("Ecchi")),
    Genre("Smut", 41, setOf("Smut")),
    Genre("Hentai", 10, setOf("Hentai"), nsfw = true),
    Genre("Adult", 46, setOf("Adult")),
)

val TYPES = listOf(
    "manga" to "Manga",
    "manhwa" to "Manhwa",
    "manhua" to "Manhua",
    "oel" to "OEL / Western",
    "novel" to "Novel",
    "other" to "Other",
)

val STATUSES = listOf(
    "releasing" to "Releasing",
    "completed" to "Completed",
    "hiatus" to "Hiatus",
    "cancelled" to "Cancelled",
    "upcoming" to "Upcoming",
)

val SAFE_RATINGS = listOf("safe", "suggestive")

/** The content setting: which content ratings ever show up. */
enum class ContentMode(val key: String, val label: String, val ratings: List<String>) {
    SFW("sfw", "SFW (safe, suggestive, erotica)", listOf("safe", "suggestive", "erotica")),
    NSFW("nsfw", "NSFW only (pornographic)", listOf("pornographic")),
    ;

    companion object {
        fun of(key: String?) = values().firstOrNull { it.key == key } ?: SFW
    }
}
val ALL_RATINGS = listOf("safe", "suggestive", "erotica", "pornographic")
