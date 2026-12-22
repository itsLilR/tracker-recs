package eu.kanade.tachiyomi.animeextension.all.animetrackerrecs

import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Hits the real public AniList API. Skipped unless LIVE_API=1, so CI stays offline-safe.
 * Optional: ANILIST_USER=<public username> (read from the environment only) for the For-you check.
 */
class LiveApiTest {
    private val client = OkHttpClient()
    private val settings = object : Settings {
        override val aniListUser = System.getenv("ANILIST_USER").orEmpty()
        override val titleLanguage = "en"
        override val adult = false
        override val hideListed = true
        override val seedCount = 25
    }
    private val al = AniList(Http({ client }, 800, "AniList"), settings)
    private val rec = Recommender(al, settings)

    private fun live() = assumeTrue(System.getenv("LIVE_API") == "1")

    private fun show(label: String, recs: List<AnimeRec>) {
        println("== $label (${recs.size})")
        recs.take(10).forEach {
            println("  %-45s %-8s %s %s r=%s eps=%s next=%s votes=%d".format(
                it.title.take(45), it.format, it.year, it.status, it.rating?.toInt(), it.episodes, it.nextEpisode, it.votes))
        }
    }

    @Test fun trending() {
        live()
        val (recs, next) = rec.page(Query(mode = ListMode.TRENDING), 1)
        show("trending", recs)
        assertTrue(recs.size > 10 && next)
        assertTrue(recs.all { !it.isAdult })
    }

    @Test fun forYouWithoutUsernameShowsTrending() {
        live()
        assumeTrue(settings.aniListUser.isBlank())
        val (recs, _) = rec.page(Query(mode = ListMode.FOR_YOU), 1)
        assertTrue(recs.isNotEmpty())
    }

    @Test fun searchWithFilters() {
        live()
        val q = Query(mode = ListMode.SEARCH, text = "frieren")
        val (recs, _) = rec.page(q, 1)
        show("search frieren", recs)
        assertTrue(recs.any { it.title.contains("Frieren", ignoreCase = true) })

        val f = Query(mode = ListMode.SEARCH, includeGenres = setOf("Comedy"), excludeGenres = setOf("Ecchi"),
            formats = setOf("movie"), yearFrom = 2015, minRating = 70)
        val (filtered, _) = rec.page(f, 1)
        show("comedy movies 2015+ 70+", filtered)
        assertTrue(filtered.isNotEmpty())
        assertTrue(filtered.all { f.matches(it) })
    }

    @Test fun lists() {
        live()
        for (m in listOf(ListMode.POPULAR_SEASON, ListMode.TOP_RATED, ListMode.UPCOMING)) {
            val (recs, _) = rec.page(Query(mode = m), 1)
            show(m.label, recs)
            assertTrue(m.label, recs.isNotEmpty())
        }
    }

    @Test fun similarToATitle() {
        live()
        val (recs, _) = rec.page(Query(mode = ListMode.SIMILAR, text = "Frieren", hideListed = false), 1)
        show("similar to Frieren", recs)
        assertTrue(recs.size >= 5)
        assertTrue(recs.none { it.title.contains("Frieren", ignoreCase = true) })
        assertTrue(recs.all { it.votes > 0 })
    }

    @Test fun details() {
        live()
        val d = al.media(154587)
        println("details: ${d.title} studios=${d.studios} genres=${d.genres} eps=${d.episodes} status=${d.status}")
        assertTrue(d.title.isNotBlank() && d.studios.isNotEmpty() && !d.description.isNullOrBlank())
    }
}
