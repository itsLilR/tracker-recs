package eu.kanade.tachiyomi.animeextension.all.animetrackerrecs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RankerTest {
    private fun rec(id: Int, rating: Double? = 70.0, adult: Boolean = false, genres: Set<String> = emptySet(), format: String = "TV") =
        AnimeRec(alId = id, title = "T$id", rating = rating, isAdult = adult, genres = genres, format = format, year = 2020)

    private fun seedRecs(seed: Int, vararg r: Pair<Int, AnimeRec>) = AniList.SeedRecs(seed, r.toList())

    private val seeds = listOf(Ranker.Seed(1, "One", "CURRENT"), Ranker.Seed(2, "Two", "COMPLETED"))

    @Test fun moreVotesRankHigher() {
        val out = Ranker.rank(seeds, listOf(seedRecs(1, 5 to rec(10), 50 to rec(11))), emptySet(), Query())
        assertEquals(listOf(11, 10), out.map { it.alId })
    }

    @Test fun communityRatingBreaksTies() {
        val out = Ranker.rank(seeds, listOf(seedRecs(1, 20 to rec(10, rating = 60.0), 20 to rec(11, rating = 90.0))), emptySet(), Query())
        assertEquals(11, out.first().alId)
    }

    @Test fun recommendedFromSeveralSeedsRises() {
        val out = Ranker.rank(
            seeds,
            listOf(seedRecs(1, 20 to rec(10), 22 to rec(11)), seedRecs(2, 20 to rec(10))),
            emptySet(),
            Query(),
        )
        assertEquals(10, out.first().alId)
        assertEquals(setOf("One", "Two"), out.first().because)
        assertEquals(40, out.first().votes)
    }

    @Test fun recentSeedsWeighMore() {
        assertTrue(Ranker.seedWeight(0, 10) > Ranker.seedWeight(9, 10))
        assertEquals(1.0, Ranker.seedWeight(0, 10), 1e-9)
        val out = Ranker.rank(seeds, listOf(seedRecs(1, 20 to rec(10)), seedRecs(2, 20 to rec(11))), emptySet(), Query())
        assertEquals(10, out.first().alId)
    }

    @Test fun rewatchCountsExtra() {
        assertTrue(Ranker.seedWeight(3, 10, "REPEATING") > Ranker.seedWeight(3, 10, "COMPLETED"))
    }

    @Test fun listedTitlesAreHidden() {
        val out = Ranker.rank(seeds, listOf(seedRecs(1, 20 to rec(10), 20 to rec(11))), setOf(10), Query())
        assertEquals(listOf(11), out.map { it.alId })
    }

    @Test fun nonPositiveVotesAreIgnored() {
        val out = Ranker.rank(seeds, listOf(seedRecs(1, 0 to rec(10), -3 to rec(11), 4 to rec(12))), emptySet(), Query())
        assertEquals(listOf(12), out.map { it.alId })
    }

    @Test fun contentSettingAndFiltersApply() {
        val recs = listOf(seedRecs(1, 9 to rec(10, adult = true), 9 to rec(11, genres = setOf("Romance")), 9 to rec(12, rating = 50.0), 9 to rec(13)))
        val sfw = Ranker.rank(seeds, recs, emptySet(), Query(adult = false, excludeGenres = setOf("Romance"), minRating = 60))
        assertEquals(listOf(13), sfw.map { it.alId })
        val adult = Ranker.rank(seeds, recs, emptySet(), Query(adult = true))
        assertEquals(listOf(10), adult.map { it.alId })
    }

    @Test fun missingRatingStillRanks() {
        assertTrue(Ranker.score(1.0, 1.0, null) > 0)
        assertTrue(Ranker.score(1.0, 1.0, 100.0) > Ranker.score(1.0, 1.0, 0.0))
    }

    @Test fun userScoresAreNotPartOfTheModel() {
        // The only list data the code reads is id, status, updatedAt, title.
        val fields = AniList.Entry::class.java.declaredFields.map { it.name }.toSet()
        assertFalse(fields.any { it.contains("score", ignoreCase = true) })
        assertEquals(setOf("mediaId", "status", "updatedAt", "title"), fields)
    }

    @Test fun browseVariables() {
        val today = LocalDate.of(2026, 5, 3)
        val v = BrowseVars.of(
            Query(
                mode = ListMode.POPULAR_SEASON, formats = setOf("tv", "movie"), statuses = setOf("RELEASING"),
                includeGenres = setOf("Action"), excludeGenres = setOf("Ecchi"), yearFrom = 2015, yearTo = 2020, minRating = 70,
            ),
            page = 2, perPage = 30, today = today,
        )
        assertEquals("SPRING", v.getString("season"))
        assertEquals(2026, v.getInt("seasonYear"))
        assertEquals("POPULARITY_DESC", v.getJSONArray("sort").getString(0))
        assertEquals(listOf("TV", "TV_SHORT", "MOVIE"), (0 until v.getJSONArray("format").length()).map { v.getJSONArray("format").getString(it) })
        assertEquals(20149999, v.getInt("from"))
        assertEquals(20210000, v.getInt("to"))
        assertEquals(69, v.getInt("minScore"))
        assertEquals(false, v.getBoolean("adult"))
        assertEquals(2, v.getInt("page"))
        assertFalse(v.has("search"))
    }

    @Test fun browseSortsAndSearch() {
        val today = LocalDate.of(2026, 1, 1)
        assertEquals("TRENDING_DESC", BrowseVars.of(Query(mode = ListMode.TRENDING), 1, 30, today).getJSONArray("sort").getString(0))
        assertEquals("SCORE_DESC", BrowseVars.of(Query(mode = ListMode.TOP_RATED), 1, 30, today).getJSONArray("sort").getString(0))
        assertTrue(BrowseVars.of(Query(mode = ListMode.TOP_RATED), 1, 30, today).has("minPop"))
        val up = BrowseVars.of(Query(mode = ListMode.UPCOMING, statuses = setOf("FINISHED")), 1, 30, today)
        assertEquals("NOT_YET_RELEASED", up.getJSONArray("status").getString(0))
        val s = BrowseVars.of(Query(mode = ListMode.SEARCH, text = " frieren "), 1, 30, today)
        assertEquals("frieren", s.getString("search"))
        assertEquals("SEARCH_MATCH", s.getJSONArray("sort").getString(0))
        // No search text: SEARCH_MATCH would be rejected by AniList
        assertEquals("POPULARITY_DESC", BrowseVars.of(Query(mode = ListMode.SEARCH, sort = "SEARCH_MATCH"), 1, 30, today).getJSONArray("sort").getString(0))
        assertTrue(BrowseVars.of(Query(adult = true), 1, 30, today).getBoolean("adult"))
    }

    @Test fun seasons() {
        assertEquals("WINTER" to 2026, Episodes.season(LocalDate.of(2026, 1, 15)))
        assertEquals("SPRING" to 2026, Episodes.season(LocalDate.of(2026, 4, 1)))
        assertEquals("SUMMER" to 2026, Episodes.season(LocalDate.of(2026, 9, 30)))
        assertEquals("FALL" to 2026, Episodes.season(LocalDate.of(2026, 12, 22)))
    }
}
