package eu.kanade.tachiyomi.extension.all.trackerrecs

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Does every filter really change and constrain the results, in every list, in both content modes?
 * Results are checked against each title's own full record, fetched separately from the list.
 * Live part needs LIVE_API=1; "For you" also needs ANILIST_USER (any public profile).
 */
class FilterTest {
    private class Cfg(val mode: ContentMode, user: String = "") : Settings {
        override val mangaBakaToken = System.getenv("MANGABAKA_TOKEN").orEmpty()
        override val aniListUser = user
        override val useMangaBaka = true
        override val useAniList = true
        override val allowedRatings = mode.ratings
        override val titleLanguage = "en"
        override val hideListed = true
        override val seedCount = 50
    }

    private fun g(name: String) = GENRES.first { it.name == name }

    @Test fun missingDataNeverSlipsThroughAFilter() {
        val bare = Rec(mbId = 1, contentRating = "safe")
        assertTrue(Query().matches(bare))
        assertFalse(Query(includeGenres = listOf(g("Action"))).matches(bare))
        assertFalse(Query(excludeGenres = listOf(g("Action"))).matches(bare))
        assertFalse(Query(yearFrom = 2015).matches(bare))
        assertFalse(Query(statuses = setOf("completed")).matches(bare))
        assertFalse(Query().matches(Rec(mbId = 1)))
    }

    @Test fun blockedTagsAreNeverShown() {
        for (mode in ContentMode.values()) for (rating in mode.ratings) {
            val q = Query(contentRatings = mode.ratings)
            assertTrue(q.matches(Rec(mbId = 1, contentRating = rating, genresKnown = true, tagIds = setOf(39))))
            BLOCKED_TAGS.forEach {
                assertFalse(q.matches(Rec(mbId = 1, contentRating = rating, genresKnown = true, tagIds = setOf(39, it))))
            }
        }
        // Tags unknown: can't be checked, so not shown in NSFW mode
        assertFalse(Query(contentRatings = ContentMode.NSFW.ratings).matches(Rec(alId = 1, contentRating = "pornographic", genresKnown = true)))
    }

    @Test fun genreNamesAndIdsAreUnique() {
        assertEquals(GENRES.size, GENRES.map { it.name }.toSet().size)
        assertEquals(GENRES.size, GENRES.map { it.mbTagId }.toSet().size)
        assertTrue(GENRES.none { it.mbTagId in BLOCKED_TAGS_NSFW })
    }

    @Test fun sortsLocally() {
        val a = Rec(mbId = 1, rating = 70.0, startDate = "2020-01-01").apply { popularityRank = 5 }
        val b = Rec(mbId = 2, rating = 90.0, startDate = "2010-01-01").apply { popularityRank = 9 }
        assertEquals(listOf(a, b), sortRecs(listOf(a, b), "relevance_desc"))
        assertEquals(listOf(b, a), sortRecs(listOf(a, b), "score_desc"))
        assertEquals(listOf(a, b), sortRecs(listOf(b, a), "popularity_asc"))
        assertEquals(listOf(b, a), sortRecs(listOf(a, b), "published_start_date_asc"))
        val c = Rec(alId = 3).apply { alPopularity = 100 }
        val d = Rec(alId = 4).apply { alPopularity = 90000 }
        assertEquals(listOf(d, c), sortRecs(listOf(c, d), "popularity_asc"))
    }

    @Test fun trendSortUsesReadersGainedThenRank() {
        val a = Rec(alId = 1)
        val b = Rec(alId = 2)
        val c = Rec(mbId = 3).apply { popularityRank = 50; rankWeekAgo = 100; rankMonthAgo = 40 }
        val d = Rec(mbId = 4).apply { popularityRank = 10050; rankWeekAgo = 10100; rankMonthAgo = 20000 }
        val none = Rec(mbId = 5)
        assertEquals(listOf(b, a), sortByTrend(listOf(a, b), 7, mapOf(1 to 5, 2 to 900)))
        assertEquals(listOf(c, d, none), sortByTrend(listOf(none, d, c), 7, emptyMap()))
        assertEquals(listOf(d, c, none), sortByTrend(listOf(none, c, d), 30, emptyMap()))
    }

