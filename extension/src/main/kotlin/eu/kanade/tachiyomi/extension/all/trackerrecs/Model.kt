package eu.kanade.tachiyomi.extension.all.trackerrecs

/** One title, from either tracker. Independent of the app's SManga so the logic is testable. */
class Rec(
    var mbId: Int? = null,
    var alId: Int? = null,
    var title: String = "",
    var altTitles: List<String> = emptyList(),
    /** The English names among them, for the title page. */
    var englishTitles: List<String> = emptyList(),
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
        if (englishTitles.isEmpty()) englishTitles = o.englishTitles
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

/**
 * What the filter offers. One entry per idea: tags inside another one here (Yaoi, Bondage), that repeat the
 * content rating (Mature, Adult, Erotica) or are on nearly every adult title (Hentai) are left to [OtherGenres].
 *
 * Tag ids looked up from MangaBaka's /v1/tags (Dec 2026). Ids are stable database keys.
 */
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
    Genre("Boys Love", 180, setOf("Boys' Love", "Boys Love", "Yaoi", "Shounen Ai"), subTags = setOf(16, 23, 104, 305, 432, 1947)),
    Genre("Girls Love", 4, setOf("Yuri", "Girls Love"), subTags = setOf(33)),
    Genre("Shounen", 38, setOf("Shounen")),
    Genre("Seinen", 8, setOf("Seinen")),
    Genre("Shoujo", 40, setOf("Shoujo")),
    Genre("Josei", 43, setOf("Josei")),
    Genre("Ecchi", 21, setOf("Ecchi"), kind = GenreKind.MATURE),
    Genre("Smut", 41, setOf("Smut"), kind = GenreKind.MATURE),
    Genre("Omegaverse", 118, setOf("Omegaverse"), kind = GenreKind.MATURE),
    Genre("Doujinshi", 24, setOf("Doujinshi"), kind = GenreKind.NSFW),
    Genre("Vanilla", 999, setOf("Vanilla"), kind = GenreKind.NSFW),
    Genre("Netorare (loses partner)", 232, setOf("Netorare"), kind = GenreKind.NSFW),
    Genre("Femdom", 398, setOf("Femdom"), kind = GenreKind.NSFW),
    Genre("Threesome", 173, setOf("Threesome"), kind = GenreKind.NSFW),
    Genre("Group (4 or more)", 373, setOf("Group Sex"), kind = GenreKind.NSFW),
    Genre("BDSM / Bondage", 842, setOf("Sadism", "Masochism", "Bondage"), kind = GenreKind.NSFW, subTags = setOf(280, 516, 600, 668)),
    Genre("Sex Toys", 289, setOf("Sex Toys"), kind = GenreKind.NSFW),
    Genre("Ahegao", 380, setOf("Ahegao"), kind = GenreKind.NSFW),
    Genre("Futanari", 386, setOf("Futanari"), kind = GenreKind.NSFW),
    Genre("MILF", 339, setOf("MILF"), kind = GenreKind.NSFW),
    Genre("Big Breasts", 123, setOf("Large Breasts"), kind = GenreKind.NSFW),
    Genre("Office Lady", 312, setOf("Office Lady"), kind = GenreKind.NSFW),
    Genre("Monster Girls", 385, setOf("Monster Girl"), kind = GenreKind.NSFW),
    Genre("Tentacles", 414, setOf("Tentacles"), kind = GenreKind.NSFW),
    Genre("Creampie", 169, setOf("Nakadashi"), kind = GenreKind.NSFW),
    Genre("Oral", 99, setOf("Fellatio"), kind = GenreKind.NSFW),
    Genre("Anal", 100, setOf("Anal Sex"), kind = GenreKind.NSFW),
    Genre("Boobjob", 381, setOf("Boobjob"), kind = GenreKind.NSFW),
    Genre("Exhibitionism", 287, setOf("Exhibitionism"), kind = GenreKind.NSFW),
    Genre("Gyaru", 358, setOf("Gyaru"), kind = GenreKind.NSFW),
    Genre("Big Ass", 553, emptySet(), kind = GenreKind.NSFW),
    Genre("Tanned Skin", 389, setOf("Tanned Skin"), kind = GenreKind.NSFW),
    Genre("Housewife", 3130, emptySet(), kind = GenreKind.NSFW),
    Genre("Maids", 116, setOf("Maids"), kind = GenreKind.NSFW),
    Genre("Nun", 629, setOf("Nun"), kind = GenreKind.NSFW),
    Genre("Elves", 340, setOf("Elf"), kind = GenreKind.NSFW),
    Genre("Succubus", 502, setOf("Succubus"), kind = GenreKind.NSFW),
    Genre("Netori (takes someone's partner)", 234, setOf("Netori"), kind = GenreKind.NSFW),
    Genre("Cheating", 846, setOf("Cheating"), kind = GenreKind.NSFW),
    Genre("Sex Friends", 1118, emptySet(), kind = GenreKind.NSFW),
    Genre("Mind Break", 837, emptySet(), kind = GenreKind.NSFW),
    Genre("Mind Control", 1198, emptySet(), kind = GenreKind.NSFW),
    Genre("Pregnancy", 364, setOf("Pregnancy"), kind = GenreKind.NSFW),
    Genre("Incest", 174, setOf("Incest"), kind = GenreKind.NSFW),
    Genre("Cosplay", 393, setOf("Cosplay"), kind = GenreKind.NSFW),
    Genre("Full Color", 57, setOf("Full Color"), kind = GenreKind.NSFW),
)

