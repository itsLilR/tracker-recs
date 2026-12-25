package eu.kanade.tachiyomi.extension.all.trackerrecs

import org.json.JSONArray
import org.json.JSONObject
import java.util.Date
import java.util.Locale

/** AniList GraphQL. Only public data: needs a username, no login, as long as the profile isn't private. */
internal class AniList(private val http: Http, private val settings: Settings) {

    private val endpoint = "https://graphql.anilist.co"

    class Entry(val mediaId: Int, val status: String, val updatedAt: Long, val title: String)

    fun userList(username: String): List<Entry> {
        val query = """
            query (${'$'}u: String) {
              MediaListCollection(userName: ${'$'}u, type: MANGA) {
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

    class SeedRecs(val seedId: Int, val recs: List<Pair<Int, Rec>>) // (votes, title)

    /** Community recommendations for each seed. 25 seeds per request keeps us far under the rate limit. */
    fun recommendations(seedIds: List<Int>, perSeed: Int = 10): List<SeedRecs> {
        val query = """
            query (${'$'}ids: [Int], ${'$'}n: Int) {
              Page(perPage: 25) {
                media(id_in: ${'$'}ids, type: MANGA) {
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

    /**
     * How many readers each title gained over the last [days] days, from AniList's daily counts. Counts back from
     * two days ago, the newest day that's always complete. Titles AniList has no counts for are left out.
     */
    fun readersGained(ids: List<Int>, days: Int): Map<Int, Int> {
        val day = 86_400L
        val end = System.currentTimeMillis() / 1000 / day * day - 2 * day
        fun on(alias: String, chunk: List<Int>, start: Long) =
            "$alias: Page(perPage: 50) { mediaTrends(mediaId_in: $chunk, date_greater: ${start - 1}, date_lesser: ${start + day}) { mediaId popularity } }"
        val out = HashMap<Int, Int>()
        ids.distinct().chunked(50).chunked(4).forEach { group ->
            val parts = group.flatMapIndexed { i, chunk -> listOf(on("now$i", chunk, end), on("then$i", chunk, end - days * day)) }
            val data = gql("{ ${parts.joinToString(" ")} }", JSONObject(), cacheMs = 60 * 60 * 1000L)
            fun counts(alias: String) = data.obj(alias)?.arr("mediaTrends").objects()
                .mapNotNull { t -> t.int("popularity")?.let { t.getInt("mediaId") to it } }.toMap()
            group.indices.forEach { i ->
                val then = counts("then$i")
                counts("now$i").forEach { (id, n) -> then[id]?.let { out[id] = n - it } }
            }
        }
        return out
    }

    fun media(id: Int): Rec {
        val query = """
            query (${'$'}id: Int) { Media(id: ${'$'}id, type: MANGA) { ...M description(asHtml: false)
              staff(perPage: 4) { edges { role node { name { full } } } } } }
            $FRAGMENT
        """.trimIndent()
        val m = gql(query, JSONObject().put("id", id), cacheMs = 60 * 60 * 1000L).getJSONObject("Media")
        return parse(m).apply {
            description = m.str("description")?.let(::stripHtml)
            val staff = m.obj("staff")?.arr("edges").objects()
            authors = staff.filter { it.str("role").orEmpty().contains("Story") }.mapNotNull { it.obj("node")?.obj("name")?.str("full") }
            artists = staff.filter { it.str("role").orEmpty().contains("Art") }.mapNotNull { it.obj("node")?.obj("name")?.str("full") }
        }
    }

    fun parse(m: JSONObject): Rec = Rec(alId = m.int("id")).apply {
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
        englishTitles = listOfNotNull(english)
        cover = m.obj("coverImage")?.str("large")
        alRating = (m.dbl("averageScore") ?: m.dbl("meanScore"))
        rating = alRating
        type = when {
            m.str("format") == "NOVEL" -> "novel"
            m.str("countryOfOrigin") == "KR" -> "manhwa"
            m.str("countryOfOrigin") == "CN" || m.str("countryOfOrigin") == "TW" -> "manhua"
            else -> "manga"
        }
        status = when (m.str("status")) {
            "RELEASING" -> "releasing"
            "FINISHED" -> "completed"
            "NOT_YET_RELEASED" -> "upcoming"
            "CANCELLED" -> "cancelled"
            "HIATUS" -> "hiatus"
            else -> null
        }
        val start = m.obj("startDate")
        year = start?.int("year")
        startDate = year?.let { "%04d-%02d-%02d".format(Locale.US, it, start?.int("month") ?: 1, start?.int("day") ?: 1) }
        alPopularity = m.int("popularity")
        updatedAt = m.optLong("updatedAt").takeIf { it > 0 }?.let { MangaUpdates.fmt().format(Date(it * 1000)) }
        contentRating = if (m.optBoolean("isAdult")) "pornographic" else "safe"
        genres = (
            m.arr("genres").strings() +
                m.arr("tags").objects().filter { (it.int("rank") ?: 0) >= 60 }.mapNotNull { it.str("name") }
            ).toSet()
        genresKnown = true
        chapters = m.int("chapters")
    }

    private fun gql(query: String, variables: JSONObject, cacheMs: Long): JSONObject {
        val body = JSONObject().put("query", query).put("variables", variables)
        val res = JSONObject(http.postJson(endpoint, body, cacheMs))
        res.arr("errors").objects().firstOrNull()?.let { err ->
            val msg = err.str("message").orEmpty()
            if (msg.contains("Private", ignoreCase = true)) {
                throw AccountException("AniList: that profile is private. Make it public or turn AniList off in the extension settings.")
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
              id format status countryOfOrigin isAdult averageScore meanScore genres chapters synonyms
              tags { name rank }
              popularity updatedAt
              startDate { year month day }
              title { romaji english native }
              coverImage { large }
            }
        """.trimIndent()
    }
}