    @Test fun genreGroupsAreSeparate() {
        fun offered(nsfw: Boolean) = GenreKind.values().flatMap { genresFor(it, nsfw) }.map { it.name }
        val sfw = offered(false)
        val nsfw = offered(true)
        assertTrue(GENRES.filter { it.kind == GenreKind.NSFW }.none { it.name in sfw })
        assertTrue(GENRES.filter { it.kind == GenreKind.MATURE }.none { it.name in nsfw })
        assertTrue("Femdom" in nsfw && "Ecchi" in sfw && "Romance" in sfw && "Romance" in nsfw)
        // Every filter list the app would really show
        for (m in ContentMode.values()) {
            val shown = buildFilters(Cfg(m)).filterIsInstance<GenreFilter>().flatMap { g -> g.state.map { it.genre.name } }
            assertEquals(offered(m == ContentMode.NSFW).toSet(), shown.toSet())
            assertEquals(m == ContentMode.NSFW, buildFilters(Cfg(m)).any { it is NsfwShowFilter })
        }
    }

    @Test fun filterWordingDoesNotOverlap() {
        for (m in ContentMode.values()) {
            val filters = buildFilters(Cfg(m))
            val names = filters.filter { it !is Filter.Header && it !is Filter.Separator }.map { it.name }
            assertEquals(names.size, names.toSet().size)
            // No choice may appear in two places
            val choices = filters.flatMap { f ->
                when (f) {
                    is Filter.Select<*> -> f.values.map { it.toString() }
                    is Filter.Group<*> -> f.state.map { (it as Filter<*>).name }
                    else -> listOf(f.name)
                }
            }.map { it.substringBefore(" (").lowercase() }.filter { it.isNotBlank() }
            assertEquals(emptyList<String>(), choices.groupBy { it }.filter { it.value.size > 1 }.keys.toList())
        }
    }

    @Test fun anyOtherGenreCanBeTyped() {
        val tags = listOf(OtherGenres.Tag(900, "Zombies", 50), OtherGenres.Tag(901, "Zombie Apocalypse", 9), OtherGenres.Tag(902, "Military", 5), OtherGenres.Tag(903, "Military", 80), OtherGenres.Tag(16, "Yaoi", 9), OtherGenres.Tag(28, "Lolicon", 9))
        fun q(text: String): Query {
            val f = buildFilters(Cfg(ContentMode.NSFW))
            f.filterIsInstance<OtherGenresFilter>().first().state = text
            return f.toQuery("", Cfg(ContentMode.NSFW), ListMode.FOR_YOU) { tags }
        }
        val got = q("zombies, military , -Nakadashi, netorare")
        assertEquals(listOf(900, 903, 232), got.includeGenres.map { it.mbTagId })
        assertEquals(listOf(169), got.excludeGenres.map { it.mbTagId })
        assertEquals("same text, same saved list", got, q("Zombies,Military,-nakadashi,Netorare"))
        assertEquals(Query(contentRatings = ContentMode.NSFW.ratings), q(" , "))
        val wrong = org.junit.Assert.assertThrows(ApiException::class.java) { q("zombie") }
        assertEquals("No genre called \"zombie\". Did you mean Zombies / Zombie Apocalypse?", wrong.message)
        org.junit.Assert.assertThrows(ApiException::class.java) { q("Lolicon") }
    }

    private inline fun <reified F> List<Filter<*>>.the() = filterIsInstance<F>().first()

