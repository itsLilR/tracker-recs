package eu.kanade.tachiyomi.extension.all.trackerrecs

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** NSFW picks: based on the adult titles on the list, ranked by shared tags, minus the "Never show" genres. */
class TasteTest {
    private fun g(name: String) = NEVER_SHOW_CHOICES.first { it.name.substringBefore(" (") == name }
    private fun rec(id: Int, vararg tags: Int) = Rec(mbId = id, tagIds = tags.toSet())

    private open class Cfg(val mode: ContentMode = ContentMode.NSFW) : Settings {
        override val mangaBakaToken = "test"
        override val aniListUser = ""
        override val useMangaBaka = true
        override val useAniList = false
        override val allowedRatings = mode.ratings
        override val titleLanguage = "en"
        override val hideListed = true
        override val seedCount = 25
    }

    @Test fun sharedTagsCountMoreThanTagsOnEverything() {
        val liked = listOf(rec(1, 10, 358), rec(2, 10, 358), rec(3, 10, 5))
        val gyaru = rec(4, 10, 358)
        val plain = rec(5, 10, 77)
        val s = Taste(liked, listOf(gyaru, plain, rec(6, 10), rec(7, 10))).scores(listOf(gyaru, plain))
        assertEquals(1.0, s.getValue(gyaru), 0.001)
        assertTrue(s.getValue(plain) < 0.5)
        assertEquals(listOf("Gyaru"), Taste.favourites(liked, 4).map { it.name })
    }

    @Test fun neverShowIsGoneEverywhere() {
        val cfg = object : Cfg() { override val neverShow = listOf(g("Boys Love"), g("Rape")) }
        for (mode in ListMode.values()) assertEquals(cfg.neverShow, defaultQuery(cfg, mode).excludeGenres)
        val f = buildFilters(cfg)
        assertEquals(cfg.neverShow, f.toQuery("some title", cfg, ListMode.FOR_YOU).excludeGenres)
        assertFalse(f.filterIsInstance<GenreFilter>().flatMap { it.state }.any { it.genre in cfg.neverShow })
        val tags = listOf(OtherGenres.Tag(305, "Danmei", 9))
        for (typed in listOf("Yaoi", "boys love", "Danmei")) {
            f.filterIsInstance<OtherGenresFilter>().first().state = typed
            assertTrue("is hidden" in assertThrows(ApiException::class.java) { f.toQuery("", cfg, ListMode.FOR_YOU) { tags } }.message!!)
        }
        val q = defaultQuery(cfg, ListMode.FOR_YOU)
        for (tag in listOf(180, 16, 23, 305)) assertFalse(q.matches(Rec(mbId = 1, contentRating = "pornographic", genresKnown = true, tagIds = setOf(10, tag))))
        assertFalse("AniList's name for it", q.matches(Rec(alId = 1, contentRating = "pornographic", genresKnown = true, tagIds = setOf(10), genres = setOf("Boys' Love"))))
        assertEquals(listOf("Boys Love"), NEVER_SHOW_DEFAULT.map { it.name })
        assertEquals(NEVER_SHOW_CHOICES.size, NEVER_SHOW_CHOICES.map { it.name }.toSet().size)
    }

    /** Checks full records, in every list and both modes, that no BL is left. */
    @Test fun liveNoHiddenGenres() {
        assumeTrue(System.getenv("LIVE_API") == "1")
        val c = OkHttpClient()
        val bl = g("Boys Love")
        for (mode in ContentMode.values()) {
            val cfg = object : Cfg(mode) { override val neverShow = NEVER_SHOW_DEFAULT }
            val mb = MangaBaka(Http({ c }, 2100, "MangaBaka"), cfg)
            val rec = Recommender(mb, AniList(Http({ c }, 1500, "AniList"), cfg), cfg)
            for (list in ListMode.values().filter { it != ListMode.FOR_YOU }) for (page in 1..2) {
                val q = defaultQuery(cfg, list).copy(text = if (list == ListMode.SIMILAR) "Citrus" else "")
                val got = rec.page(q, page).first
                val full = mb.batch(got.mapNotNull { it.mbId }).values
                println("NOBL $mode $list p$page: ${got.size} titles, ${full.count { it.has(bl) }} BL")
                assertTrue(full.none { it.has(bl) })
            }
        }
    }

    // ---- For you against canned replies: 1-3 adult and liked, 4 adult but dropped, 5 safe, 6 blocked

    private val requests = ArrayList<Request>()

    private fun series(id: Int, rating: String, vararg tags: Int) =
        """{"id":$id,"titles":[{"title":"T$id","language":"en"}],"type":"manga","content_rating":"$rating","rating":70,
           "tags":[${tags.joinToString { """{"id":$it,"name":"n$it"}""" }}]}"""

