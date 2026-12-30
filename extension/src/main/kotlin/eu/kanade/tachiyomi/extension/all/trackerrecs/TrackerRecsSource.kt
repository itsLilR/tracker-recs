package eu.kanade.tachiyomi.extension.all.trackerrecs

import android.app.Application
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.widget.Toast
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import eu.kanade.tachiyomi.source.model.UpdateStrategy
import eu.kanade.tachiyomi.source.online.HttpSource

/**
 * The only class the app talks to (besides Filters.kt). Everything else is plain Kotlin over
 * OkHttp + org.json, so a new extensions-lib version should only ever need changes here.
 *
 * Uses the tachiyomix 1.6 suspend API only; see stub/README.md.
 */
class TrackerRecsSource : HttpSource(), ConfigurableSource {

    override val name = "Tracker Recs"
    override val lang = "all"
    override val baseUrl = "https://mangabaka.org"
    override val supportsLatest = true

    private val filterLists = HeldFilters { buildFilters(settings) }

    /** Kept here, as SharedPreferences only holds its listeners weakly. */
    private val onSettingsChanged = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
        // Restoring a backup made before 1.6.17 brings the old key back
        if (key == PrivateToken.OLD_KEY) PrivateToken.move(p)
        filterLists.update()
    }

    private val prefs: SharedPreferences by lazy {
        // The app stores source settings in "source_<id>". Looked up through the framework rather
        // than the app's DI container, which has changed between app versions.
        appContext().getSharedPreferences("source_$id", 0).also {
            PrivateToken.move(it)
            it.registerOnSharedPreferenceChangeListener(onSettingsChanged)
        }
    }

    private val settings = object : Settings {
        override val mangaBakaToken get() = prefs.getString(PrivateToken.KEY, "").orEmpty().trim()
        override val aniListUser get() = prefs.getString(KEY_ANILIST_USER, "").orEmpty().trim()
        override val useMangaBaka get() = prefs.getBoolean(KEY_USE_MB, true)
        override val useAniList get() = prefs.getBoolean(KEY_USE_AL, true)
        override val allowedRatings get() = contentMode().ratings
        override val titleLanguage get() = prefs.getString(KEY_TITLE_LANG, "en") ?: "en"
        override val hideListed get() = prefs.getBoolean(KEY_HIDE_LISTED, true)
        override val nsfwShow get() = NsfwShow.of(prefs.getString(KEY_NSFW_SHOW, null))
        override val neverShow get() = neverShown(neverIds())
        override val sinkSeen get() = prefs.getBoolean(KEY_SINK_SEEN, true)
        override val seedCount get() = prefs.getString(KEY_SEEDS, "50")?.toIntOrNull() ?: 50
        override val defaults get() = Defaults(
            sort = prefs.getString(KEY_SORT, null) ?: Defaults().sort,
            // Nothing ticked would let novels in, so it means the usual types
            types = prefs.getStringSet(KEY_TYPES, null)?.takeIf { it.isNotEmpty() }?.toSet() ?: Query.DEFAULT_TYPES,
            statuses = prefs.getStringSet(KEY_STATUSES, null).orEmpty().toSet(),
            excludeStatuses = prefs.getStringSet(KEY_NO_STATUSES, null).orEmpty().toSet(),
            yearFrom = number(KEY_YEAR_FROM),
            yearTo = number(KEY_YEAR_TO),
            minRating = prefs.getString(KEY_MIN_RATING, null)?.toIntOrNull(),
            minChapters = number(KEY_MIN_CHAPTERS),
        )
    }

    init {
        // Opened right away, so the token is moved before the app's next automatic backup even if nobody opens
        // this source. Must never stop the extension from loading.
        runCatching { prefs }
    }

    private fun number(key: String): Int? = prefs.getString(key, "")?.trim()?.toIntOrNull()?.takeIf { it > 0 }

    private fun contentMode(): ContentMode = ContentMode.of(prefs.getString(KEY_CONTENT, null))

    private val mangaBakaHttp = Http({ client }, minIntervalMs = 700, name = "MangaBaka", usesToken = true)
    private val aniListHttp = Http({ client }, minIntervalMs = 800, name = "AniList")
    private val mangaBaka by lazy { MangaBaka(mangaBakaHttp, settings) }
    private val aniList by lazy { AniList(aniListHttp, settings) }
    private val mangaUpdates by lazy { MangaUpdates(Http({ client }, minIntervalMs = 1000, name = "MangaUpdates")) }
    private val seen by lazy {
        Seen(
            load = { prefs.getString(KEY_SEEN, "").orEmpty() },
            save = { prefs.edit().putString(KEY_SEEN, it).apply() },
        )
    }
    private val recommender by lazy { Recommender(mangaBaka, aniList, settings, seen) }

    // ------------------------------------------------------------------ browse

    override suspend fun getPopularManga(page: Int): MangasPage =
        list(defaultQuery(settings, ListMode.FOR_YOU), page)

    override suspend fun getLatestUpdates(page: Int): MangasPage =
        list(defaultQuery(settings, ListMode.TRENDING_7D), page)

    override suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage {
        val f = if (filters.isEmpty()) getFilterList() else filters
        f.filterIsInstance<RefreshFilter>().firstOrNull { it.state }?.let {
            it.state = false
            refresh()
        }
        // Reading typed genres may need MangaBaka's list of tags
        val q = io { f.toQuery(query, settings, ListMode.FOR_YOU) { mangaBaka.allTags } }
        return list(q, page)
    }

    private fun refresh() {
        recommender.clearCache()
        mangaBakaHttp.clear()
        aniListHttp.clear()
    }

    override fun getFilterList(): FilterList = filterLists.give()

    private suspend fun list(q: Query, page: Int): MangasPage = io {
        val start = System.currentTimeMillis()
        val (recs, hasNext) = recommender.page(q, page)
        // Only a nicety, so it must never break the list itself
        if (q.mode == ListMode.FOR_YOU && page == 1) runCatching { tellFreshness(q, start) }
        MangasPage(recs.map { it.toSManga() }, hasNext)
    }

    /** Urls of picks that weren't in the previous fetch; marked in their description. */
    @Volatile private var newPicks: Set<String> = emptySet()

    /** The fetch last reported on, so that two requests sharing one don't both compare it with the one before. */
    private var toldAbout = 0L

    @Synchronized
    private fun tellFreshness(q: Query, start: Long) {
        val (fetchedAt, result) = recommender.saved(q) ?: return
        val age = (start - fetchedAt).takeIf { it > 0 }
        if (age == null && fetchedAt == toldAbout) return
        toldAbout = fetchedAt
        // No picks to compare or call fresh; say why the list has none
        result.switchedOff?.let { return say("$it is switched off, so these aren't personal picks", short = false) }
        var newCount: Int? = null
        // Only complete, unfiltered lists are comparable with each other
        if (age == null && result.missing == null && q == defaultQuery(settings, ListMode.FOR_YOU)) {
            val key = KEY_LAST_PICKS + contentMode().key + if (q.nsfw && settings.nsfwShow != NsfwShow.ALL) "_" + settings.nsfwShow.key else ""
            val now = result.recs.map { it.url }.toSet()
            prefs.getStringSet(key, null)?.let { before ->
                newPicks = now - before
                newCount = newPicks.size
            }
            prefs.edit().putStringSet(key, now).apply()
        }
        say(Freshness.message(age, result.missing, newCount), short = result.missing == null)
    }

    private fun say(text: String, short: Boolean) {
        if (!prefs.getBoolean(KEY_MESSAGES, true)) return
        val main = Handler(Looper.getMainLooper())
        main.post {
            runCatching {
                // A problem needs time to read. The rest only gets a second; Android's shortest is two, so it's closed by hand
                val toast = Toast.makeText(appContext(), text, if (short) Toast.LENGTH_SHORT else Toast.LENGTH_LONG)
                toast.show()
                if (short) main.postDelayed({ toast.cancel() }, MESSAGE_MS)
            }
        }
    }

    // ------------------------------------------------------------------ details

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        if (!fetchDetails && !fetchChapters) return SMangaUpdate(manga, chapters)
        return io {
            val rec = details(manga.url)
            SMangaUpdate(
                if (fetchDetails) rec.toDetailsSManga(manga.url) else manga,
                if (fetchChapters) placeholderChapters(manga.url, rec) else chapters,
            )
        }
    }

    /**
     * Nothing here is readable. The chapters are placeholders (real numbers and release dates
     * where MangaUpdates knows them) so the title can be migrated to a real source with read
     * progress lined up by chapter number.
     */
    private fun placeholderChapters(mangaUrl: String, rec: Rec): List<SChapter> {
        val known = rec.muId?.let { id -> runCatching { mangaUpdates.releases(id) }.getOrNull() }.orEmpty()
        return ChapterPlan.build(rec, known).map { p ->
            SChapter.create().also {
                it.url = "$mangaUrl/c/${p.number}"
                it.name = ChapterPlan.name(p.number)
                it.chapter_number = p.number
                it.date_upload = p.date
                it.scanlator = p.note
            }
        }
    }

    private fun details(url: String): Rec {
        val id = url.substringAfterLast('/').toInt()
        if (!url.startsWith("/al/")) return mangaBaka.series(id)
        val al = aniList.media(id)
        // Prefer MangaBaka's record (chapter count, dates, MangaUpdates link) when it knows the title
        val mbId = mangaBaka.byAniList(id)?.mbId ?: return al
        return runCatching { mangaBaka.series(mbId).also { it.mergeFrom(al) } }.getOrDefault(al)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> =
        throw UnsupportedOperationException("Tracker Recs only recommends titles. Find this one in a reading source to read it.")

    override fun getMangaUrl(manga: SManga): String {
        val id = manga.url.substringAfterLast('/')
        return if (manga.url.startsWith("/al/")) "https://anilist.co/manga/$id" else "$baseUrl/manga/$id"
    }

    override fun getChapterUrl(chapter: SChapter): String =
        getMangaUrl(SManga.create().also { it.url = chapter.url.substringBefore("/c/") })

    // ------------------------------------------------------------------ related titles (Komikku)

    // Komikku's own additions to the source API; other apps never call them. Without these it looks
    // for related titles by searching words from the title, which finds namesakes, not similar series.
    override val supportsRelatedMangas get() = true
    override val disableRelatedMangasBySearch get() = true

    override suspend fun fetchRelatedMangaList(manga: SManga): List<SManga> = io {
        recommender.related(manga.url, defaultQuery(settings, ListMode.SIMILAR)).map { it.toSManga() }
    }

    // ------------------------------------------------------------------ mapping

    private fun Rec.toSManga(): SManga = SManga.create().also {
        it.url = url
        it.title = title.ifBlank { "Untitled" }
        it.thumbnail_url = cover
    }

    private fun Rec.toDetailsSManga(originalUrl: String): SManga = SManga.create().also {
        it.url = originalUrl
        it.title = title.ifBlank { "Untitled" }
        it.thumbnail_url = cover
        it.author = authors.joinToString().ifBlank { null }
        it.artist = artists.joinToString().ifBlank { null }
        it.genre = genres.joinToString().ifBlank { null }
        it.status = when (status) {
            "releasing", "upcoming" -> SManga.ONGOING
            "completed" -> SManga.COMPLETED
            "cancelled" -> SManga.CANCELLED
            "hiatus" -> SManga.ON_HIATUS
            else -> SManga.UNKNOWN
        }
        it.description = Description.of(this, isNew = originalUrl in newPicks, why = recommender.why[originalUrl])
        // Library updates refresh the placeholder chapters (new releases show up)
        it.update_strategy = UpdateStrategy.ALWAYS_UPDATE
        it.initialized = true
    }

    // ------------------------------------------------------------------ settings

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        val ctx = screen.context
        val clear = Preference.OnPreferenceChangeListener { _, _ ->
            recommender.clearCache()
            true
        }

        // A group has to be on the screen before anything is put in it
        fun group(name: String) = PreferenceCategory(ctx).apply {
            title = name
            isIconSpaceReserved = false
        }.also(screen::addPreference)

        fun PreferenceCategory.add(p: Preference) {
            p.isIconSpaceReserved = false
            p.isSingleLineTitle = false
            addPreference(p)
        }

        val accounts = group("Accounts")

        EditTextPreference(ctx).apply {
            key = PrivateToken.KEY
            title = "MangaBaka personal access token"
            summary = tokenSummary(prefs.getString(PrivateToken.KEY, "").orEmpty())
            dialogTitle = "MangaBaka token"
            dialogMessage = "mangabaka.org → Settings → Developer → Personal access tokens → New token. " +
                "Starts with mb-. Left out of backups unless you include sensitive settings. Tokens expire after a year."
            setOnBindEditTextListener { it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
            setOnPreferenceChangeListener { p, v ->
                p.summary = tokenSummary(v as String)
                recommender.clearCache()
                true
            }
        }.also(accounts::add)

        EditTextPreference(ctx).apply {
            key = KEY_ANILIST_USER
            title = "AniList username"
            summary = prefs.getString(KEY_ANILIST_USER, "").orEmpty().ifBlank { "Not set (profile must be public)" }
            dialogTitle = "AniList username"
            setOnPreferenceChangeListener { p, v ->
                p.summary = (v as String).trim().ifBlank { "Not set (profile must be public)" }
                recommender.clearCache()
                true
            }
        }.also(accounts::add)

        val filters = group("Default filters")

        // The next For you list is a different one, so comparing it with the last would call everything new
        fun changed() {
            recommender.clearCache()
            val edit = prefs.edit()
            prefs.all.keys.filter { it.startsWith(KEY_LAST_PICKS) }.forEach { edit.remove(it) }
            edit.apply()
        }

        fun choice(prefKey: String, name: String, choices: List<Pair<String, String>>) = ListPreference(ctx).apply {
            key = prefKey
            title = name
            dialogTitle = name
            entries = choices.map { it.first }.toTypedArray()
            entryValues = choices.map { it.second }.toTypedArray()
            setDefaultValue(choices.first().second)
            summary = "%s"
            setOnPreferenceChangeListener { _, _ ->
                changed()
                true
            }
        }.also(filters::add)

        fun ticks(prefKey: String, name: String, choices: List<Pair<String, String>>, ticked: Set<String>, none: String) {
            fun describe(values: Collection<*>) =
                choices.filter { it.first in values }.joinToString { it.second }.ifEmpty { none }
            MultiSelectListPreference(ctx).apply {
                key = prefKey
                title = name
                dialogTitle = name
                entries = choices.map { it.second }.toTypedArray()
                entryValues = choices.map { it.first }.toTypedArray()
                setDefaultValue(ticked)
                summary = describe(prefs.getStringSet(prefKey, null) ?: ticked)
                setOnPreferenceChangeListener { p, v ->
                    p.summary = describe(v as Set<*>)
                    changed()
                    true
                }
            }.also(filters::add)
        }

        fun typed(prefKey: String, name: String, hint: String) {
            fun describe(value: String) = value.trim().toIntOrNull()?.takeIf { it > 0 }?.toString() ?: "Any"
            EditTextPreference(ctx).apply {
                key = prefKey
                title = name
                dialogTitle = name
                dialogMessage = hint
                setDefaultValue("")
                summary = describe(prefs.getString(prefKey, "").orEmpty())
                setOnBindEditTextListener { it.inputType = InputType.TYPE_CLASS_NUMBER }
                setOnPreferenceChangeListener { p, v ->
                    p.summary = describe(v as String)
                    changed()
                    true
                }
            }.also(filters::add)
        }

        choice(KEY_SORT, "Sort by", SORTS)
        ticks(KEY_TYPES, "Type", TYPES, Query.DEFAULT_TYPES, "All except novels")
        ticks(KEY_STATUSES, "Publication status: only show", STATUSES, emptySet(), "Any")
        ticks(KEY_NO_STATUSES, "Publication status: hide", STATUSES, emptySet(), "None")
        choice(KEY_MIN_RATING, "Minimum community score", RATINGS.map { (if (it == null) "Any" else "$it+") to (it?.toString() ?: "") })
        typed(KEY_MIN_CHAPTERS, "Minimum chapters", "For example 50. Leave empty for any.")
        typed(KEY_YEAR_FROM, "Released from year", "For example 2015. Leave empty for any.")
        typed(KEY_YEAR_TO, "Released up to year", "Leave empty for any.")

        val picks = group("Recommendations")

        SwitchPreferenceCompat(ctx).apply {
            key = KEY_USE_MB
            title = "Use MangaBaka"
            summary = "Personal For You picks, similar titles and readers-also-like"
            setDefaultValue(true)
            setOnPreferenceChangeListener(clear)
        }.also(picks::add)

        SwitchPreferenceCompat(ctx).apply {
            key = KEY_USE_AL
            title = "Use AniList"
            summary = "Community recommendations for what you're reading and have read"
            setDefaultValue(true)
            setOnPreferenceChangeListener(clear)
        }.also(picks::add)

        SwitchPreferenceCompat(ctx).apply {
            key = KEY_HIDE_LISTED
            title = "Hide titles already on my lists"
            summary = "Anything on your MangaBaka or AniList list, whatever its status"
            setDefaultValue(true)
            setOnPreferenceChangeListener(clear)
        }.also(picks::add)

        SwitchPreferenceCompat(ctx).apply {
            key = KEY_SINK_SEEN
            title = "Move picks you keep seeing lower"
            summary = "A For you pick shown on 3 different days makes way for others. It comes back after 2 weeks out of sight"
            setDefaultValue(true)
            setOnPreferenceChangeListener(clear)
        }.also(picks::add)

        ListPreference(ctx).apply {
            key = KEY_SEEDS
            title = "AniList titles to base picks on"
            entries = arrayOf("25 most recent", "50 most recent", "100 most recent")
            entryValues = arrayOf("25", "50", "100")
            setDefaultValue("50")
            dialogTitle = "Titles to base picks on"
            summary = "%s"
            setOnPreferenceChangeListener(clear)
        }.also(picks::add)

        val content = group("Content")

        ListPreference(ctx).apply {
            key = KEY_CONTENT
            title = "Content"
            entries = ContentMode.values().map { it.label }.toTypedArray()
            entryValues = ContentMode.values().map { it.key }.toTypedArray()
            setDefaultValue(contentMode().key)
            dialogTitle = "Content"
            summary = "%s"
            setOnPreferenceChangeListener(clear)
        }.also(content::add)

        ListPreference(ctx).apply {
            key = KEY_NSFW_SHOW
            title = "Doujinshi or manga (NSFW mode)"
            entries = NsfwShow.values().map { it.label }.toTypedArray()
            entryValues = NsfwShow.values().map { it.key }.toTypedArray()
            setDefaultValue(NsfwShow.ALL.key)
            dialogTitle = "Doujinshi or manga"
            summary = "%s"
            setOnPreferenceChangeListener(clear)
        }.also(content::add)

        MultiSelectListPreference(ctx).apply {
            key = KEY_NEVER
            title = "Never show"
            // What's hidden now comes first
            val choices = NEVER_SHOW_CHOICES.sortedBy { it.mbTagId.toString() !in neverIds() }
            entries = choices.map { it.name }.toTypedArray()
            entryValues = choices.map { it.mbTagId.toString() }.toTypedArray()
            setDefaultValue(neverIds())
            summary = neverSummary(neverIds())
            dialogTitle = "Never show"
            setOnPreferenceChangeListener { p, v ->
                p.summary = neverSummary((v as Set<*>).map { it.toString() })
                recommender.clearCache()
                true
            }
        }.also(content::add)

        val display = group("Display")

        ListPreference(ctx).apply {
            key = KEY_TITLE_LANG
            title = "Title language"
            entries = arrayOf("English", "Romaji", "Native")
            entryValues = arrayOf("en", "romaji", "native")
            setDefaultValue("en")
            dialogTitle = "Title language"
            summary = "%s"
            setOnPreferenceChangeListener(clear)
        }.also(display::add)

        SwitchPreferenceCompat(ctx).apply {
            key = KEY_MESSAGES
            title = "Say how fresh the picks are"
            summary = "Short message when For you opens: new, nothing new, or saved from earlier"
            setDefaultValue(true)
        }.also(display::add)
    }

    /** 1.6.9 had no default and may have saved an empty choice, so its choice is added to the default. */
    private fun neverIds(): Set<String> = prefs.getStringSet(KEY_NEVER, null)
        ?: (prefs.getStringSet(KEY_NEVER_169, null).orEmpty() + NEVER_SHOW_DEFAULT.map { it.mbTagId.toString() })

    /** Saved as tag ids, so a genre can be reworded without losing the choice. */
    private fun neverShown(ids: Collection<String>) = NEVER_SHOW_CHOICES.filter { it.mbTagId.toString() in ids }

    private fun neverSummary(ids: Collection<String>) =
        if (ids.isEmpty()) "Nothing hidden. Tick genres to keep them out of every list" else neverShown(ids).joinToString { it.name }

    private fun tokenSummary(token: String) =
        if (token.isBlank()) "Not set" else "Set ✓"

    companion object {
        private const val KEY_ANILIST_USER = "anilist_user"
        private const val KEY_USE_MB = "use_mangabaka"
        private const val KEY_USE_AL = "use_anilist"
        private const val KEY_CONTENT = "content_mode"
        private const val KEY_NSFW_SHOW = "nsfw_show"
        private const val KEY_NEVER = "never_show_genres"
        private const val KEY_NEVER_169 = "never_show"
        private const val KEY_TITLE_LANG = "title_language"
        private const val KEY_HIDE_LISTED = "hide_listed"
        private const val KEY_SINK_SEEN = "sink_seen"
        private const val KEY_SEEN = "seen_picks"
        private const val KEY_SEEDS = "anilist_seeds"
        private const val KEY_MESSAGES = "freshness_messages"
        private const val KEY_SORT = "default_sort"
        private const val KEY_TYPES = "default_types"
        private const val KEY_STATUSES = "default_statuses"
        private const val KEY_NO_STATUSES = "default_hidden_statuses"
        private const val KEY_MIN_RATING = "default_min_score"
        private const val KEY_MIN_CHAPTERS = "default_min_chapters"
        private const val KEY_YEAR_FROM = "default_year_from"
        private const val KEY_YEAR_TO = "default_year_to"
        private const val MESSAGE_MS = 1000L
        private const val KEY_LAST_PICKS = "last_picks_"

        private fun appContext(): Application =
            Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as Application
    }
}
