package eu.kanade.tachiyomi.animeextension.all.animetrackerrecs

enum class ListMode(val label: String) {
    FOR_YOU("For you"),
    SIMILAR("Similar to the title you type"),
    TRENDING("Trending"),
    POPULAR_SEASON("Popular this season"),
    TOP_RATED("Top rated"),
    UPCOMING("Upcoming"),
    SEARCH("Search / browse"),
}

/** Sort choices; null value = the list's own order. Values are AniList MediaSort. */
val SORTS = listOf(
    "Default for the list" to null,
    "Best match" to "SEARCH_MATCH",
    "Popularity" to "POPULARITY_DESC",
    "Trending" to "TRENDING_DESC",
    "Highest rated" to "SCORE_DESC",
    "Newest" to "START_DATE_DESC",
    "Oldest" to "START_DATE",
    "Most favourited" to "FAVOURITES_DESC",
)

data class Query(
    val mode: ListMode = ListMode.FOR_YOU,
    val sort: String? = null,
    val text: String = "",
    /** Keys of [FORMATS]; empty = any. */
    val formats: Set<String> = emptySet(),
    val statuses: Set<String> = emptySet(),
    val includeGenres: Set<String> = emptySet(),
    val excludeGenres: Set<String> = emptySet(),
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
    val minRating: Int? = null,
    val adult: Boolean = false,
    val hideListed: Boolean = true,
) {
    /** AniList MediaFormat values selected by [formats]. */
    val formatValues: List<String> get() = FORMATS.filter { it.first in formats }.flatMap { it.third }

    /** Applied locally to recommendation lists, so they obey the same filters the browse lists send to AniList. */
    fun matches(r: AnimeRec): Boolean {
        if (r.isAdult != adult) return false
        if (formats.isNotEmpty() && r.format != null && r.format !in formatValues) return false
        if (statuses.isNotEmpty() && r.status != null && r.status !in statuses) return false
        r.year?.let { y ->
            if (yearFrom != null && y < yearFrom) return false
            if (yearTo != null && y > yearTo) return false
        }
        if (minRating != null && (r.rating ?: 0.0) < minRating) return false
        if (includeGenres.any { it !in r.genres }) return false
        if (excludeGenres.any { it in r.genres }) return false
        return true
    }
}
