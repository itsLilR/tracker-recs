package eu.kanade.tachiyomi.animeextension.all.animetrackerrecs

import android.app.Application
import android.content.SharedPreferences
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import eu.kanade.tachiyomi.animesource.PreferenceScreen
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimeUpdateStrategy
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import okhttp3.Request
import okhttp3.Response

/**
 * The only class the app talks to (besides Filters.kt). Everything else is plain Kotlin over
 * OkHttp + org.json, so a new extensions-lib version should only ever need changes here.
 *
 * Recommendations only: nothing here plays. Episodes are placeholders so a library entry can be
 * migrated to a real source with progress matched by episode number.
 */
class AnimeTrackerRecsSource : AnimeHttpSource(), ConfigurableAnimeSource {

    override val name = "Anime Tracker Recs"
    override val lang = "all"
    override val baseUrl = "https://anilist.co"
    override val supportsLatest = true

    /** Pinned, so renaming the source never orphans library entries. md5("anime tracker recs/all/1"), see tests. */
    override val id: Long = SOURCE_ID

    private val prefs: SharedPreferences by lazy {
        // The app stores source settings in "source_<id>". Looked up through the framework rather
        // than the app's DI container, which has changed between app versions.
        appContext().getSharedPreferences("source_$id", 0)
    }

    private val settings = object : Settings {
        override val aniListUser get() = prefs.getString(KEY_ANILIST_USER, "").orEmpty().trim()
        override val titleLanguage get() = prefs.getString(KEY_TITLE_LANG, "en") ?: "en"
        override val adult get() = ContentMode.of(prefs.getString(KEY_CONTENT, null)).adult
        override val hideListed get() = prefs.getBoolean(KEY_HIDE_LISTED, true)
        override val seedCount get() = prefs.getString(KEY_SEEDS, "50")?.toIntOrNull() ?: 50
    }

    private val aniList by lazy { AniList(Http({ client }, minIntervalMs = 800, name = "AniList"), settings) }
    private val recommender by lazy { Recommender(aniList, settings) }

    // ------------------------------------------------------------------ browse

    override suspend fun getPopularAnime(page: Int): AnimesPage =
        list(defaultQuery(settings, ListMode.FOR_YOU), page)

    override suspend fun getLatestUpdates(page: Int): AnimesPage =
        list(defaultQuery(settings, ListMode.TRENDING), page)

    override suspend fun getSearchAnime(page: Int, query: String, filters: AnimeFilterList): AnimesPage {
        val f = if (filters.isEmpty()) getFilterList() else filters
        return list(f.toQuery(query, settings, ListMode.FOR_YOU), page)
    }

    override fun getFilterList(): AnimeFilterList = buildFilters(settings)

    private suspend fun list(q: Query, page: Int): AnimesPage = io {
        val (recs, hasNext) = recommender.page(q, page)
        AnimesPage(recs.map { it.toSAnime() }, hasNext)
    }

    // ------------------------------------------------------------------ details & episodes

    override suspend fun getAnimeDetails(anime: SAnime): SAnime = io {
        details(anime.url).toDetailsSAnime(anime.url)
    }

    override suspend fun getEpisodeList(anime: SAnime): List<SEpisode> = io {
        placeholderEpisodes(anime.url, details(anime.url))
    }

    /** Seasons are not used: every title is a single list of episodes. */
    override suspend fun getSeasonList(anime: SAnime): List<SAnime> = emptyList()

    /**
     * Nothing here plays. The episodes are placeholders numbered 1..aired so far, so a title in the
     * library can be migrated to a real source with watch progress lined up by episode number.
     */
    private fun placeholderEpisodes(animeUrl: String, rec: AnimeRec): List<SEpisode> {
        val count = Episodes.aired(rec.format, rec.status, rec.episodes, rec.nextEpisode)
        // Newest first, which is what the app expects from a source
        return (count downTo 1).map { n ->
            SEpisode.create().also {
                it.url = "$animeUrl/e/$n"
                it.name = if (rec.format == "MOVIE") "Movie" else Episodes.name(n)
                it.episode_number = n.toFloat()
            }
        }
    }

    private fun details(url: String): AnimeRec = aniList.media(url.substringAfterLast('/').substringBefore("/e/").toInt())

    override suspend fun getHosterList(episode: SEpisode): List<Hoster> = throw UnsupportedOperationException(NO_PLAYBACK)

    override suspend fun getVideoList(hoster: Hoster): List<Video> = throw UnsupportedOperationException(NO_PLAYBACK)

    override suspend fun getVideoList(episode: SEpisode): List<Video> = throw UnsupportedOperationException(NO_PLAYBACK)

    override fun getAnimeUrl(anime: SAnime): String = "https://anilist.co/anime/${anime.url.substringAfterLast('/')}"

    override fun getEpisodeUrl(episode: SEpisode): String =
        "https://anilist.co/anime/${episode.url.substringBefore("/e/").substringAfterLast('/')}"

    // The Rx-era abstract parsers of AnimeHttpSource. Everything goes through the suspend methods above.
    override fun popularAnimeRequest(page: Int): Request = unsupported()
    override fun popularAnimeParse(response: Response): AnimesPage = unsupported()
    override fun searchAnimeRequest(page: Int, query: String, filters: AnimeFilterList): Request = unsupported()
    override fun searchAnimeParse(response: Response): AnimesPage = unsupported()
    override fun latestUpdatesRequest(page: Int): Request = unsupported()
    override fun latestUpdatesParse(response: Response): AnimesPage = unsupported()
    override fun animeDetailsParse(response: Response): SAnime = unsupported()
    override fun episodeListParse(response: Response): List<SEpisode> = unsupported()
    override fun episodeVideoParse(response: Response): SEpisode = unsupported()
    override fun seasonListParse(response: Response): List<SAnime> = unsupported()
    override fun hosterListParse(response: Response): List<Hoster> = unsupported()
    override fun videoListParse(response: Response, hoster: Hoster): List<Video> = unsupported()
    override fun videoListParse(response: Response): List<Video> = unsupported()
    override fun videoUrlParse(response: Response): String = unsupported()

