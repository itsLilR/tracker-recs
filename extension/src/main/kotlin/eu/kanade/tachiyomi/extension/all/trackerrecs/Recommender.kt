package eu.kanade.tachiyomi.extension.all.trackerrecs

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import kotlin.math.ln

/**
 * Combines MangaBaka's personal "For You" with AniList's community recommendations.
 *
 * Ranking uses only community data, never the user's own scores:
 *  - MangaBaka: position in its For You list (taste profile + co-reads)
 *  - AniList:   for each title you're reading / have read (recent ones count more), the community
 *               recommendations with their vote counts
 *  - bonus when both trackers suggest the same title
 *  - multiplied by the community rating (MangaBaka meta rating, else AniList average)
 *
 * NSFW mode works from the adult titles on the MangaBaka list only, see [adultPicks].
 */
internal class Recommender(
    private val mb: MangaBaka,
    private val al: AniList,
    private val settings: Settings,
    private val seen: Seen? = null,
) {
    /**
     * [missing] = a tracker that failed and why, e.g. "AniList (timed out)". Its picks aren't in [recs].
     * [switchedOff] = the accounts that are filled in but turned off, when that leaves nothing to make picks from.
     */
    class Result(val recs: List<Rec>, val missing: String? = null, val switchedOff: String? = null)

    private val results = ConcurrentHashMap<Query, Pair<Long, Result>>()
    private var mbLibrary: Pair<Long, List<MangaBaka.LibEntry>>? = null
    private var adult: Pair<Long, List<Rec>>? = null
    private var refreshes = 0
    private var alList: Pair<Long, List<AniList.Entry>>? = null

    /** Why each title was recommended, shown in its description. Keyed by SManga url. */
    val why = ConcurrentHashMap<String, String>()

    fun clearCache() {
        results.clear()
        mbLibrary = mbLibrary?.let { 0L to it.second } // out of date, but better than nothing if MangaBaka fails
        adult = null
        alList = null
        refreshes++
    }

    // ------------------------------------------------------------------ entry points

    fun page(q: Query, page: Int, pageSize: Int = 30): Pair<List<Rec>, Boolean> {
        val all = when (q.mode) {
            // An incomplete list is fine for scrolling on, but opening the list again retries
            ListMode.FOR_YOU -> cached(q, retryIncomplete = page == 1) { forYou(q) }
            ListMode.SIMILAR -> cached(q) { similar(q) }
            ListMode.RISING -> cached(q) { Result(order(mb.discover("rising", q).filter(q::matches), q.sort)) }
            ListMode.HIDDEN_GEMS -> cached(q) { Result(order(mb.discover("hidden-gems", q).filter(q::matches), q.sort)) }
            else -> {
                val p = mb.search(q, page, sortFor(q))
                return p.recs to p.hasNext
            }
        }.recs
        val from = (page - 1) * pageSize
        val picks = all.drop(from).take(pageSize)
        if (q.mode == ListMode.FOR_YOU && q.sort == BEST_MATCH) seen?.record(picks.map { it.url })
        // Personal picks are a short list, and strict filters make it shorter. Once it runs out, carry
        // on with everything on MangaBaka that matches the same filters.
        if (q.mode == ListMode.FOR_YOU && q.useMangaBaka && settings.useMangaBaka) {
            return if (picks.size == pageSize) picks to true else more(q, all, page - all.size / pageSize, picks)
        }
        return picks to (from + pageSize < all.size)
    }

    private fun more(q: Query, picks: List<Rec>, searchPage: Int, onThisPage: List<Rec>): Pair<List<Rec>, Boolean> {
        val shown = picks.mapTo(HashSet()) { it.url }
        val shownAl = picks.mapNotNullTo(HashSet()) { it.alId }
        val listed = Pool().apply { if (q.hideListed) runCatching { excludeLibrary() } }
        val p = try {
            mb.search(q, searchPage, sortFor(q)) { it.url !in shown && it.alId !in shownAl && !listed.excludes(it) }
        } catch (e: Exception) {
            if (onThisPage.isEmpty()) throw e
            return onThisPage to false
        }
        p.recs.forEach { why.putIfAbsent(it.url, "Matches your filters (not a personal pick)") }
        return (onThisPage + p.recs) to p.hasNext
    }

    private fun sortFor(q: Query) = when (q.mode) {
        ListMode.TRENDING_7D -> "trending_7d"
        else -> if (q.text.isBlank() && q.sort == "relevance_desc") "score_desc" else q.sort
    }

    /** When the saved list for [q] was fetched, and the list itself. */
    fun saved(q: Query): Pair<Long, Result>? = results[q]

    private val locks = ConcurrentHashMap<Query, Any>()

    /** One fetch at a time per list: SY asks for the same one from its source page and again when it's opened. */
    private fun cached(q: Query, retryIncomplete: Boolean = false, compute: () -> Result): Result {
        val before = results[q]?.second
        return synchronized(locks.getOrPut(q) { Any() }) {
            // An incomplete list is retried if it was already there when asked, not if another request just fetched it
            val saved = results[q]?.takeIf { (t, r) ->
                System.currentTimeMillis() - t < CACHE_MS && !(retryIncomplete && r.missing != null && r === before)
            }
            saved?.second ?: compute().also { results[q] = System.currentTimeMillis() to it }
        }
    }

    // ------------------------------------------------------------------ For you

    private fun forYou(q: Query): Result {
        val useMb = q.useMangaBaka && settings.useMangaBaka && settings.mangaBakaToken.isNotBlank()
        val useAl = q.useAniList && settings.useAniList && settings.aniListUser.isNotBlank()
        if (!useMb && !useAl) return noPicks(q)
        val pool = Pool()
        val errors = LinkedHashMap<String, Throwable>()
        var liked = emptyList<Rec>()

        if (useMb) {
            runCatching {
                if (q.hideListed) pool.excludeLibrary()
                if (q.nsfw) liked = adultTitles().filter { r -> settings.neverShow.none(r::has) }.takeIf { it.size >= MIN_LIKED }.orEmpty()
                if (liked.isNotEmpty()) adultPicks(pool, liked, q, withAniList = useAl)
                // Based on the whole list, which is mostly not adult, so it counts for less here
                val weight = if (liked.isEmpty()) 1.0 else 0.5
                runCatching { mb.forYou(settings.mangaBakaToken, q).recs }
                    .onFailure { if (it is AccountException || pool.isEmpty()) throw it }
                    .getOrDefault(emptyList())
                    .forEach { it.mbScore *= weight; pool.add(it) }
            }.onFailure { if (it is AccountException) throw it else errors["MangaBaka"] = it }
        }
        if (useAl) {
            runCatching {
                val list = aniListEntries()
                if (q.hideListed) list.forEach { pool.excludeAl += it.mediaId }
                val seeds = list.filter { it.status in SEED_STATUSES }
                    .sortedByDescending { it.updatedAt }
                    .take(settings.seedCount)
                addAniListRecs(pool, seeds.map { it.mediaId to it.title })
            }.onFailure { if (it is AccountException) throw it else errors["AniList"] = it }
        }
        if (pool.isEmpty() && errors.isNotEmpty()) throw errors.values.first()
        var ranked = pool.ranked(q, bothActive = useMb && useAl, liked = liked)
        // Only "Best match" is our own order; a sort the user picked stays as picked
        if (q.sort == BEST_MATCH && settings.sinkSeen) seen?.let { ranked = it.sink(ranked) }
        return Result(ranked, errors.entries.firstOrNull()?.let { "${it.key} (${reasonOf(it.value)})" })
    }

    /**
     * With no account to use, there is something to set up. With one that is only switched off, the list
     * carries on with everything that matches the filters, see [more].
     */
    private fun noPicks(q: Query): Result {
        val off = listOfNotNull(
            "MangaBaka".takeIf { settings.mangaBakaToken.isNotBlank() },
            "AniList".takeIf { settings.aniListUser.isNotBlank() },
        ).joinToString(" and ")
        if (off.isEmpty()) {
            throw ApiException(
                "Add your MangaBaka token and/or AniList username in this extension's settings " +
                    "(Browse → Extensions → Tracker Recs → ⚙), or pick another list in Filter.",
            )
        }
        if (!q.useMangaBaka || !settings.useMangaBaka) {
            throw ApiException(
                "No picks, as $off ${if (" and " in off) "are" else "is"} switched off. Check the Use switches in Filter and in this extension's settings, or pick another list in Filter.",
            )
        }
        return Result(emptyList(), switchedOff = off)
    }

    /** The adult titles on the user's MangaBaka list, with their tags. Dropped ones say nothing about taste. */
    private fun adultTitles(): List<Rec> {
        adult?.let { (t, l) -> if (System.currentTimeMillis() - t < CACHE_MS) return l }
        val ids = mangaBakaLibrary().filter { !it.dropped && (it.rating == null || it.rating == "pornographic") }.map { it.mbId }
        return mb.batch(ids).values
            .filter { r -> r.contentRating == "pornographic" && r.tagIds.orEmpty().none { it in BLOCKED_TAGS_NSFW } }
            .also { adult = System.currentTimeMillis() to it }
    }

    /**
     * Adds what is similar to [liked] titles, what their readers also like, and well rated titles with the
     * genres they share. Only a few liked titles are used at a time to keep it quick: different ones every
     * day and after every refresh, preferring those that pass the filters (doujinshi for doujinshi).
     */
    internal fun adultPicks(adder: (Rec) -> Unit, liked: List<Rec>, q: Query, withAniList: Boolean) {
        val turn = System.currentTimeMillis() / DAY_MS + refreshes
        val seeds = liked.sortedBy { it.mbId }.shuffled(Random(turn)).sortedByDescending(q::matches).take(ADULT_SEEDS)
        seeds.forEach { seed -> mb.related(seed.mbId!!, q).forEach { it.because += seed.title; adder(it) } }
        (Taste.favourites(liked, FAVOURITES) - q.excludeGenres.toSet()).forEach { g ->
            runCatching { mb.withGenre(g, q) }.getOrDefault(emptyList()).forEach(adder)
        }
        if (withAniList) runCatching { addAniListRecs(adder, liked.mapNotNull { r -> r.alId?.let { it to r.title } }.take(50)) }
    }

    private fun adultPicks(pool: Pool, liked: List<Rec>, q: Query, withAniList: Boolean) = adultPicks(pool::add, liked, q, withAniList)

    /** [sortRecs], plus the trend sorts, which need AniList's reader counts. */
    private fun order(recs: List<Rec>, sort: String): List<Rec> {
        val days = TRENDS[sort] ?: return sortRecs(recs, sort)
        // Only the best picks when there are many, to stay well inside AniList's limit
        val ids = recs.mapNotNull { it.alId }.take(TREND_MAX)
        val gained = if (ids.isEmpty()) emptyMap() else runCatching { al.readersGained(ids, days) }.getOrDefault(emptyMap())
        return sortByTrend(recs, days, gained)
    }

    // ------------------------------------------------------------------ Similar to one title

    private fun similar(q: Query): Result {
        if (q.text.isBlank()) throw ApiException("Type a title in the search box to find similar series.")
        val seed = mb.findByTitle(q.text) ?: throw ApiException("No series found for \"${q.text}\".")
        return similarTo(seed, q)
    }

    private fun similarTo(seed: Rec, q: Query, explain: Boolean = true): Result {
        val pool = Pool()
        seed.mbId?.let { pool.excludeMb += it }
        seed.alId?.let { pool.excludeAl += it }
        if (q.hideListed) runCatching { pool.excludeLibrary() }

        val useMb = q.useMangaBaka && settings.useMangaBaka
        val useAl = q.useAniList && settings.useAniList && seed.alId != null
        if (useMb) seed.mbId?.let { id -> mb.related(id, q).forEach { it.because += seed.title; pool.add(it) } }
        if (useAl) runCatching { addAniListRecs(pool, listOf(seed.alId!! to seed.title)) }
        return Result(pool.ranked(q, bothActive = useMb && useAl, explain = explain))
    }

    // ------------------------------------------------------------------ Related to an opened title

    /** Titles like the one at [url], for the app's related section. [q] carries the content and default filters. */
    fun related(url: String, q: Query): List<Rec> {
        val asked = q.copy(mode = ListMode.SIMILAR, sort = BEST_MATCH, text = url)
        return cached(asked) {
            val id = url.substringAfterLast('/').toInt()
            val seed = if (url.startsWith("/al/")) {
                mb.byAniList(id)?.also { it.alId = id } ?: Rec(alId = id)
            } else {
                mb.series(id)
            }
            // Not "Because you read": the opened title may be one the user has never read
            similarTo(seed, asked, explain = false).also { result ->
                val reason = if (seed.title.isBlank()) "Similar title" else "Similar to ${seed.title}"
                result.recs.forEach { why.putIfAbsent(it.url, reason) }
            }
        }.recs.take(RELATED_MAX)
    }

    private fun addAniListRecs(pool: Pool, seeds: List<Pair<Int, String>>) = addAniListRecs(pool::add, seeds)

    private fun addAniListRecs(adder: (Rec) -> Unit, seeds: List<Pair<Int, String>>) {
        if (seeds.isEmpty()) return
        val titles = seeds.toMap()
        val rank = seeds.mapIndexed { i, (id, _) -> id to i }.toMap()
        al.recommendations(seeds.map { it.first }).forEach { s ->
            // Most recently updated seeds weigh 1.0, the oldest 0.5
            val w = 1.0 - 0.5 * (rank[s.seedId] ?: 0) / seeds.size.coerceAtLeast(1)
            s.recs.forEach { (votes, r) ->
                if (votes <= 0) return@forEach
                r.alRaw = w * ln(1.0 + votes)
                r.alVotes = votes
                titles[s.seedId]?.takeIf { it.isNotBlank() }?.let { r.because += it }
                r.reasons += "AniList community recs"
                adder(r)
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun aniListEntries(): List<AniList.Entry> {
        alList?.let { (t, l) -> if (System.currentTimeMillis() - t < CACHE_MS) return l }
        val list = try {
            al.userList(settings.aniListUser.trim())
        } catch (e: ApiException) {
            if ("HTTP 404" in e.message.orEmpty()) {
                throw AccountException("AniList has no user \"${settings.aniListUser.trim()}\". Fix or clear the username in the extension settings.")
            }
            throw e
        }
        return list.also { alList = System.currentTimeMillis() to it }
    }

    private fun mangaBakaLibrary(): List<MangaBaka.LibEntry> {
        mbLibrary?.let { (t, l) -> if (System.currentTimeMillis() - t < CACHE_MS) return l }
        return try {
            mb.library(settings.mangaBakaToken).also { mbLibrary = System.currentTimeMillis() to it }
        } catch (e: AccountException) {
            throw e
        } catch (e: IOException) {
            mbLibrary?.second ?: throw e
        }
    }

    /** Candidates merged by AniList id / MangaBaka id, so one title from both trackers is one entry. */
    private inner class Pool {
        private val byKey = LinkedHashMap<String, Rec>()
        private val mbIndex = HashMap<Int, Rec>()
        private val alIndex = HashMap<Int, Rec>()
        val excludeMb = HashSet<Int>()
        val excludeAl = HashSet<Int>()

        fun isEmpty() = byKey.isEmpty()

        fun excludes(r: Rec) = (r.mbId != null && r.mbId in excludeMb) || (r.alId != null && r.alId in excludeAl)

        fun excludeLibrary() {
            if (settings.useMangaBaka && settings.mangaBakaToken.isNotBlank()) {
                mangaBakaLibrary().forEach { e -> excludeMb += e.mbId; e.alId?.let { excludeAl += it } }
            }
            if (settings.useAniList && settings.aniListUser.isNotBlank()) {
                runCatching { aniListEntries().forEach { excludeAl += it.mediaId } }
            }
        }

        fun add(r: Rec) {
            val existing = r.alId?.let { alIndex[it] } ?: r.mbId?.let { mbIndex[it] }
            if (existing != null) {
                // Prefer the MangaBaka record's metadata, but keep both trackers' signals
                existing.mergeFrom(r)
                index(existing)
                return
            }
            byKey[r.key] = r
            index(r)
        }

        private fun index(r: Rec) {
            r.alId?.let { alIndex[it] = r }
            r.mbId?.let { mbIndex[it] = r }
        }

        /** With [liked] titles, picks sharing their tags move up. */
        fun ranked(q: Query, bothActive: Boolean, liked: List<Rec> = emptyList(), explain: Boolean = true): List<Rec> {
            // Chapter counts are checked last, once the best picks without one have been looked up
            val unique = byKey.values.distinct()
                .filterNot(::excludes)
                .filter(q.copy(minChapters = null)::matches)
            val maxAl = unique.maxOfOrNull { it.alRaw }?.takeIf { it > 0 } ?: 1.0
            val taste = if (liked.isEmpty()) emptyMap() else Taste(liked, unique).scores(unique)
            val (wMb, wAl) = if (bothActive) 0.5 to 0.5 else 1.0 to 1.0
            unique.forEach { r ->
                val mbPart = r.mbScore
                val alPart = r.alRaw / maxAl
                var base = wMb * mbPart + wAl * alPart
                if (mbPart > 0 && alPart > 0) base += 0.2
                val community = (r.rating ?: r.alRating ?: 60.0) / 100.0
                r.score = base * (0.55 + 0.45 * community)
                taste[r]?.let { r.score = (r.score + 0.6 * it) * (1.0 + 0.1 * (r.because.size - 1).coerceIn(0, 4)) }
            }
            return order(enoughChapters(unique.sortedByDescending { it.score }, q), q.sort).onEach { if (explain) why[it.url] = Description.because(it) }
        }
    }

    /**
     * AniList has no chapter count for series that are still running, so for the best of those MangaBaka's is used.
     * Only a few, as each is a request of its own; the others are left out.
     */
    private fun Pool.enoughChapters(recs: List<Rec>, q: Query): List<Rec> {
        if (q.minChapters == null) return recs
        recs.filter { it.chapters == null && it.mbId == null }.take(CHAPTER_LOOKUPS).forEach { r ->
            r.alId?.let(mb::byAniList)?.let(r::mergeFrom)
        }
        // Checked again, as MangaBaka may also have told more about them
        return recs.filter(q::matches).filterNot(::excludes).distinctBy { it.url }
    }

    companion object {
        private const val BEST_MATCH = "relevance_desc"
        private const val RELATED_MAX = 30
        private const val CACHE_MS = 30 * 60 * 1000L
        private const val TREND_MAX = 400
        private const val DAY_MS = 24 * 60 * 60 * 1000L
        /** Fewer adult titles than this say too little; the usual picks are used instead. */
        private const val MIN_LIKED = 3
        private const val ADULT_SEEDS = 6
        private const val FAVOURITES = 4
        private const val CHAPTER_LOOKUPS = 15
        private val SEED_STATUSES = setOf("CURRENT", "COMPLETED", "REPEATING")
    }
}