/** Has its own filter ([NsfwShow]) instead of being in the genre list. */
val DOUJINSHI = GENRES.first { it.name == "Doujinshi" }

/** The genres offered in a mode, by group. Nothing from one mode's own group is offered in the other. */
fun genresFor(kind: GenreKind, nsfwMode: Boolean): List<Genre> = when (kind) {
    GenreKind.STORY -> GENRES.filter { it.kind == kind && !(nsfwMode && it.name in SFW_ONLY_GENRES) }
    GenreKind.MATURE -> if (nsfwMode) emptyList() else GENRES.filter { it.kind == kind }
    GenreKind.NSFW -> if (nsfwMode) GENRES.filter { it.kind == kind && it != DOUJINSHI } else emptyList()
}

/** What the "Never show" setting offers: every genre, plus one that is only worth hiding. */
val NEVER_SHOW_CHOICES = GENRES.filter { it != DOUJINSHI }.sortedBy { it.kind != GenreKind.NSFW } +
    Genre("Rape", 95, setOf("Rape"), kind = GenreKind.NSFW)

/** Hidden until the setting is changed. */
val NEVER_SHOW_DEFAULT = GENRES.filter { it.name == "Boys Love" }

/** What NSFW mode shows. MangaBaka tags doujinshi, and gives most untagged ones the type "other". */
enum class NsfwShow(val key: String, val label: String) {
    ALL("all", "Both"),
    DOUJINSHI_ONLY("doujinshi", "Doujinshi only"),
    NO_DOUJINSHI("manga", "Manga / manhwa only (no doujinshi)"),
    ;

    companion object {
        fun of(key: String?) = values().firstOrNull { it.key == key } ?: ALL
    }
}

/** Never shown, in any mode and with any filter: sexualised minors. */
val BLOCKED_TAGS = setOf(28 /* Lolicon */, 35 /* Shotacon */, 3255, 5178, 4006)

/** Also never shown in NSFW mode: child, underage or school-age characters and casts. */
val BLOCKED_TAGS_NSFW = BLOCKED_TAGS +
    setOf(1769, 1770, 6121, 5516, 6218, 678, 2021, 2190, 4731, 4075, 4455, 3636, 6608, 3207, 1682, 1709) +
    // Teen casts, high school and younger, childlike leads, student with teacher or tutor
    setOf(334, 162, 1169, 2083, 2085, 2082, 1943, 2249, 2572, 2333, 2622, 2080, 2081, 2192, 2492, 6306, 6307) +
    setOf(3992, 6711, 6205, 2708, 2692, 1688, 4967, 4741, 177, 1710, 1715, 1739)

/** Genres not offered in NSFW mode. */
val SFW_ONLY_GENRES = setOf("School Life")

val TYPES = listOf(
    "manga" to "Manga",
    "manhwa" to "Manhwa",
    "manhua" to "Manhua",
    "oel" to "Western (OEL)",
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
