package eu.kanade.tachiyomi.extension.all.trackerrecs

/** What the user asked for, independent of the app's Filter classes. */
enum class ListMode(val label: String) {
    FOR_YOU("For you"),
    SEARCH("All titles"),
    SIMILAR("Similar to the title you search"),
    RISING("Being added to libraries fast (20 titles)"),
    HIDDEN_GEMS("Hidden gems (20 titles)"),

    /** The app's Latest tab. In the filter this is "All titles" sorted by "Popular this week". */
    TRENDING_7D("Popular this week"),
    ;

    companion object {
        /** Where titles come from. The order they are shown in is up to [SORTS]. */
        val OFFERED = values().filter { it != TRENDING_7D }
    }
}

/**
 * Values are MangaBaka's sort_by; [sortRecs] does the same for the lists built on the device.
 * The [TRENDS] need [sortByTrend] on the device.
 */
val SORTS = listOf(
    "Best match (default)" to "relevance_desc",
    "Highest community score" to "score_desc",
    "Most popular of all time" to "popularity_asc",
    "Popular this week" to "trending_7d",
    "Popular this month" to "trending_30d",
    "Newest" to "published_start_date_desc",
    "Oldest" to "published_start_date_asc",
    "Recently updated" to "latest",
)

/** Sort value to the number of days it looks back. */
val TRENDS = mapOf("trending_7d" to 7, "trending_30d" to 30)

/** Same orders as [SORTS], for lists we rank ourselves. "Best match" keeps the recommendation order. */
fun sortRecs(recs: List<Rec>, sort: String): List<Rec> = when (sort) {
    "score_desc" -> recs.sortedByDescending { it.rating ?: it.alRating ?: 0.0 }
    "popularity_asc" -> byPopularity(recs)
    "published_start_date_desc" -> recs.sortedByDescending { it.startDate ?: it.year?.toString() ?: "" }
    "published_start_date_asc" -> recs.sortedBy { it.startDate ?: it.year?.toString() ?: "9999" }
    "latest" -> recs.sortedByDescending { it.updatedAt ?: "" }
    else -> recs
}

/**
 * The trackers measure popularity differently (rank vs. number of users), so each title is placed by
 * how far up its own tracker's order it is.
 */
private fun byPopularity(recs: List<Rec>): List<Rec> {
    val place = HashMap<Rec, Double>()
    fun place(group: List<Rec>) = group.forEachIndexed { i, r -> place[r] = i.toDouble() / group.size }
    place(recs.filter { it.alPopularity != null }.sortedByDescending { it.alPopularity })
    place(recs.filter { it.alPopularity == null && it.popularityRank != null }.sortedBy { it.popularityRank })
    return recs.sortedBy { place[it] ?: 1.0 }
}

/**
 * Most new readers first. [gained] = AniList id to readers gained in the period; titles without it go by how
 * far they climbed on MangaBaka. Titles neither tracker has history for keep their order, at the end.
 */
fun sortByTrend(recs: List<Rec>, days: Int, gained: Map<Int, Int>): List<Rec> {
    // Moving from rank 100 to 50 takes far more readers than from 10100 to 10050
    fun climb(r: Rec): Double? {
        val before = (if (days <= 7) r.rankWeekAgo else r.rankMonthAgo)?.takeIf { it > 0 } ?: return null
        return 1.0 / (r.popularityRank?.takeIf { it > 0 } ?: return null) - 1.0 / before
    }
    val place = HashMap<Rec, Double>()
    fun place(group: List<Rec>) = group.forEachIndexed { i, r -> place[r] = i.toDouble() / group.size }
    val (onAl, rest) = recs.partition { it.alId in gained }
    place(onAl.sortedByDescending { gained[it.alId] })
    place(rest.mapNotNull { r -> climb(r)?.let { r to it } }.sortedByDescending { it.second }.map { it.first })
    return recs.sortedBy { place[it] ?: 1.0 }
}

