package eu.kanade.tachiyomi.extension.all.trackerrecs

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** MangaBaka's personal For you needs a token, so it's tested offline against canned responses in its documented shape. */
class ForYouTest {
    private val requests = ArrayList<Request>()
    private var forYouStatus = 200

    private fun series(id: Int, tag: Int, name: String, rating: Int) =
        """{"id":$id,"titles":[{"title":"T$id","language":"en","is_primary":true}],"type":"manga","status":"completed","content_rating":"safe",
           "rating":$rating,"published":{"start_date":"20$id-01-01"},"tags":[{"id":$tag,"name":"$name","is_genre":true}]}"""

    private val all = mapOf(
        11 to series(11, 39, "Action", 70),
        12 to series(12, 9, "Romance", 90),
        13 to series(13, 39, "Action", 80),
        14 to series(14, 28, "Lolicon", 95),
        15 to series(15, 39, "Action", 99),
    )

    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        val r = chain.request()
        requests += r
        val path = r.url.encodedPath
        val body = when {
            path.endsWith("/my/series/recommendations") ->
                """{"results":[${(11..15).joinToString { """{"id":$it,"titles":[{"title":"T$it","language":"en"}],"media_type":"manga","published_year":20$it}""" }}],"pagination":{"next":null}}"""
            path.endsWith("/my/library") -> """{"data":[{"entry":{"series_id":15},"series":{"id":15}}],"pagination":{}}"""
            path.endsWith("/series/batch") -> """{"data":[${r.url.queryParameterValues("id").joinToString { all.getValue(it!!.toInt()) }}]}"""
            else -> """{"data":[${all[13]},${series(20, 39, "Action", 60)}],"pagination":{"next":null}}"""
        }
        val code = if (path.endsWith("/my/series/recommendations")) forYouStatus else 200
        Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(code).message("x")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }.build()

    private val settings = object : Settings {
        override val mangaBakaToken = "test"
        override val aniListUser = ""
        override val useMangaBaka = true
        override val useAniList = true
        override val allowedRatings = ContentMode.SFW.ratings
        override val titleLanguage = "en"
        override val hideListed = true
        override val seedCount = 25
    }

    private fun titles(q: Query): List<String> {
        val mb = MangaBaka(Http({ client }, 0, "MangaBaka", usesToken = true), settings)
        val al = AniList(Http({ client }, 0, "AniList"), settings)
        return Recommender(mb, al, settings).page(q, 1).first.map { it.title }
    }

    private val action = GENRES.first { it.name == "Action" }

    @Test fun picksThenMoreWithoutListedBlockedOrDuplicates() =
        // 15 is on the list, 14 is blocked, 13 is already a pick when search returns it again
        assertEquals(listOf("T11", "T12", "T13", "T20"), titles(Query()))

    @Test fun genreFilterReachesServerAndIsCheckedLocally() {
        assertEquals(listOf("T11", "T13", "T20"), titles(Query(includeGenres = listOf(action))))
        val sent = requests.first { it.url.encodedPath.endsWith("recommendations") }
        assertEquals(listOf("39"), sent.url.queryParameterValues("tag"))
        assertTrue("35" in sent.url.queryParameterValues("tag_not"))
        assertEquals("test", sent.header("x-api-key"))
        assertEquals(listOf("T12"), titles(Query(excludeGenres = listOf(action))).filter { it != "T20" && it != "T13" })
    }

    @Test fun sortAppliesToPicks() = assertEquals(listOf("T12", "T13", "T11"), titles(Query(sort = "score_desc")).take(3))

    @Test fun badTokenIsShownNotHidden() {
        forYouStatus = 401
        assertThrows(AccountException::class.java) { titles(Query()) }
    }
}
