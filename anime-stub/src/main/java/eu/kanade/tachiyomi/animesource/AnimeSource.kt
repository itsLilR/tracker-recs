package eu.kanade.tachiyomi.animesource

import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video

interface AnimeSource {
    val id: Long
    val name: String
    val lang: String
        get() = ""

    suspend fun getAnimeDetails(anime: SAnime): SAnime = throw Exception("Stub!")
    suspend fun getEpisodeList(anime: SAnime): List<SEpisode> = throw Exception("Stub!")

    /** @since extensions-lib 16 */
    suspend fun getSeasonList(anime: SAnime): List<SAnime>

    /** @since extensions-lib 16 */
    suspend fun getHosterList(episode: SEpisode): List<Hoster> = throw Exception("Stub!")

    /** @since extensions-lib 16 */
    suspend fun getVideoList(hoster: Hoster): List<Video> = throw Exception("Stub!")

    suspend fun getVideoList(episode: SEpisode): List<Video> = throw Exception("Stub!")
}
