package eu.kanade.tachiyomi.extension.all.trackerrecs

/** What the user asked for, independent of the app's Filter classes. */
enum class ListMode(val label: String) {
    SEARCH("Search / browse"),
    FOR_YOU("For you (both trackers)"),
    SIMILAR("Similar to the title you type"),
    TRENDING_7D("Trending this week"),
    TRENDING_30D("Trending this month"),
    RISING("Rising in libraries"),
    HIDDEN_GEMS("Hidden gems"),
    TOP_RATED("Top rated"),
    POPULAR("Most popular"),
    NEWEST("Newest"),
}

/** Sort for [ListMode.SEARCH]; values are MangaBaka's sort_by. */
val SORTS = listOf(
    "Best match" to "relevance_desc",
    "Highest rated" to "score_desc",
    "Most popular" to "popularity_asc",
    "Trending (7 days)" to "trending_7d",
    "Trending (30 days)" to "trending_30d",
    "Newest" to "published_start_date_desc",
    "Oldest" to "published_start_date_asc",
    "Recently updated" to "latest",
)

data class Query(
    val mode: ListMode = ListMode.FOR_YOU,
    val sort: String = "relevance_desc",
    val text: String = "",
    val types: Set<String> = DEFAULT_TYPES,
    val statuses: Set<String> = emptySet(),
    val includeGenres: List<Genre> = emptyList(),
    val excludeGenres: List<Genre> = emptyList(),
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
    val minRating: Int? = null,
    val contentRatings: List<String> = SAFE_RATINGS,
    val hideListed: Boolean = true,
    val useMangaBaka: Boolean = true,
    val useAniList: Boolean = true,
) {
    /** Applied locally to everything, so AniList-only titles obey the same filters MangaBaka applies server-side. */
    fun matches(r: Rec): Boolean {
        if (types.isNotEmpty() && types.size < TYPES.size && r.type != null && r.type !in types) return false
        if (statuses.isNotEmpty() && r.status != null && r.status !in statuses) return false
        if (r.contentRating != null && r.contentRating !in contentRatings) return false
        r.year?.let { y ->
            if (yearFrom != null && y < yearFrom) return false
            if (yearTo != null && y > yearTo) return false
        }
        if (minRating != null && (r.rating ?: r.alRating ?: 0.0) < minRating) return false
        if (r.genresKnown) {
            if (includeGenres.any { g -> !r.has(g) }) return false
            if (excludeGenres.any { g -> r.has(g) }) return false
        }
        return true
    }

    private fun Rec.has(g: Genre) = g.name in genres || g.aniList.any { it in genres }

    companion object {
        /** Novels can't be read in a manga reader, so they're off unless ticked. */
        val DEFAULT_TYPES = TYPES.map { it.first }.filter { it != "novel" }.toSet()
    }
}

/** Settings the logic needs. Implemented over SharedPreferences by the source. */
interface Settings {
    val mangaBakaToken: String
    val aniListUser: String
    val useMangaBaka: Boolean
    val useAniList: Boolean
    /** Content ratings allowed by the content setting; see [ContentMode]. */
    val allowedRatings: List<String>
    val titleLanguage: String // "en" | "romaji" | "native"
    val hideListed: Boolean
    val seedCount: Int
}
