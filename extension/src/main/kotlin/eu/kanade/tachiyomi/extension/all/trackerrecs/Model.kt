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
    /** MangaBaka tag ids; null when the response carried no tags. */
    var tagIds: Set<Int>? = null,
    var popularityRank: Int? = null, // MangaBaka: 1 = most popular
    var alPopularity: Int? = null, // AniList: number of users with it on their list
    /** MangaBaka rank a week / a month ago; compare with [popularityRank]. */
    var rankWeekAgo: Int? = null,
    var rankMonthAgo: Int? = null,
    var updatedAt: String? = null,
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
        // Union: a genre either tracker lists counts
        genres = genres + o.genres
        genresKnown = genresKnown || o.genresKnown
        if (tagIds == null) tagIds = o.tagIds
        if (popularityRank == null) popularityRank = o.popularityRank
        if (rankWeekAgo == null) rankWeekAgo = o.rankWeekAgo
        if (rankMonthAgo == null) rankMonthAgo = o.rankMonthAgo
        if (alPopularity == null) alPopularity = o.alPopularity
        if (updatedAt == null) updatedAt = o.updatedAt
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

/** STORY genres are offered in both modes, MATURE only in SFW mode, NSFW only in NSFW mode. */
enum class GenreKind { STORY, MATURE, NSFW }

/**
 * A genre in the filter. MangaBaka filters by tag id; AniList candidates are matched by name
 * against their genres + tags.
 */
class Genre(
    val name: String,
    val mbTagId: Int,
    val aniList: Set<String>,
    val kind: GenreKind = GenreKind.STORY,
    /** Sub-tags that also count, where titles usually carry those instead of the main tag. */
    val subTags: Set<Int> = emptySet(),
)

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
    Genre("Ecchi", 21, setOf("Ecchi"), kind = GenreKind.MATURE),
    Genre("Mature", 15, setOf("Mature"), kind = GenreKind.MATURE),
    Genre("Adult", 46, setOf("Adult"), kind = GenreKind.MATURE),
    Genre("Smut", 41, setOf("Smut"), kind = GenreKind.MATURE),
    Genre("Erotica", 14, setOf("Erotica"), kind = GenreKind.MATURE),
    Genre("Omegaverse", 118, setOf("Omegaverse"), kind = GenreKind.MATURE),
    Genre("Hentai", 10, setOf("Hentai"), kind = GenreKind.NSFW, subTags = setOf(232, 233, 234)),
    Genre("Yaoi (explicit)", 16, setOf("Yaoi"), kind = GenreKind.NSFW),
    Genre("Doujinshi", 24, setOf("Doujinshi"), kind = GenreKind.NSFW),
    Genre("Vanilla", 999, setOf("Vanilla"), kind = GenreKind.NSFW),
    Genre("Netorare", 232, setOf("Netorare"), kind = GenreKind.NSFW),
    Genre("Femdom", 398, setOf("Femdom"), kind = GenreKind.NSFW),
    Genre("Threesome", 173, setOf("Threesome"), kind = GenreKind.NSFW),
    Genre("Group", 373, setOf("Group Sex"), kind = GenreKind.NSFW),
    Genre("BDSM", 842, setOf("Sadism", "Masochism"), kind = GenreKind.NSFW, subTags = setOf(280, 516, 600, 668)),
    Genre("Bondage", 280, setOf("Bondage"), kind = GenreKind.NSFW),
    Genre("Sex Toys", 289, setOf("Sex Toys"), kind = GenreKind.NSFW),
    Genre("Ahegao", 380, setOf("Ahegao"), kind = GenreKind.NSFW),
    Genre("Futanari", 386, setOf("Futanari"), kind = GenreKind.NSFW),
    Genre("MILF", 339, setOf("MILF"), kind = GenreKind.NSFW),
    Genre("Big Breasts", 123, setOf("Large Breasts"), kind = GenreKind.NSFW),
    Genre("Office Lady", 312, setOf("Office Lady"), kind = GenreKind.NSFW),
    Genre("Monster Girls", 385, setOf("Monster Girl"), kind = GenreKind.NSFW),
    Genre("Tentacles", 414, setOf("Tentacles"), kind = GenreKind.NSFW),
)

/** Has its own filter ([NsfwShow]) instead of being in the genre list. */
val DOUJINSHI = GENRES.first { it.name == "Doujinshi" }

/** The genres offered in a mode, by group. Nothing from one mode's own group is offered in the other. */
fun genresFor(kind: GenreKind, nsfwMode: Boolean): List<Genre> = when (kind) {
    GenreKind.STORY -> GENRES.filter { it.kind == kind && !(nsfwMode && it.name in SFW_ONLY_GENRES) }
    GenreKind.MATURE -> if (nsfwMode) emptyList() else GENRES.filter { it.kind == kind }
    GenreKind.NSFW -> if (nsfwMode) GENRES.filter { it.kind == kind && it != DOUJINSHI } else emptyList()
}

/** What NSFW mode shows. MangaBaka tags doujinshi, and gives most untagged ones the type "other". */
enum class NsfwShow(val key: String, val label: String) {
    ALL("all", "Everything"),
    DOUJINSHI_ONLY("doujinshi", "Doujinshi only"),
    NO_DOUJINSHI("manga", "Manga / manhwa only (no doujinshi)"),
    ;

    companion object {
        fun of(key: String?) = values().firstOrNull { it.key == key } ?: ALL
    }
}

/** Never shown, in any mode and with any filter: sexualised minors. */
val BLOCKED_TAGS = setOf(28 /* Lolicon */, 35 /* Shotacon */, 3255, 5178, 4006)

/** Also never shown in NSFW mode: child or underage characters and casts. */
val BLOCKED_TAGS_NSFW = BLOCKED_TAGS +
    setOf(1769, 1770, 6121, 5516, 6218, 678, 2021, 2190, 4731, 4075, 4455, 3636, 6608, 3207, 1682, 1709)

/** Genres not offered in NSFW mode. */
val SFW_ONLY_GENRES = setOf("School Life")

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