    @Test fun statusesCanBeExcluded() {
        val f = buildFilters(Cfg(ContentMode.SFW))
        f.the<StatusFilter>().state.filter { it.value in setOf("cancelled", "hiatus") }.forEach { it.state = Filter.TriState.STATE_EXCLUDE }
        val q = f.toQuery("", Cfg(ContentMode.SFW), ListMode.FOR_YOU)
        fun rec(status: String?) = Rec(mbId = 1, contentRating = "safe", status = status)
        assertTrue(listOf("releasing", "completed", "upcoming", STATUS_UNKNOWN, null).all { q.matches(rec(it)) })
        assertTrue(listOf("cancelled", "hiatus").none { q.matches(rec(it)) })
        val mb = MangaBaka(Http({ client }, 0, "MangaBaka"), Cfg(ContentMode.SFW))
        fun sent(q: Query) = mb.filterParams(q).filter { it.first == "status" }.map { it.second }
        assertEquals(listOf("releasing", "completed", "upcoming", STATUS_UNKNOWN), sent(q))
        assertEquals(listOf("completed"), sent(q.copy(statuses = setOf("completed"))))
        assertEquals(emptyList<String>(), sent(Query()))
    }

    @Test fun minimumChapters() {
        fun q(text: String): Query {
            val f = buildFilters(Cfg(ContentMode.SFW))
            f.the<MinChaptersFilter>().state = text
            return f.toQuery("", Cfg(ContentMode.SFW), ListMode.FOR_YOU)
        }
        fun rec(chapters: Int?) = Rec(mbId = 1, contentRating = "safe", chapters = chapters)
        assertTrue(q(" 50 ").matches(rec(50)))
        assertFalse(q("50").matches(rec(49)))
        assertFalse("unknown count", q("50").matches(rec(null)))
        for (any in listOf("", "0", "abc")) assertTrue(q(any).matches(rec(null)))
    }

    @Test fun presetsBringBackEveryFilter() {
        for (mode in ContentMode.values()) {
            val cfg = Cfg(mode)
            val f = buildFilters(cfg)
            // Change every filter there is
            f.forEach { x ->
                when (x) {
                    is RefreshFilter, is PresetFilter, is SavePresetFilter -> {}
                    is Filter.Select<*> -> x.state = 1
                    is Filter.CheckBox -> x.state = !x.state
                    is OtherGenresFilter -> x.state = "Gyaru"
                    is Filter.Text -> x.state = "12"
                    is Filter.Group<*> -> x.state.forEachIndexed { i, y ->
                        if (y is Filter.TriState) y.state = i % 3
                        if (y is Filter.CheckBox) y.state = i % 2 == 1
                    }
                    else -> {}
                }
            }
            f.the<SavePresetFilter>().state = " Mine "
            val wanted = f.toQuery("", cfg, ListMode.FOR_YOU)
            val saved = Presets.read(Presets.write(listOf(f.takeNewPreset(mode)!!)))
            assertEquals("Mine", saved.single().name)
            assertEquals("saved only once", null, f.takeNewPreset(mode))

            val with = object : Settings by cfg { override val presets = saved }
            val g = buildFilters(with)
            assertNotEquals(wanted, g.toQuery("", with, ListMode.FOR_YOU))
            g.the<PresetFilter>().state = 1
            g.loadPicked(with)
            assertEquals(f.values().toString(), g.values().toString())
            assertEquals(wanted, g.toQuery("", with, ListMode.FOR_YOU))
            // Changes made after loading count, also when the next page is asked for
            g.the<SortFilter>().state = 2
            g.loadPicked(with)
            assertEquals(SORTS[2].second, g.toQuery("", with, ListMode.FOR_YOU).sort)
        }
    }

    @Test fun oldPresetsKeepWorkingWithNewFilters() {
        val cfg = Cfg(ContentMode.SFW)
        val f = buildFilters(cfg)
        f.the<MinChaptersFilter>().state = "50"
        f.load(org.json.JSONObject("""{"sort":"popularity_asc","genres":["9","123456"]}"""), cfg)
        assertEquals(Query(sort = "popularity_asc", includeGenres = listOf(g("Romance")), contentRatings = ContentMode.SFW.ratings), f.toQuery("", cfg, ListMode.FOR_YOU))
    }