data class Query(
    val mode: ListMode = ListMode.FOR_YOU,
    val sort: String = "relevance_desc",
    val text: String = "",
    val types: Set<String> = DEFAULT_TYPES,
    val statuses: Set<String> = emptySet(),
    val excludeStatuses: Set<String> = emptySet(),
    val includeGenres: List<Genre> = emptyList(),
    val excludeGenres: List<Genre> = emptyList(),
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
    val minRating: Int? = null,
    val minChapters: Int? = null,
    val contentRatings: List<String> = SAFE_RATINGS,
    val hideListed: Boolean = true,
    val useMangaBaka: Boolean = true,
    val useAniList: Boolean = true,
) {
    val nsfw: Boolean get() = "pornographic" in contentRatings
    val blockedTags: Set<Int> get() = if (nsfw) BLOCKED_TAGS_NSFW else BLOCKED_TAGS

    /**
     * Applied locally to every list built on the device, matching what MangaBaka does server-side.
     * A title with missing data fails any filter that needs that data, rather than slipping through.
     */
    fun matches(r: Rec): Boolean {
        if (types.isNotEmpty() && types.size < TYPES.size && r.type != null && r.type !in types) return false
        if (statuses.isNotEmpty() && r.status !in statuses) return false
        if (r.status in excludeStatuses) return false
        if (r.contentRating !in contentRatings) return false
        if (yearFrom != null && (r.year ?: return false) < yearFrom) return false
        if (yearTo != null && (r.year ?: return false) > yearTo) return false
        if (minRating != null && (r.rating ?: r.alRating ?: 0.0) < minRating) return false
        if (minChapters != null && (r.chapters ?: return false) < minChapters) return false
        val tags = r.tagIds
        // Adult titles are only shown when their tags could be checked against the block list
        if (tags == null && nsfw) return false
        if (tags != null && tags.any { it in blockedTags }) return false
        if ((includeGenres.isNotEmpty() || excludeGenres.isNotEmpty()) && !r.genresKnown) return false
        if (includeGenres.any { g -> !r.has(g) }) return false
        if (excludeGenres.any { g -> r.has(g) }) return false
        return true
    }

    /** Narrows an NSFW query to doujinshi, or to everything but. Does nothing in SFW mode. */
    fun show(what: NsfwShow): Query = when {
        !nsfw || what == NsfwShow.ALL -> this
        what == NsfwShow.DOUJINSHI_ONLY -> copy(includeGenres = includeGenres + DOUJINSHI)
        else -> copy(
            excludeGenres = excludeGenres + DOUJINSHI,
            types = (types.ifEmpty { DEFAULT_TYPES } - "other").ifEmpty { DEFAULT_TYPES - "other" },
        )
    }

    /** Leaves out [genres], whatever else is asked for. */
    fun without(genres: Collection<Genre>): Query = copy(excludeGenres = (excludeGenres + genres).distinct())

    companion object {
        /** Novels can't be read in a manga reader, so they're off unless ticked. */
        val DEFAULT_TYPES = TYPES.map { it.first }.filter { it != "novel" }.toSet()
    }
}

fun Rec.has(g: Genre) = tagIds?.any { it == g.mbTagId || it in g.subTags } == true || g.name in genres || g.aniList.any { it in genres }

/** What the filters start on, chosen in the settings. Also used by the Popular and Latest tabs. */
data class Defaults(
    val sort: String = "relevance_desc",
    val types: Set<String> = Query.DEFAULT_TYPES,
    val statuses: Set<String> = emptySet(),
    val excludeStatuses: Set<String> = emptySet(),
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
    val minRating: Int? = null,
    val minChapters: Int? = null,
)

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
    /** What NSFW mode shows unless the filter says otherwise. */
    val nsfwShow: NsfwShow get() = NsfwShow.ALL
    /** Genres left out of every list and of the filter. */
    val neverShow: List<Genre> get() = emptyList()
    val defaults: Defaults get() = Defaults()
    /** Whether For You picks seen on several days move down; see [Seen]. */
    val sinkSeen: Boolean get() = true
    val seedCount: Int
}
