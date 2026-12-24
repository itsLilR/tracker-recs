package eu.kanade.tachiyomi.extension.all.trackerrecs

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** MangaBaka API (https://mangabaka.org/api). Public endpoints need no auth; /my needs a personal access token. */
internal class MangaBaka(private val http: Http, private val settings: Settings) {

    private val api = "https://api.mangabaka.org"

    class Page(val recs: List<Rec>, val hasNext: Boolean)

    // ------------------------------------------------------------------ public lists

    /** Page the app asks for to the page to ask MangaBaka for, once strict filters have skipped some. */
    private val nextPage = ConcurrentHashMap<Triple<Query, String, Int>, Int>()

    /**
     * Skips on when nothing on a page passes the filters: the app treats an empty page as the end.
     * [keep] is an extra check, such as not already shown.
     */
    fun search(asked: Query, page: Int, sort: String, limit: Int = 30, keep: (Rec) -> Boolean = { true }): Page {
        val q = asked.copy(text = searchText(asked, sort, limit))
        var at = nextPage[Triple(q, sort, page)] ?: page
        repeat(MAX_SKIP) {
            val p = searchPage(q, at++, sort, limit)
            val recs = p.recs.filter(keep)
            if (recs.isNotEmpty() || !p.hasNext) {
                nextPage[Triple(q, sort, page + 1)] = at
                return Page(recs, p.hasNext)
            }
        }
        return Page(emptyList(), false)
    }

    /** The first version of a long title that finds anything; the text itself if none does. */
    private fun searchText(q: Query, sort: String, limit: Int): String {
        val texts = LongTitle.searches(q.text)
        if (texts.size == 1) return q.text
        return texts.firstOrNull { searchPage(q.copy(text = it), 1, sort, limit).recs.isNotEmpty() } ?: q.text
    }

    private fun searchPage(q: Query, page: Int, sort: String, limit: Int): Page {
        // MangaBaka counts loosely related sub-tags as a match (One Piece is under Romance), so ask for
        // the tags and keep only titles that really have the genre.
        // Adult titles with no tags yet can't be checked against the block list, so those need it as well.
        // The chapter count is only checked here.
        val strict = q.includeGenres.isNotEmpty() || q.nsfw || q.minChapters != null
        val url = url("/v2/series/search", filterParams(q) + listOf("page" to "$page", "limit" to "$limit", "sort_by" to sort) +
            (if (strict) listOf("schema" to "full") else emptyList()) +
            (q.text.takeIf { it.isNotBlank() }?.let { listOf("q" to it) } ?: emptyList()))
        val o = JSONObject(http.get(url, cacheMs = TEN_MIN))
        val all = o.arr("data").objects().map { parse(it) }
        val recs = if (strict) all.filter(q::matches) else all
        val hasNext = o.obj("pagination")?.str("next") != null
        return Page(recs, hasNext)
    }

    /** kind = "rising" | "hidden-gems". Server only filters by content rating and blocked tags; the rest is applied locally. */
    fun discover(kind: String, q: Query): List<Rec> {
        val p = candidateParams(q) + listOf("limit" to "20")
        val o = JSONObject(http.get(url("/v2/series/discover/$kind", p), cacheMs = HOUR))
        return o.arr("data").objects().map { parse(it) }
    }

    /** Tag-based "similar" plus collaborative "readers also like" for one series. */
    fun related(id: Int, q: Query): List<Rec> {
        val p = candidateParams(q) + listOf("limit" to "24")
        val similar = runCatching {
            JSONObject(http.get(url("/v2/series/$id/similar", p), cacheMs = HOUR)).arr("data").objects()
        }.getOrDefault(emptyList())
        val alsoLike = runCatching {
            JSONObject(http.get(url("/v2/series/$id/readers-also-like", p), cacheMs = HOUR)).arr("data").objects()
        }.getOrDefault(emptyList())
        val out = ArrayList<Rec>()
        alsoLike.forEachIndexed { i, e ->
            e.obj("series")?.let { s ->
                out += parse(s).apply {
                    // Co-read lists lean towards big hits, so they weigh a bit less than tag similarity
                    mbScore = 0.65 * (1.0 - i.toDouble() / alsoLike.size)
                    reasons += "MangaBaka readers also like"
                }
            }
        }
        similar.forEachIndexed { i, e ->
            e.obj("series")?.let { s ->
                out += parse(s).apply {
                    mbScore = 0.85 * (1.0 - i.toDouble() / similar.size)
                    reasons += "Similar tags (MangaBaka)"
                }
            }
        }
        return out
    }

    /** Every tag MangaBaka has. A big reply, so only fetched once someone types a genre. */
    val allTags: List<OtherGenres.Tag> by lazy {
        JSONObject(http.get(url("/v1/tags", emptyList()))).arr("data").objects().mapNotNull { t ->
            OtherGenres.Tag(t.int("id") ?: return@mapNotNull null, t.str("name") ?: return@mapNotNull null, t.int("series_count") ?: 0)
        }
    }

    /** The best rated titles with a genre, among those matching [q]. */
    fun withGenre(genre: Genre, q: Query): List<Rec> {
        val asked = q.copy(includeGenres = (q.includeGenres + genre).distinct())
        val params = filterParams(asked) + listOf("limit" to "50", "sort_by" to "score_desc", "schema" to "full")
        val found = JSONObject(http.get(url("/v2/series/search", params), cacheMs = HOUR)).arr("data").objects().map { parse(it) }
        return found.onEachIndexed { i, r ->
            r.mbScore = 0.5 * (1.0 - i.toDouble() / found.size)
            r.reasons += "Has tags you like"
        }
    }

    // ------------------------------------------------------------------ series

    fun series(id: Int): Rec {
        val o = JSONObject(http.get("$api/v2/series/$id?schema=full", cacheMs = HOUR)).getJSONObject("data")
        // Merged series: follow to the surviving id
        o.int("merged_with")?.let { if (it != id) return series(it) }
        return parse(o, full = true)
    }

    fun batch(ids: List<Int>): Map<Int, Rec> {
        val out = HashMap<Int, Rec>()
        ids.distinct().chunked(50).forEach { chunk ->
            val o = JSONObject(http.get(url("/v2/series/batch", chunk.map { "id" to "$it" } + ("schema" to "full")), cacheMs = HOUR))
            o.arr("data").objects().forEach { s -> parse(s).let { r -> r.mbId?.let { out[it] = r } } }
        }
        return out
    }

    fun byAniList(alId: Int): Rec? = runCatching {
        val o = JSONObject(http.get("$api/v1/source/anilist/$alId", cacheMs = HOUR))
        o.obj("data")?.arr("series").objects().firstOrNull()?.let { parse(it) }
    }.getOrNull()

    fun findByTitle(text: String): Rec? {
        val people = LongTitle.people(text)
        var exact: Rec? = null
        var closest: Rec? = null
        for (t in LongTitle.searches(text)) {
            val url = url("/v2/series/search", listOf("q" to t, "limit" to "5", "sort_by" to "relevance_desc"))
            val found = JSONObject(http.get(url, cacheMs = HOUR)).arr("data").objects().map { parse(it) }
            val key = LongTitle.key(t)
            found.firstOrNull { r -> (r.altTitles + r.title).any { LongTitle.key(it) == key } && (people.isEmpty() || (r.authors + r.artists).any { LongTitle.key(it) in people }) }
                ?.let { return it }
            exact = exact ?: found.firstOrNull { r -> (r.altTitles + r.title).any { LongTitle.key(it) == key } }
            closest = closest ?: found.firstOrNull()
        }
        return exact ?: closest
    }

    // ------------------------------------------------------------------ personal (token)

    class ForYou(val recs: List<Rec>, val coldStart: Boolean)

    fun forYou(token: String, q: Query, pages: Int = 2): ForYou {
        val recs = ArrayList<Rec>()
        var cold = false
        for (page in 1..pages) {
            val url = url("/v1/my/series/recommendations", filterParams(q) + listOf("page" to "$page", "limit" to "50"))
            val o = JSONObject(http.get(url, auth(token)))
            cold = cold || o.optBoolean("cold_start")
            val results = o.arr("results").objects()
            results.forEach { r ->
                val id = r.int("id") ?: return@forEach
                recs += Rec(mbId = id).apply {
                    title = pickTitle(r.arr("titles").objects())
                    type = r.str("media_type")
                    year = r.int("published_year")
                    cover = coverUrl(r.obj("cover_image"))
                    reasons += "MangaBaka For You"
                    r.obj("reason")?.arr("reason_seeds").objects().take(3).forEach { seed ->
                        pickTitle(seed.arr("titles").objects()).takeIf { it.isNotBlank() }?.let { because += it }
                    }
                }
            }
            if (results.size < 50 || o.obj("pagination")?.str("next") == null) break
        }
        val total = recs.size.coerceAtLeast(1)
        recs.forEachIndexed { i, r -> r.mbScore = 1.0 - i.toDouble() / total }
        // Fill in AniList ids, ratings, status and content rating so these can merge with AniList's picks
        val full = batch(recs.mapNotNull { it.mbId })
        recs.forEach { r -> full[r.mbId]?.let { f -> r.mergeFrom(f); f.title.takeIf { it.isNotBlank() }?.let { r.title = it } } }
        return ForYou(recs, cold)
    }

    /** [rating] = its content rating, null if MangaBaka left it out. */
    class LibEntry(val mbId: Int, val alId: Int?, val rating: String?, val dropped: Boolean)

    /** Everything on the user's MangaBaka list (any state), for hiding already-known titles. */
    fun library(token: String): List<LibEntry> {
        val out = ArrayList<LibEntry>()
        var page = 1
        while (page <= 50) {
            val o = JSONObject(http.get(url("/v2/my/library", listOf("page" to "$page", "limit" to "100")), auth(token)))
            val items = o.arr("data").objects()
            items.forEach { item ->
                val s = item.obj("series")
                val id = s?.int("id") ?: item.obj("entry")?.int("series_id") ?: return@forEach
                out += LibEntry(id, s?.obj("source")?.obj("anilist")?.int("id"), s?.str("content_rating"), item.obj("entry")?.str("state") == "dropped")
            }
            if (items.size < 100 || o.obj("pagination")?.str("next") == null) break
            page++
        }
        return out
    }

    // ------------------------------------------------------------------ parsing

    fun parse(o: JSONObject, full: Boolean = false): Rec = Rec(mbId = o.int("id")).apply {
        val titles = o.arr("titles").objects()
        title = pickTitle(titles).ifBlank { o.str("title") ?: o.str("romanized_title") ?: "" }
        altTitles = (titles.mapNotNull { it.str("title") } + listOfNotNull(o.str("title"), o.str("native_title"), o.str("romanized_title")))
            .distinct().filter { it != title }
        cover = coverUrl(o.obj("cover"))
        rating = o.dbl("rating")
        val al = o.obj("source")?.obj("anilist")
        alId = al?.int("id")
        alRating = al?.dbl("rating_normalized")
        type = o.str("type")
        status = o.str("status")
        year = o.obj("published")?.str("start_date")?.take(4)?.toIntOrNull()
        contentRating = o.str("content_rating")
        authors = o.arr("authors").strings()
        artists = o.arr("artists").strings()
        description = o.str("description")
        chapters = o.int("total_chapters")
        val rank = o.obj("popularity")?.obj("global")
        popularityRank = rank?.int("current")
        rankWeekAgo = rank?.obj("history")?.int("1w")
        rankMonthAgo = rank?.obj("history")?.int("1mo")
        updatedAt = o.str("last_updated_at")
        muId = o.obj("source")?.obj("manga_updates")?.str("id")
        startDate = o.obj("published")?.str("start_date")
        endDate = o.obj("published")?.str("end_date")
        val tags = o.arr("tags").objects()
        if (full || tags.isNotEmpty()) {
            genres = tags.filter { it.optBoolean("is_genre") || GENRE_NAMES.contains(it.str("name")) }
                .mapNotNull { it.str("name") }.toSet()
            genresKnown = tags.isNotEmpty()
            if (genresKnown) tagIds = tags.mapNotNull { it.int("id") }.toSet()
        }
    }

    private fun pickTitle(titles: List<JSONObject>): String {
        if (titles.isEmpty()) return ""
        fun first(pred: (JSONObject) -> Boolean) = titles.firstOrNull(pred)?.str("title")
        val lang = { t: JSONObject -> t.str("language").orEmpty() }
        val traits = { t: JSONObject -> t.arr("traits").strings() }
        val english = first { lang(it) == "en" && it.optBoolean("is_primary") }
            ?: first { lang(it) == "en" && "official" in traits(it) } ?: first { lang(it) == "en" }
        val romaji = first { lang(it).endsWith("-Latn") && it.optBoolean("is_primary") } ?: first { lang(it).endsWith("-Latn") }
        val native = first { "native" in traits(it) }
        return when (settings.titleLanguage) {
            "romaji" -> romaji ?: english ?: native
            "native" -> native ?: romaji ?: english
            else -> english ?: romaji ?: native
        } ?: titles.first().str("title").orEmpty()
    }

    private fun coverUrl(c: JSONObject?): String? {
        c ?: return null
        c.str("url_template")?.let { return it.replace("{width}", "480").replace("{format}", "jpg") }
        return c.obj("raw")?.str("url") ?: c.str("raw")
    }

    /** Filters MangaBaka can apply server-side. Anything else is applied by [Query.matches]. */
    fun filterParams(q: Query): List<Pair<String, String>> = buildList {
        q.types.forEach { add("type" to it) }
        val statuses = when {
            q.excludeStatuses.isEmpty() -> q.statuses
            // Excluding some = asking for all the others
            else -> q.statuses.ifEmpty { STATUSES.map { it.first }.toSet() + STATUS_UNKNOWN } - q.excludeStatuses
        }
        statuses.forEach { add("status" to it) }
        q.contentRatings.forEach { add("content_rating" to it) }
        q.includeGenres.forEach { add("tag" to "${it.mbTagId}") }
        (q.excludeGenres.flatMap { it.subTags + it.mbTagId } + q.blockedTags).distinct().forEach { add("tag_not" to "$it") }
        q.yearFrom?.let { add("published_start_date_lower" to "$it") }
        q.yearTo?.let { add("published_start_date_upper" to "$it-12-31") }
        q.minRating?.let { add("rating_lower" to "$it") }
    }

    /** For endpoints that only filter by rating and tag_not. schema=full brings the tags the local filters need. */
    private fun candidateParams(q: Query): List<Pair<String, String>> =
        q.contentRatings.map { "content_rating" to it } + q.blockedTags.map { "tag_not" to "$it" } + ("schema" to "full")

    private fun url(path: String, params: List<Pair<String, String>>): String =
        "$api$path".toHttpUrl().newBuilder().apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build().toString()

    private fun auth(token: String) = mapOf("x-api-key" to token)

    companion object {
        private const val MAX_SKIP = 5
        const val TEN_MIN = 10 * 60 * 1000L
        const val HOUR = 60 * 60 * 1000L
        private val GENRE_NAMES = GENRES.flatMap { it.aniList + it.name }.toSet()
    }
}
