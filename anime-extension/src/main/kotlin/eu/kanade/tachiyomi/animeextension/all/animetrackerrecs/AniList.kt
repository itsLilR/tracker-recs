package eu.kanade.tachiyomi.animeextension.all.animetrackerrecs

import org.json.JSONArray
import org.json.JSONObject

/** AniList GraphQL, anime only. Public data: a username is enough, no login, unless the profile is private. */
internal class AniList(private val http: Http, private val settings: Settings) {

    private val endpoint = "https://graphql.anilist.co"

    /** One entry of the user's list. Deliberately has no score field: the user's own scores are never read. */
    class Entry(val mediaId: Int, val status: String, val updatedAt: Long, val title: String)

    class Page(val recs: List<AnimeRec>, val hasNext: Boolean)

    fun userList(username: String): List<Entry> {
        val query = """
            query (${'$'}u: String) {
              MediaListCollection(userName: ${'$'}u, type: ANIME) {
                lists { entries { mediaId status updatedAt media { title { romaji english } } } }
              }
            }
        """.trimIndent()
        val data = gql(query, JSONObject().put("u", username), cacheMs = 10 * 60 * 1000L)
        val out = ArrayList<Entry>()
        data.obj("MediaListCollection")?.arr("lists").objects().forEach { list ->
            list.arr("entries").objects().forEach { e ->
                val t = e.obj("media")?.obj("title")
                out += Entry(
                    mediaId = e.int("mediaId") ?: return@forEach,
                    status = e.str("status").orEmpty(),
                    updatedAt = e.optLong("updatedAt"),
                    title = t?.str("english") ?: t?.str("romaji").orEmpty(),
                )
            }
        }
        return out.distinctBy { it.mediaId }
    }

    class SeedRecs(val seedId: Int, val recs: List<Pair<Int, AnimeRec>>) // (votes, title)

    /** Community recommendations for each seed. 25 seeds per request keeps us far under the rate limit. */
    fun recommendations(seedIds: List<Int>, perSeed: Int = 10): List<SeedRecs> {
        val query = """
            query (${'$'}ids: [Int], ${'$'}n: Int) {
              Page(perPage: 25) {
                media(id_in: ${'$'}ids, type: ANIME) {
                  id
                  recommendations(sort: RATING_DESC, perPage: ${'$'}n) {
                    nodes { rating mediaRecommendation { ...M } }
                  }
                }
              }
            }
            $FRAGMENT
        """.trimIndent()
        val out = ArrayList<SeedRecs>()
        seedIds.chunked(25).forEach { chunk ->
            val vars = JSONObject().put("ids", JSONArray(chunk)).put("n", perSeed)
            val data = gql(query, vars, cacheMs = 60 * 60 * 1000L)
            data.obj("Page")?.arr("media").objects().forEach { m ->
                val recs = m.obj("recommendations")?.arr("nodes").objects().mapNotNull { n ->
                    val media = n.obj("mediaRecommendation") ?: return@mapNotNull null
                    (n.int("rating") ?: 0) to parse(media)
                }
                out += SeedRecs(m.getInt("id"), recs)
            }
        }
        return out
    }

    /** Best title-search match, used as the seed for "Similar to a title". */
    fun findByTitle(text: String): AnimeRec? =
        browse(Query(mode = ListMode.SEARCH, text = text, adult = settings.adult), 1, 1).recs.firstOrNull()

    fun media(id: Int): AnimeRec {
        val query = """
            query (${'$'}id: Int) { Media(id: ${'$'}id, type: ANIME) { ...M description(asHtml: false) bannerImage
              studios(isMain: true) { nodes { name } } } }
            $FRAGMENT
        """.trimIndent()
        val m = gql(query, JSONObject().put("id", id), cacheMs = 60 * 60 * 1000L).getJSONObject("Media")
        return parse(m).apply {
            description = m.str("description")?.let(::stripHtml)
            banner = m.str("bannerImage")
            studios = m.obj("studios")?.arr("nodes").objects().mapNotNull { it.str("name") }
        }
    }

    /** One page of a browse / search / trending style list; filters go to AniList as variables. */
    fun browse(q: Query, page: Int, perPage: Int = 30, today: java.time.LocalDate = java.time.LocalDate.now()): Page {
        val query = """
            query (
              ${'$'}page: Int, ${'$'}n: Int, ${'$'}search: String, ${'$'}sort: [MediaSort], ${'$'}format: [MediaFormat],
              ${'$'}status: [MediaStatus], ${'$'}gin: [String], ${'$'}gout: [String], ${'$'}from: FuzzyDateInt,
              ${'$'}to: FuzzyDateInt, ${'$'}minScore: Int, ${'$'}adult: Boolean, ${'$'}season: MediaSeason,
              ${'$'}seasonYear: Int, ${'$'}minPop: Int
            ) {
              Page(page: ${'$'}page, perPage: ${'$'}n) {
                pageInfo { hasNextPage }
                media(
                  type: ANIME, search: ${'$'}search, sort: ${'$'}sort, format_in: ${'$'}format, status_in: ${'$'}status,
                  genre_in: ${'$'}gin, genre_not_in: ${'$'}gout, startDate_greater: ${'$'}from, startDate_lesser: ${'$'}to,
                  averageScore_greater: ${'$'}minScore, isAdult: ${'$'}adult, season: ${'$'}season,
                  seasonYear: ${'$'}seasonYear, popularity_greater: ${'$'}minPop
                ) { ...M }
              }
            }
            $FRAGMENT
        """.trimIndent()
        val data = gql(query, BrowseVars.of(q, page, perPage, today), cacheMs = 15 * 60 * 1000L)
        val p = data.obj("Page")
        return Page(p?.arr("media").objects().map(::parse), p?.obj("pageInfo")?.optBoolean("hasNextPage") ?: false)
    }

