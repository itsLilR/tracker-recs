package eu.kanade.tachiyomi.extension.all.trackerrecs

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import org.junit.Assert.assertEquals
import org.junit.Test

/** The default filters chosen in the settings. */
class DefaultsTest {
    private class Cfg(override var defaults: Defaults = Defaults()) : Settings {
        override val mangaBakaToken = ""
        override val aniListUser = ""
        override var useMangaBaka = true
        override val useAniList = true
        override val allowedRatings = ContentMode.SFW.ratings
        override val titleLanguage = "en"
        override val hideListed = true
        override val seedCount = 50
    }

    private val chosen = Defaults(
        sort = "score_desc",
        types = setOf("manhwa"),
        statuses = setOf("completed"),
        excludeStatuses = setOf("hiatus"),
        yearFrom = 2015,
        yearTo = 2025,
        minRating = 70,
        minChapters = 50,
    )

    private fun query(settings: Settings, text: String = "", filters: FilterList = buildFilters(settings)) =
        filters.toQuery(text, settings, ListMode.FOR_YOU)

    private fun assertChosen(q: Query) {
        assertEquals(chosen.types, q.types)
        assertEquals(chosen.statuses, q.statuses)
        assertEquals(chosen.excludeStatuses, q.excludeStatuses)
        assertEquals(chosen.yearFrom, q.yearFrom)
        assertEquals(chosen.yearTo, q.yearTo)
        assertEquals(chosen.minRating, q.minRating)
        assertEquals(chosen.minChapters, q.minChapters)
    }

    @Test fun filtersAndTabsStartOnTheDefaults() {
        val s = Cfg(chosen)
        val browsed = query(s)
        assertChosen(browsed)
        assertEquals("score_desc", browsed.sort)
        assertEquals(browsed, defaultQuery(s, ListMode.FOR_YOU))
        val latest = defaultQuery(s, ListMode.TRENDING_7D)
        assertChosen(latest)
        assertEquals("relevance_desc", latest.sort)
    }

    @Test fun defaultsNeverAddOrMoveFilters() {
        fun shape(s: Settings) = buildFilters(s).map { f ->
            f.name to (f.state as? List<*>)?.map { (it as Filter<*>).name }
        }
        assertEquals(shape(Cfg()), shape(Cfg(chosen)))
    }

    @Test fun aTitleSearchIgnoresTheDefaults() {
        val q = query(Cfg(chosen), "Mind Sea")
        assertEquals(ListMode.SEARCH, q.mode)
        assertEquals("relevance_desc", q.sort)
        assertEquals(Query.DEFAULT_TYPES, q.types)
        assertEquals(emptySet<String>(), q.statuses + q.excludeStatuses)
        assertEquals(listOf(null, null, null, null), listOf(q.yearFrom, q.yearTo, q.minRating, q.minChapters))
    }

    @Test fun aFilterChangedByHandStillNarrowsTheSearch() {
        val s = Cfg(chosen)
        val f = buildFilters(s)
        f.filterIsInstance<MinChaptersFilter>().first().state = "100"
        val q = query(s, "Mind Sea", f)
        assertEquals(100, q.minChapters)
        assertEquals(null, q.minRating)
    }

    @Test fun clearingAFilterRemovesTheDefault() {
        val s = Cfg(chosen)
        val f = buildFilters(s)
        f.filterIsInstance<MinChaptersFilter>().first().state = ""
        f.filterIsInstance<MinRatingFilter>().first().state = 0
        val q = query(s, filters = f)
        assertEquals(null, q.minChapters)
        assertEquals(null, q.minRating)
    }

    @Test fun changedSettingsShowInAListTheAppAlreadyHas() {
        val s = Cfg()
        val held = HeldFilters { buildFilters(s) }
        val list = held.give()
        list.filterIsInstance<YearTo>().first().state = "2020"
        s.defaults = chosen.copy(yearTo = null)
        s.useMangaBaka = false
        held.update()
        val q = query(s, filters = list)
        assertEquals(chosen.types, q.types)
        assertEquals(chosen.statuses, q.statuses)
        assertEquals(chosen.excludeStatuses, q.excludeStatuses)
        assertEquals(chosen.yearFrom, q.yearFrom)
        assertEquals(chosen.minRating, q.minRating)
        assertEquals(chosen.minChapters, q.minChapters)
        assertEquals("score_desc", q.sort)
        assertEquals(false, q.useMangaBaka)
        // Changed by hand, and no setting for it changed
        assertEquals(2020, q.yearTo)
    }

    @Test fun anEarlierListFollowsEvenIfAnotherIsAskedForFirst() {
        val s = Cfg()
        val held = HeldFilters { buildFilters(s) }
        val first = held.give()
        s.defaults = chosen
        held.give()
        assertChosen(query(s, filters = first))
    }

    @Test fun boxesShowWhatIsSwitchedOff() {
        val s = Cfg().apply { useMangaBaka = false }
        assertEquals(false, buildFilters(s).filterIsInstance<UseMangaBakaFilter>().first().state)
        assertEquals(query(s), defaultQuery(s, ListMode.FOR_YOU))
    }

    @Test fun aStatusBothShownAndHiddenIsHidden() {
        val s = Cfg(Defaults(statuses = setOf("completed", "hiatus"), excludeStatuses = setOf("hiatus")))
        for (q in listOf(query(s), defaultQuery(s, ListMode.FOR_YOU))) {
            assertEquals(setOf("completed"), q.statuses)
            assertEquals(setOf("hiatus"), q.excludeStatuses)
        }
    }
}
