package eu.kanade.tachiyomi.animeextension.all.animetrackerrecs

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ln

/**
 * Ranking is pure community data, never the user's own scores:
 *  - for each title you're watching / have completed / are repeating (recent ones count more),
 *    AniList's community recommendations with their vote counts
 *  - summed over seeds, so a title recommended from several of yours rises
 *  - multiplied by the community rating (AniList average)
 */
internal object Ranker {

    /** Seed statuses that say "I like this": watching, completed, rewatching. */
    val SEED_STATUSES = setOf("CURRENT", "COMPLETED", "REPEATING")

    /** Most recently updated seed weighs 1.0, the oldest 0.5; a rewatch counts a bit extra. */
    fun seedWeight(rank: Int, total: Int, status: String? = null): Double {
        val recency = 1.0 - 0.5 * rank / total.coerceAtLeast(1)
        return if (status == "REPEATING") recency * 1.15 else recency
    }

    /** Votes weigh logarithmically, so one runaway title doesn't flatten the rest. */
    fun contribution(weight: Double, votes: Int): Double = weight * ln(1.0 + votes)

    /** [raw] normalised by the best candidate, then scaled by community rating (0.55 .. 1.0). */
    fun score(raw: Double, maxRaw: Double, rating: Double?): Double {
        val community = (rating ?: 60.0) / 100.0
        return (raw / maxRaw.coerceAtLeast(1e-9)) * (0.55 + 0.45 * community)
    }

    /** Seeds in recency order, with their status. */
    class Seed(val id: Int, val title: String, val status: String)

    fun rank(
        seeds: List<Seed>,
        recs: List<AniList.SeedRecs>,
        exclude: Set<Int>,
        q: Query,
    ): List<AnimeRec> {
        val byId = LinkedHashMap<Int, AnimeRec>()
        val rank = seeds.mapIndexed { i, s -> s.id to i }.toMap()
        val seedById = seeds.associateBy { it.id }
        for (s in recs) {
            val seed = seedById[s.seedId]
            val w = seedWeight(rank[s.seedId] ?: 0, seeds.size, seed?.status)
            for ((votes, r) in s.recs) {
                if (votes <= 0) continue // downvoted or unrated recommendations are noise
                r.raw = contribution(w, votes)
                r.votes = votes
                seed?.title?.takeIf { it.isNotBlank() }?.let { r.because += it }
                val existing = byId[r.alId]
                if (existing != null) existing.mergeFrom(r) else byId[r.alId] = r
            }
        }
        val candidates = byId.values.filter { it.alId !in exclude && q.matches(it) }
        val maxRaw = candidates.maxOfOrNull { it.raw } ?: 1.0
        candidates.forEach { it.score = score(it.raw, maxRaw, it.rating) }
        return candidates.sortedByDescending { it.score }
    }
}

/** Orchestrates the lists. The only class with network and state; the maths is in [Ranker]. */
internal class Recommender(private val al: AniList, private val settings: Settings) {

    private val results = ConcurrentHashMap<Query, Pair<Long, List<AnimeRec>>>()
    private var alList: Pair<Long, List<AniList.Entry>>? = null

    /** Why each title was recommended, shown in its description. Keyed by SAnime url. */
    val why = ConcurrentHashMap<String, String>()

    fun clearCache() {
        results.clear()
        alList = null
    }

    fun page(q: Query, page: Int, pageSize: Int = 30): Pair<List<AnimeRec>, Boolean> {
        val mode = effectiveMode(q)
        if (mode == ListMode.FOR_YOU || mode == ListMode.SIMILAR) {
            val all = cached(q) { if (mode == ListMode.FOR_YOU) forYou(q) else similar(q) }
            val from = (page - 1) * pageSize
            return all.drop(from).take(pageSize) to (from + pageSize < all.size)
        }
        val p = al.browse(q.copy(mode = mode), page, pageSize)
        val hidden = hiddenIds(q)
        return p.recs.filterNot { it.alId in hidden } to p.hasNext
    }

    /** "For you" with no username has nothing to go on, so it shows what's trending instead of an error. */
    private fun effectiveMode(q: Query) =
        if (q.mode == ListMode.FOR_YOU && settings.aniListUser.isBlank()) ListMode.TRENDING else q.mode

    private fun hiddenIds(q: Query): Set<Int> =
        if (q.hideListed && settings.aniListUser.isNotBlank()) {
            runCatching { entries().map { it.mediaId }.toSet() }.getOrDefault(emptySet())
        } else {
            emptySet()
        }

    private inline fun cached(q: Query, compute: () -> List<AnimeRec>): List<AnimeRec> {
        results[q]?.let { (t, r) -> if (System.currentTimeMillis() - t < CACHE_MS) return r }
        return compute().also { results[q] = System.currentTimeMillis() to it }
    }

    private fun forYou(q: Query): List<AnimeRec> {
        val list = entries()
        val seeds = list.filter { it.status in Ranker.SEED_STATUSES }
            .sortedByDescending { it.updatedAt }
            .take(settings.seedCount)
            .map { Ranker.Seed(it.mediaId, it.title, it.status) }
        if (seeds.isEmpty()) return trendingFallback(q, list)
        val exclude = if (q.hideListed) list.map { it.mediaId }.toSet() else emptySet()
        return finish(Ranker.rank(seeds, al.recommendations(seeds.map { it.id }), exclude, q))
    }

    /** A list with nothing watched or completed yet: trending, still minus what's on the list. */
    private fun trendingFallback(q: Query, list: List<AniList.Entry>): List<AnimeRec> {
        val hidden = if (q.hideListed) list.map { it.mediaId }.toSet() else emptySet()
        val recs = al.browse(q.copy(mode = ListMode.TRENDING), 1, 50).recs
        return finish(recs.filterNot { it.alId in hidden })
    }

    private fun similar(q: Query): List<AnimeRec> {
        if (q.text.isBlank()) throw ApiException("Type a title in the search box to find similar anime.")
        val seed = al.findByTitle(q.text) ?: throw ApiException("No anime found for \"${q.text}\".")
        val exclude = HashSet<Int>().apply {
            add(seed.alId)
            addAll(hiddenIds(q))
        }
        val seeds = listOf(Ranker.Seed(seed.alId, seed.title, "COMPLETED"))
        return finish(Ranker.rank(seeds, al.recommendations(listOf(seed.alId), perSeed = 30), exclude, q))
    }

    private fun finish(recs: List<AnimeRec>): List<AnimeRec> =
        recs.onEach { r ->
            why[r.url] = buildString {
                if (r.because.isNotEmpty()) appendLine("Because you watched: " + r.because.take(4).joinToString(", "))
                if (r.votes > 0) append("AniList recommendation votes: ").append(r.votes)
            }.trim()
        }

    private fun entries(): List<AniList.Entry> {
        alList?.let { (t, l) -> if (System.currentTimeMillis() - t < CACHE_MS) return l }
        return al.userList(settings.aniListUser.trim()).also { alList = System.currentTimeMillis() to it }
    }

    companion object {
        private const val CACHE_MS = 30 * 60 * 1000L
    }
}
