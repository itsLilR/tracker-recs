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
    private val requests = java.util.Collections.synchronizedList(ArrayList<Request>())
    private var forYouStatus = 200
    private var failures = 0 // how many For you requests fail with [forYouStatus]; 0 = all

    private fun series(id: Int, tag: Int, name: String, rating: Int) =
        """{"id":$id,"titles":[{"title":"T$id","language":"en","is_primary":true}],"type":"manga","status":"completed","content_rating":"safe",
           "popularity":{"global":{"current":100,"history":{"1w":${mapOf(11 to 120, 13 to 300)[id]}}}},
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
            path.endsWith("/source/anilist/13") -> """{"data":{"series":[${all[13]}]}}"""
            path.endsWith("/similar") -> """{"data":[{"series":${all[13]}},{"series":${series(20, 39, "Action", 60)}}]}"""
            else -> """{"data":[${all[13]},${series(20, 39, "Action", 60)}],"pagination":{"next":null}}"""
        }
        val code = if (path.endsWith("/my/series/recommendations")) forYouStatus else 200
        if (code != 200 && failures > 0 && --failures == 0) forYouStatus = 200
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

    private val mbHttp = Http({ client }, 0, "MangaBaka", usesToken = true)

    private fun recommender(s: Settings = settings) =
        Recommender(MangaBaka(mbHttp, s), AniList(Http({ client }, 0, "AniList"), s), s)

    private fun titles(q: Query): List<String> = recommender().page(q, 1).first.map { it.title }

    @Test fun savedPicksAreReusedUntilRefreshed() {
        val r = recommender()
        r.page(Query(), 1)
        val sent = requests.size
        r.page(Query(), 1)
        assertEquals("second open must use saved picks", sent, requests.size)
        r.clearCache()
        mbHttp.clear()
        r.page(Query(), 1)
        assertEquals("refresh must ask for everything again", sent * 2, requests.size)
    }

    @Test fun openingTwiceAtOnceFetchesOnce() {
        recommender().page(Query(), 1)
        val once = requests.size
        requests.clear()
        val r = recommender()
        val sent = java.util.Collections.synchronizedList(ArrayList<Int>())
        (1..4).map { Thread { r.page(Query(), 1); sent += 1 }.also(Thread::start) }.forEach { it.join() }
        assertEquals(4, sent.size)
        val picks = requests.count { it.url.encodedPath.endsWith("/my/series/recommendations") }
        assertEquals("$once requests for one", 1, picks)
    }

    @Test fun missingTrackerIsReportedAndRetried() {
        // The canned client has no AniList replies, so AniList fails
        val r = recommender(object : Settings by settings { override val aniListUser = "x" })
        r.page(Query(), 1)
        assertTrue(r.saved(Query())!!.second.missing!!.startsWith("AniList ("))
        val sent = requests.size
        r.page(Query(), 1)
        assertTrue("opening again retries", requests.size > sent)
    }

    @Test fun switchedOffAccountStillListsTitles() {
        val off = object : Settings by settings {
            override val mangaBakaToken = ""
            override val aniListUser = "x"
            override val useAniList = false
        }
        val r = recommender(off)
        val q = Query(useAniList = false)
        val recs = r.page(q, 1).first
        assertTrue(recs.isNotEmpty())
        assertEquals("AniList", r.saved(q)!!.second.switchedOff)
        assertEquals("Matches your filters (not a personal pick)", r.why[recs.first().url])
        assertTrue("no account is asked", requests.none { "/my/" in it.url.encodedPath || "anilist" in it.url.host })
    }

    @Test fun everythingSwitchedOffSaysSo() {
        val off = object : Settings by settings {
            override val useMangaBaka = false
            override val aniListUser = "x"
            override val useAniList = false
        }
        val e = org.junit.Assert.assertThrows(ApiException::class.java) { recommender(off).page(Query(), 1) }
        assertTrue(e.message!!.startsWith("No picks, as MangaBaka and AniList are switched off"))
    }

    @Test fun noAccountAsksForOne() {
        val none = object : Settings by settings { override val mangaBakaToken = "" }
        val e = org.junit.Assert.assertThrows(ApiException::class.java) { recommender(none).page(Query(), 1) }
        assertTrue(e.message!!.startsWith("Add your MangaBaka token"))
    }

    @Test fun freshnessMessages() {
        assertEquals("Picks updated just now: 3 new", Freshness.message(null, null, 3))
        assertEquals("Picks updated just now: nothing new since last time", Freshness.message(null, null, 0))
        assertTrue("12 min ago" in Freshness.message(12 * 60_000L + 5, null, null))
        assertEquals("No picks from AniList (timed out). Open the list again to retry", Freshness.message(null, "AniList (timed out)", null))
    }

    @Test fun briefServerErrorIsRetried() {
        forYouStatus = 503
        failures = 1
        val r = recommender()
        assertEquals("T11", r.page(Query(), 1).first.first().title)
        assertEquals(null, r.saved(Query())!!.second.missing)
    }

    @Test fun lastingErrorSaysWhy() {
        forYouStatus = 503
        val e = assertThrows(ApiException::class.java) { titles(Query()) }
        assertEquals("server error 503", reasonOf(e))
        assertEquals("timed out", reasonOf(java.net.SocketTimeoutException()))
    }

    @Test fun trendSortAppliesToPicksThenMore() {
        assertEquals(listOf("T13", "T11", "T12", "T20"), titles(Query(sort = "trending_7d")))
        val more = requests.last { it.url.encodedPath.endsWith("/series/search") }
        assertEquals("trending_7d", more.url.queryParameter("sort_by"))
    }

    @Test fun pageWithNoMatchIsSkippedNotShownUnfiltered() {
        // Search only ever returns Action titles here
        val q = Query(mode = ListMode.SEARCH, includeGenres = listOf(GENRES.first { it.name == "Romance" }))
        assertEquals(emptyList<String>(), titles(q))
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

    @Test fun picksSeenOnThreeDaysMoveDownUnlessSorted() {
        var saved = ""
        var day = 1L
        val seen = Seen({ saved }, { saved = it }, { day })
        fun open(s: Settings = settings, q: Query = Query()) =
            Recommender(MangaBaka(mbHttp, s), AniList(Http({ client }, 0, "AniList"), s), s, seen)
                .page(q, 1, pageSize = 1).first.map { it.title }
        repeat(3) {
            assertEquals(listOf("T11"), open())
            day++
        }
        assertEquals(listOf("T12"), open())
        assertEquals("switched off", listOf("T11"), open(object : Settings by settings { override val sinkSeen = false }))
        assertEquals("a chosen sort is kept", listOf("T12"), open(q = Query(sort = "score_desc")))
    }

    @Test fun relatedTitlesFollowTheFiltersAndSayWhy() {
        val r = recommender()
        // 13 is the one opened, and is also in its own similar list
        val recs = r.related("/al/13", Query(hideListed = false))
        assertEquals(listOf("T20"), recs.map { it.title })
        assertEquals("Similar to T13", r.why[recs.single().url])
        assertTrue(r.related("/al/13", Query(hideListed = false, excludeGenres = listOf(action))).isEmpty())
    }
}