    @Test fun presetNamesAreReplacedPerMode() {
        fun p(name: String, mode: ContentMode, sort: String) = Preset(name, mode, org.json.JSONObject().put("sort", sort))
        var all = listOf(p("Romance", ContentMode.SFW, "a"), p("Other", ContentMode.SFW, "b"))
        all = Presets.add(all, p("romance", ContentMode.SFW, "c"))
        all = Presets.add(all, p("Romance", ContentMode.NSFW, "d"))
        assertEquals(listOf("c", "b", "d"), all.map { it.values.getString("sort") })
        assertEquals(emptyList<Preset>(), Presets.read(null))
        assertEquals(emptyList<Preset>(), Presets.read("not json"))
    }

    @Test fun nsfwShowSplitsDoujinshiFromManga() {
        val q = Query(contentRatings = ContentMode.NSFW.ratings)
        fun rec(type: String, vararg tags: Int) = Rec(mbId = 1, type = type, contentRating = "pornographic", genresKnown = true, tagIds = tags.toSet())
        val only = q.show(NsfwShow.DOUJINSHI_ONLY)
        val without = q.show(NsfwShow.NO_DOUJINSHI)
        assertTrue(only.matches(rec("manga", 24)) && !only.matches(rec("manhwa", 10)))
        assertTrue(without.matches(rec("manhwa", 10)) && !without.matches(rec("manga", 24)) && !without.matches(rec("other", 10)))
        assertEquals("SFW is untouched", Query(), Query().show(NsfwShow.DOUJINSHI_ONLY))
        // The setting is the default, and the filter overrides it
        val set = object : Settings by Cfg(ContentMode.NSFW) { override val nsfwShow = NsfwShow.DOUJINSHI_ONLY }
        assertEquals(listOf(DOUJINSHI), defaultQuery(set, ListMode.FOR_YOU).includeGenres)
        val f = buildFilters(set)
        assertEquals(defaultQuery(set, ListMode.FOR_YOU), f.toQuery("", set, ListMode.FOR_YOU))
        f.filterIsInstance<NsfwShowFilter>().first().state = NsfwShow.NO_DOUJINSHI.ordinal
        assertEquals(listOf(DOUJINSHI), f.toQuery("", set, ListMode.FOR_YOU).excludeGenres)
    }

    @Test fun longTitlesAreSplitIntoNames() {
        val long = "(C99) [Circle (Artist)] Romaji no Namae | English Name (Parody) [English] [Digital]"
        assertEquals(listOf(long, "Romaji no Namae", "English Name"), LongTitle.searches(long))
        assertEquals(listOf("Solo Leveling"), LongTitle.searches(" Solo Leveling "))
        assertEquals(listOf("[Oshi no Ko]"), LongTitle.searches("[Oshi no Ko]"))
        assertEquals(listOf(""), LongTitle.searches(""))
        assertEquals(setOf("circle", "artist"), LongTitle.people(long))
        assertEquals(emptySet<String>(), LongTitle.people("Solo Leveling"))
        assertEquals("A Romaji Name - An English Name".let { listOf(it, "A Romaji Name", "An English Name") }, LongTitle.searches("A Romaji Name - An English Name"))
    }

    // ------------------------------------------------------------------ live

    @Test fun liveLongTitleSearch() {
        assumeTrue(System.getenv("LIVE_API") == "1")
        val cfg = Cfg(ContentMode.NSFW)
        val mb = MangaBaka(Http({ client }, 2100, "MangaBaka"), cfg)
        val rec = Recommender(mb, AniList(Http({ client }, 1500, "AniList"), cfg), cfg)
        val base = Query(mode = ListMode.SEARCH, contentRatings = cfg.allowedRatings)
        for (t in listOf("[Itto] Ookami Shounen | The Boy Who Cried Wolf (Original) [English] [Digital]", "(C99) [Circle (Artist)] Futanari no Elf [English]")) {
            val r = rec.page(base.copy(text = t), 1).first
            println("LONG $t -> ${r.map { it.title }}")
            assertTrue(t, r.isNotEmpty())
            val similar = mb.findByTitle(t)
            println("SIMILAR TO ${similar?.title} by ${similar?.authors}")
            assertTrue(t, similar?.title in listOf("The Boy Who Cried Wolf", "Futanari no Elf"))
        }
    }

