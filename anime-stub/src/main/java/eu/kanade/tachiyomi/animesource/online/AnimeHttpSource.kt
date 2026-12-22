package eu.kanade.tachiyomi.animesource.online

import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.network.NetworkHelper
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

@Suppress("unused")
abstract class AnimeHttpSource : AnimeCatalogueSource {
    protected val network: NetworkHelper = throw Exception("Stub!")
    abstract val baseUrl: String
    open val versionId = 1
    override val id: Long get() = throw Exception("Stub!")
    open val headers: Headers get() = throw Exception("Stub!")
    open val client: OkHttpClient get() = throw Exception("Stub!")
    protected fun generateId(name: String, lang: String, versionId: Int): Long = throw Exception("Stub!")
    protected open fun headersBuilder(): Headers.Builder = throw Exception("Stub!")

    protected abstract fun popularAnimeRequest(page: Int): Request
    protected abstract fun popularAnimeParse(response: Response): AnimesPage
    protected abstract fun searchAnimeRequest(page: Int, query: String, filters: AnimeFilterList): Request
    protected abstract fun searchAnimeParse(response: Response): AnimesPage
    protected abstract fun latestUpdatesRequest(page: Int): Request
    protected abstract fun latestUpdatesParse(response: Response): AnimesPage
    protected abstract fun animeDetailsParse(response: Response): SAnime
    protected abstract fun episodeListParse(response: Response): List<SEpisode>
    protected abstract fun episodeVideoParse(response: Response): SEpisode
    protected abstract fun seasonListParse(response: Response): List<SAnime>
    protected abstract fun hosterListParse(response: Response): List<Hoster>
    protected abstract fun videoListParse(response: Response, hoster: Hoster): List<Video>
    protected abstract fun videoListParse(response: Response): List<Video>
    protected abstract fun videoUrlParse(response: Response): String

    open fun getAnimeUrl(anime: SAnime): String = throw Exception("Stub!")
    open fun getEpisodeUrl(episode: SEpisode): String = throw Exception("Stub!")
    open fun prepareNewEpisode(episode: SEpisode, anime: SAnime) {}
    override fun getFilterList(): AnimeFilterList = throw Exception("Stub!")
}