    fun parse(m: JSONObject): AnimeRec = AnimeRec(alId = m.getInt("id")).apply {
        val t = m.obj("title")
        val english = t?.str("english")
        val romaji = t?.str("romaji")
        val native = t?.str("native")
        title = when (settings.titleLanguage) {
            "romaji" -> romaji ?: english ?: native
            "native" -> native ?: romaji ?: english
            else -> english ?: romaji ?: native
        }.orEmpty()
        altTitles = (listOfNotNull(english, romaji, native) + m.arr("synonyms").strings()).distinct().filter { it != title }
        cover = m.obj("coverImage")?.str("large")
        rating = m.dbl("averageScore") ?: m.dbl("meanScore")
        format = m.str("format")
        status = m.str("status")
        year = m.obj("startDate")?.int("year") ?: m.int("seasonYear")
        isAdult = m.optBoolean("isAdult")
        genres = m.arr("genres").strings().toSet()
        episodes = m.int("episodes")
        nextEpisode = m.obj("nextAiringEpisode")?.int("episode")
    }

    private fun gql(query: String, variables: JSONObject, cacheMs: Long): JSONObject {
        val body = JSONObject().put("query", query).put("variables", variables)
        val res = JSONObject(http.postJson(endpoint, body, cacheMs))
        res.arr("errors").objects().firstOrNull()?.let { err ->
            val msg = err.str("message").orEmpty()
            if (msg.contains("Private", ignoreCase = true)) {
                throw ApiException("AniList: that profile is private. Make it public, or clear the username in the extension settings.")
            }
            if (msg.contains("not found", ignoreCase = true)) {
                throw ApiException("AniList: user not found. Check the username in the extension settings.")
            }
            if (res.obj("data") == null) throw ApiException("AniList: $msg")
        }
        return res.obj("data") ?: throw ApiException("AniList returned no data")
    }

    private fun stripHtml(s: String) = s.replace(Regex("<br\\s*/?>"), "\n").replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#039;", "'").replace("&lt;", "<").replace("&gt;", ">")

    companion object {
        private val FRAGMENT = """
            fragment M on Media {
              id format status isAdult averageScore meanScore genres episodes synonyms seasonYear
              startDate { year }
              title { romaji english native }
              coverImage { large }
              nextAiringEpisode { episode }
            }
        """.trimIndent()
    }
}

/** The GraphQL variables for a browse query. Kept apart (and pure) so the mapping is unit tested. */
internal object BrowseVars {
    fun of(q: Query, page: Int, perPage: Int, today: java.time.LocalDate): JSONObject {
        val v = JSONObject().put("page", page).put("n", perPage).put("adult", q.adult)
        if (q.text.isNotBlank()) v.put("search", q.text.trim())
        val sort = q.sort ?: when (q.mode) {
            ListMode.TRENDING -> "TRENDING_DESC"
            ListMode.POPULAR_SEASON -> "POPULARITY_DESC"
            ListMode.TOP_RATED -> "SCORE_DESC"
            ListMode.UPCOMING -> "POPULARITY_DESC"
            else -> if (q.text.isBlank()) "POPULARITY_DESC" else "SEARCH_MATCH"
        }
        // SEARCH_MATCH only exists with a search text
        v.put("sort", JSONArray().put(if (sort == "SEARCH_MATCH" && q.text.isBlank()) "POPULARITY_DESC" else sort))
        if (q.formats.isNotEmpty()) v.put("format", JSONArray(q.formatValues))
        var statuses = q.statuses
        if (q.mode == ListMode.UPCOMING) statuses = setOf("NOT_YET_RELEASED")
        if (statuses.isNotEmpty()) v.put("status", JSONArray(statuses.toList()))
        if (q.includeGenres.isNotEmpty()) v.put("gin", JSONArray(q.includeGenres.toList()))
        if (q.excludeGenres.isNotEmpty()) v.put("gout", JSONArray(q.excludeGenres.toList()))
        // FuzzyDateInt is YYYYMMDD; a year-only date is YYYY0000, so step just outside the bounds
        q.yearFrom?.let { v.put("from", it * 10000 - 1) }
        q.yearTo?.let { v.put("to", (it + 1) * 10000) }
        q.minRating?.let { v.put("minScore", it - 1) }
        if (q.mode == ListMode.POPULAR_SEASON) {
            val (season, year) = Episodes.season(today)
            v.put("season", season).put("seasonYear", year)
        }
        // Top rated without this is a wall of obscure titles with a handful of 100 scores
        if (q.mode == ListMode.TOP_RATED && q.text.isBlank()) v.put("minPop", TOP_RATED_MIN_POPULARITY)
        return v
    }

    const val TOP_RATED_MIN_POPULARITY = 10_000
}