    /** The counts behind "Popular this week / month" for AniList's picks. */
    @Test fun liveReadersGained() {
        assumeTrue(System.getenv("LIVE_API") == "1")
        val cfg = Cfg(ContentMode.SFW)
        val al = AniList(Http({ client }, 1500, "AniList"), cfg)
        val ids = listOf(30013, 105398, 132029, 30002)
        val week = al.readersGained(ids, 7)
        val month = al.readersGained(ids, 30)
        println("GAINED week=$week month=$month")
        assertTrue(week.size >= 3 && month.size >= 3)
        assertTrue(ids.sumOf { month[it] ?: 0 } > ids.sumOf { week[it] ?: 0 })
    }

    private val client = OkHttpClient()

    /** Runs one query and checks every result against its own full record. */
    private fun check(label: String, cfg: Cfg, q: Query, rec: Recommender, mb: MangaBaka, minResults: Int = 1): List<String> {
        val r = rec.page(q, 1).first
        val full = mb.batch(r.mapNotNull { it.mbId })
        val bad = r.filter { x -> 
            val f = x.mbId?.let { full[it] } ?: x
            // Brand-new titles with no tags yet can't be said to have an excluded genre
            val untagged = !f.genresKnown && q.includeGenres.isEmpty() && !q.nsfw
            !q.copy(types = emptySet(), excludeGenres = if (untagged) emptyList() else q.excludeGenres).matches(f)
        }
        println("CHECK %-6s %-44s %3d results, %d wrong  e.g. %s".format(cfg.mode, label, r.size, bad.size, r.take(3).joinToString(" | ") { it.title.take(28) }))
        bad.take(5).forEach { b -> val f = full[b.mbId] ?: b; println("   WRONG ${b.url} rating=${f.contentRating} year=${f.year} status=${f.status} score=${f.rating} genres=${f.genres} because=${b.reasons}") }
        assertTrue("$label: only ${r.size} results", r.size >= minResults)
        assertEquals(label, emptyList<String>(), bad.map { it.title })
        return r.map { it.url }
    }

