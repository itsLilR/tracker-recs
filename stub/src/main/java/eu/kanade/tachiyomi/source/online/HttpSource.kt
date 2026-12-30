package eu.kanade.tachiyomi.source.online

import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import okhttp3.Headers
import okhttp3.OkHttpClient

@Suppress("unused")
abstract class HttpSource : CatalogueSource {
    protected val network: NetworkHelper = throw Exception("Stub!")
    abstract val baseUrl: String
    open fun getHomeUrl(): String = throw Exception("Stub!")
    open val versionId: Int = throw Exception("Stub!")
    override val id: Long = throw Exception("Stub!")
    val headers: Headers = throw Exception("Stub!")
    open val client: OkHttpClient = throw Exception("Stub!")
    protected open fun headersBuilder(): Headers.Builder = throw Exception("Stub!")
    open fun getMangaUrl(manga: SManga): String = throw Exception("Stub!")
    open fun getChapterUrl(chapter: SChapter): String = throw Exception("Stub!")

    // Komikku only, not part of lib 1.6 elsewhere: overriding is safe (other apps just never call them),
    // calling them or `super` is not.
    open val supportsRelatedMangas: Boolean get() = throw Exception("Stub!")
    open val disableRelatedMangasBySearch: Boolean get() = throw Exception("Stub!")
    open suspend fun fetchRelatedMangaList(manga: SManga): List<SManga> = throw Exception("Stub!")
}