    private val known = mapOf(
        1 to series(1, "pornographic", 10, 358), 2 to series(2, "pornographic", 10, 358), 3 to series(3, "pornographic", 10),
        4 to series(4, "pornographic", 10), 5 to series(5, "safe", 39), 6 to series(6, "pornographic", 334),
        21 to series(21, "pornographic", 10, 999), 22 to series(22, "pornographic", 10, 358),
        23 to series(23, "pornographic", 10, 232), 24 to series(24, "pornographic", 162), 30 to series(30, "pornographic", 10),
    )

    private fun client(library: List<Int>) = OkHttpClient.Builder().addInterceptor { chain ->
        val r = chain.request().also { requests += it }
        val path = r.url.encodedPath
        val body = when {
            path.endsWith("/my/series/recommendations") -> """{"results":[{"id":30,"titles":[]}],"pagination":{}}"""
            path.endsWith("/my/library") -> """{"data":[${library.joinToString { """{"entry":{"series_id":$it,"state":"${if (it == 4) "dropped" else "completed"}"},"series":{"id":$it${if (it == 5) ""","content_rating":"safe"""" else ""}}}""" }}],"pagination":{}}"""
            path.endsWith("/series/batch") -> """{"data":[${r.url.queryParameterValues("id").joinToString { known.getValue(it!!.toInt()) }}]}"""
            path.endsWith("/similar") -> """{"data":[${listOf(21, 22, 23, 24, 2).joinToString { """{"series":${known[it]}}""" }}]}"""
            else -> """{"data":[],"pagination":{}}"""
        }
        Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(200).message("x")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }.build()

    private fun forYou(cfg: Settings, library: List<Int>): List<String> {
        val c = client(library)
        val rec = Recommender(MangaBaka(Http({ c }, 0, "MangaBaka", usesToken = true), cfg), AniList(Http({ c }, 0, "AniList"), cfg), cfg)
        return rec.page(defaultQuery(cfg, ListMode.FOR_YOU), 1).first.map { it.title }
    }

    @Test fun picksComeFromAdultTitlesAndSharedTagsWin() {
        val got = forYou(Cfg(), (1..6).toList())
        assertEquals("the gyaru title shares the most", "T22", got.first())
        assertFalse("listed or school-age", got.any { it in listOf("T2", "T24") })
        assertTrue("MangaBaka's own picks stay in", "T30" in got)
        val asked = requests.filter { it.url.encodedPath.endsWith("/similar") }.map { it.url.pathSegments[2].toInt() }
        assertEquals("only liked adult titles are used", listOf(1, 2, 3), asked.sorted())
        assertFalse("T23" in forYou(object : Cfg() { override val neverShow = listOf(g("Netorare")) }, (1..6).toList()))
    }

    @Test fun fallsBackWithFewAdultTitlesAndInSfwMode() {
        assertEquals(listOf("T30"), forYou(Cfg(), listOf(1, 5)))
        requests.clear()
        forYou(Cfg(ContentMode.SFW), (1..6).toList())
        assertFalse(requests.any { it.url.encodedPath.endsWith("/similar") })
    }

    /** Uses well known public titles in place of a list, since For you itself needs a token. */
    @Test fun liveAdultPicks() {
        assumeTrue(System.getenv("LIVE_API") == "1")
        val cfg = Cfg()
        val c = OkHttpClient()
        val mb = MangaBaka(Http({ c }, 700, "MangaBaka"), cfg)
        val rec = Recommender(mb, AniList(Http({ c }, 800, "AniList"), cfg), cfg)
        for (show in NsfwShow.values()) {
            val q = defaultQuery(cfg, ListMode.FOR_YOU).show(show)
            // Everything liked shares the Gyaru tag, so picks should lean that way
            val liked = mb.withGenre(g("Gyaru"), q).take(12)
            val got = LinkedHashMap<Int, Rec>()
            val start = System.currentTimeMillis()
            rec.adultPicks({ r -> r.mbId?.let { got.putIfAbsent(it, r) } }, liked, q, withAniList = true)
            val ok = got.values.filter(q::matches).filter { r -> liked.none { it.mbId == r.mbId } }
            val taste = Taste(liked, ok).scores(ok)
            val top = ok.sortedByDescending { taste[it] }.take(20)
            fun share(l: List<Rec>) = l.count { 358 in it.tagIds.orEmpty() } * 100 / l.size.coerceAtLeast(1)
            println("LIVE $show: ${liked.size} liked, ${got.size} found, ${ok.size} pass, doujinshi ${ok.count { 24 in it.tagIds.orEmpty() }}, " +
                "gyaru in all ${share(ok)}%, in top 20 ${share(top)}%, ${(System.currentTimeMillis() - start) / 1000}s, favourites ${Taste.favourites(liked, 4).map { it.name }}")
            assertTrue("$show finds enough", ok.size >= 40)
            assertTrue(ok.none { r -> r.tagIds.orEmpty().any { it in BLOCKED_TAGS_NSFW } })
            assertTrue(share(top) >= share(ok))
        }
    }
}
