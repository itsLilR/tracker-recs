package eu.kanade.tachiyomi.extension.all.trackerrecs

import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Hits the real public APIs. Skipped unless LIVE_API=1, so CI stays offline-safe.
 * Optional: ANILIST_USER=<public username>, MANGABAKA_TOKEN=mb-... (read from the environment only).
 */
class LiveApiTest {
    private val client = OkHttpClient()
    private val settings = object : Settings {
        override val mangaBakaToken = System.getenv("MANGABAKA_TOKEN").orEmpty()
        override val aniListUser = System.getenv("ANILIST_USER").orEmpty()
        override val useMangaBaka = true
        override val useAniList = true
        override val allowedRatings = ContentMode.SFW.ratings
        override val titleLanguage = "en"
        override val hideListed = true
        override val seedCount = 25
    }
    private val mb = MangaBaka(Http({ client }, 400, "MangaBaka"), settings)
    private val al = AniList(Http({ client }, 800, "AniList"), settings)
    private val rec = Recommender(mb, al, settings)

    private fun live() = assumeTrue(System.getenv("LIVE_API") == "1")

    private fun show(label: String, recs: List<Rec>) {
        println("== $label (${recs.size})")
        recs.take(12).forEach {
            println("  %-45s %-8s %s %s r=%s score=%.3f mb=%.2f alVotes=%d %s".format(
                it.title.take(45), it.type, it.year, it.status, it.rating?.toInt(), it.score, it.mbScore, it.alVotes,
                it.reasons.joinToString("+")))
        }
    }

    @Test fun searchWithFilters() {
        live()
        val q = Query(mode = ListMode.SEARCH, sort = "score_desc", includeGenres = GENRES.filter { it.name == "Fantasy" },
            excludeGenres = GENRES.filter { it.name == "Romance" }, yearFrom = 2015, statuses = setOf("completed"), minRating = 80)
        val (recs, next) = rec.page(q, 1)
        show("search fantasy -romance 2015+ completed 80+", recs)
        assertTrue(recs.isNotEmpty() && next)
        assertTrue(recs.all { q.matches(it) })
    }

    @Test fun similarCombinesBothTrackers() {
        live()
        val q = Query(mode = ListMode.SIMILAR, text = "Frieren", hideListed = false)
        val (recs, _) = rec.page(q, 1)
        show("similar to Frieren", recs)
        assertTrue(recs.any { it.alVotes > 0 })
        assertTrue(recs.any { it.mbScore > 0 })
        println("  both trackers agree on: " + recs.filter { it.alVotes > 0 && it.mbScore > 0 }.map { it.title })
    }

    @Test fun discoverAndDetails() {
        live()
        show("hidden gems", rec.page(Query(mode = ListMode.HIDDEN_GEMS), 1).first)
        val d = mb.series(1995)
        println("details: ${d.title} genres=${d.genres} al=${d.alId} rating=${d.rating}")
        val a = al.media(118586)
        println("anilist: ${a.title} genres=${a.genres.take(6)} rating=${a.rating} authors=${a.authors}")
        assertTrue(d.genresKnown && a.title.isNotBlank())
    }

    @Test fun forYou() {
        live()
        assumeTrue(settings.aniListUser.isNotBlank() || settings.mangaBakaToken.isNotBlank())
        show("for you", rec.page(Query(mode = ListMode.FOR_YOU), 1).first)
    }
}