    private fun <T> unsupported(): T = throw UnsupportedOperationException(NO_PLAYBACK)

    // ------------------------------------------------------------------ mapping

    private fun AnimeRec.toSAnime(): SAnime = SAnime.create().also {
        it.url = url
        it.title = title.ifBlank { "Untitled" }
        it.thumbnail_url = cover
    }

    private fun AnimeRec.toDetailsSAnime(originalUrl: String): SAnime = SAnime.create().also {
        it.url = originalUrl
        it.title = title.ifBlank { "Untitled" }
        it.thumbnail_url = cover
        it.background_url = banner
        it.author = studios.joinToString().ifBlank { null }
        it.genre = genres.joinToString().ifBlank { null }
        it.status = when (status) {
            "RELEASING" -> SAnime.ONGOING
            "FINISHED" -> SAnime.COMPLETED
            "CANCELLED" -> SAnime.CANCELLED
            "HIATUS" -> SAnime.ON_HIATUS
            else -> SAnime.UNKNOWN
        }
        it.description = describe(this, originalUrl)
        it.fetch_type = FetchType.Episodes
        // Releasing titles keep gaining placeholder episodes; finished ones never change
        it.update_strategy =
            if (status == "FINISHED") AnimeUpdateStrategy.ONLY_FETCH_ONCE else AnimeUpdateStrategy.ALWAYS_UPDATE
        it.initialized = true
    }

    private fun describe(r: AnimeRec, url: String): String = buildString {
        r.rating?.let { appendLine("★ ${it.toInt()}/100 community rating") }
        listOfNotNull(
            r.format?.let { f -> FORMATS.firstOrNull { f in it.third }?.second ?: f },
            r.year?.toString(),
            r.status?.replace('_', ' ')?.lowercase()?.replaceFirstChar { it.uppercase() },
            r.episodes?.let { "$it eps" },
        ).joinToString(" · ").takeIf { it.isNotEmpty() }?.let { appendLine(it) }
        recommender.why[url]?.takeIf { it.isNotBlank() }?.let { appendLine(it) }
        if (r.altTitles.isNotEmpty()) appendLine("Also known as: " + r.altTitles.take(6).joinToString(" / "))
        appendLine()
        r.description?.trim()?.let { appendLine(it).appendLine() }
        append("Recommendations only: the episodes here are placeholders and can't be played. ")
        append("Add the title to your library, then use Migrate to move it to a real source; progress carries over by episode number.")
    }

    // ------------------------------------------------------------------ settings

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        val ctx = screen.context
        val clear = androidx.preference.Preference.OnPreferenceChangeListener { _, _ ->
            recommender.clearCache()
            true
        }

        EditTextPreference(ctx).apply {
            key = KEY_ANILIST_USER
            title = "AniList username"
            summary = prefs.getString(KEY_ANILIST_USER, "").orEmpty().ifBlank { "Not set: you'll see trending (profile must be public)" }
            dialogTitle = "AniList username"
            setOnPreferenceChangeListener { p, v ->
                p.summary = (v as String).trim().ifBlank { "Not set: you'll see trending (profile must be public)" }
                recommender.clearCache()
                true
            }
        }.also(screen::addPreference)

        ListPreference(ctx).apply {
            key = KEY_TITLE_LANG
            title = "Title language"
            entries = arrayOf("English", "Romaji", "Native")
            entryValues = arrayOf("en", "romaji", "native")
            setDefaultValue("en")
            summary = "%s"
            setOnPreferenceChangeListener(clear)
        }.also(screen::addPreference)

        ListPreference(ctx).apply {
            key = KEY_CONTENT
            title = "Content"
            entries = ContentMode.values().map { it.label }.toTypedArray()
            entryValues = ContentMode.values().map { it.key }.toTypedArray()
            setDefaultValue(ContentMode.SFW.key)
            summary = "%s"
            setOnPreferenceChangeListener(clear)
        }.also(screen::addPreference)

        SwitchPreferenceCompat(ctx).apply {
            key = KEY_HIDE_LISTED
            title = "Hide titles already on my list"
            summary = "Anything on your AniList anime list, whatever its status"
            setDefaultValue(true)
            setOnPreferenceChangeListener(clear)
        }.also(screen::addPreference)

        ListPreference(ctx).apply {
            key = KEY_SEEDS
            title = "How many of your titles to base picks on"
            entries = arrayOf("25 most recent", "50 most recent", "100 most recent")
            entryValues = arrayOf("25", "50", "100")
            setDefaultValue("50")
            summary = "%s"
            setOnPreferenceChangeListener(clear)
        }.also(screen::addPreference)
    }

    companion object {
        /** The first 8 bytes of md5("anime tracker recs/all/1"), sign bit cleared. Never change this. */
        const val SOURCE_ID = 2276789417588288804L

        const val NO_PLAYBACK = "Recommendations only. Use Migrate or global search to watch this."

        private const val KEY_ANILIST_USER = "anilist_user"
        private const val KEY_CONTENT = "content_mode"
        private const val KEY_TITLE_LANG = "title_language"
        private const val KEY_HIDE_LISTED = "hide_listed"
        private const val KEY_SEEDS = "anilist_seeds"

        private fun appContext(): Application =
            Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as Application
    }
}