    @Test fun liveEveryFilterInEveryList() {
        assumeTrue(System.getenv("LIVE_API") == "1")
        val user = System.getenv("ANILIST_USER").orEmpty()
        val failures = ArrayList<String>()
        for (mode in ContentMode.values()) {
            val cfg = Cfg(mode, user)
            // Slower than the app: this fires far more searches than a person would (limit 30/min)
            val mb = MangaBaka(Http({ client }, 2100, "MangaBaka"), cfg)
            val rec = Recommender(mb, AniList(Http({ client }, 1500, "AniList"), cfg), cfg)
            fun run(label: String, q: Query, min: Int = 1): List<String> =
                try { check(label, cfg, q, rec, mb, min) } catch (e: Throwable) { failures += "$mode $label: ${e.message}"; println("FAIL $mode $label: ${e.message}"); emptyList() }

            val base = Query(contentRatings = mode.ratings)
            val lists = ListMode.values().filter { it != ListMode.SIMILAR && (it != ListMode.FOR_YOU || user.isNotBlank()) }
            for (list in lists) {
                val short = list == ListMode.RISING || list == ListMode.HIDDEN_GEMS // 20 titles from the server, so may filter to none
                val q = base.copy(mode = list)
                val none = run("$list no filter", q)
                val inc = run("$list +Romance", q.copy(includeGenres = listOf(g("Romance"))), if (short) 0 else 10)
                val exc = run("$list -Romance", q.copy(excludeGenres = listOf(g("Romance"))), if (short) 0 else 10)
                if (inc.any { it in exc }) failures += "$mode $list: include and exclude overlap"
                if (none == inc && none.any { it in exc } || inc == exc && inc.isNotEmpty()) failures += "$mode $list: genre filter changed nothing"
            }
            val b = base.copy(mode = if (user.isNotBlank()) ListMode.FOR_YOU else ListMode.SEARCH)
            run("two genres", b.copy(includeGenres = listOf(g("Romance"), g("Comedy"))))
            run("status completed", b.copy(statuses = setOf("completed")))
            run("not cancelled or hiatus", b.copy(excludeStatuses = setOf("cancelled", "hiatus")), 10)
            run("50+ chapters (10+ in NSFW)", b.copy(minChapters = if (mode == ContentMode.SFW) 50 else 10), 5)
            run("50+ chapters, popular, not cancelled", b.copy(sort = "popularity_asc", minChapters = 50, excludeStatuses = setOf("cancelled", "hiatus")), if (mode == ContentMode.SFW) 10 else 1)
            run("years 2018-2020", b.copy(yearFrom = 2018, yearTo = 2020))
            run("rating 75+", b.copy(minRating = 75))
            run("everything at once", b.copy(includeGenres = listOf(g("Romance")), excludeGenres = listOf(g("Tragedy")), statuses = setOf("completed"), yearFrom = 2012, minRating = 65))
            val orders = SORTS.map { (n, s) -> run("sort $n", b.copy(sort = s)) }
            // "Best match" may equal "Highest rated" when there are no personal picks
            if (orders.drop(1).toSet().size < orders.size - 1) failures += "$mode: two sorts gave the same list"
            val seed = if (mode == ContentMode.SFW) "Frieren" else "Nana to Kaoru"
            run("similar to $seed", base.copy(mode = ListMode.SIMILAR, text = seed))
            // AniList has no counts for running series, so this also needs MangaBaka's
            run("similar, 30+ chapters", base.copy(mode = ListMode.SIMILAR, text = seed, minChapters = 30), 5)
            run("similar +Fantasy/Romance", base.copy(mode = ListMode.SIMILAR, text = seed, includeGenres = listOf(g(if (mode == ContentMode.SFW) "Fantasy" else "Romance"))))
            if (mode == ContentMode.NSFW) {
                genresFor(GenreKind.NSFW, true).forEach { run("genre ${it.name}", b.copy(mode = ListMode.SEARCH, includeGenres = listOf(it)), 5) }
                run("typed genres", b.copy(mode = ListMode.SEARCH, includeGenres = OtherGenres.parse("yaoi, bondage", { mb.allTags }, BLOCKED_TAGS_NSFW).first), 5)
                for (what in NsfwShow.values().drop(1)) for (sort in listOf("popularity_asc", "trending_7d", "trending_30d")) {
                    run("${what.label} by $sort", b.copy(mode = ListMode.SEARCH, sort = sort).show(what), 5)
                }
            }
        }
        println("FAILURES: ${failures.size}")
        failures.forEach { println("  $it") }
        assertEquals(emptyList<String>(), failures)
    }

    @Test fun liveContentModesDontOverlap() {
        assumeTrue(System.getenv("LIVE_API") == "1")
        val lists = ContentMode.values().map { m ->
            val cfg = Cfg(m)
            val mb = MangaBaka(Http({ client }, 2100, "MangaBaka"), cfg)
            Recommender(mb, AniList(Http({ client }, 1500, "AniList"), cfg), cfg).page(Query(mode = ListMode.SEARCH, sort = "popularity_asc", contentRatings = m.ratings), 1).first.map { it.url }
        }
        assertNotEquals(lists[0], lists[1])
        assertTrue(lists[0].none { it in lists[1] })
    }
}
