package eu.kanade.tachiyomi.extension.all.trackerrecs

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Which tags a set of liked titles have in common. A tag counts for more the more of the liked titles have
 * it, and for less the more common it is among the candidates (nearly every adult title is tagged Hentai).
 */
class Taste(liked: List<Rec>, candidates: List<Rec>) {
    private val weights: Map<Int, Double>

    init {
        val inLiked = liked.mapNotNull { it.tagIds }
        val inPool = candidates.mapNotNull { it.tagIds }
        val common = HashMap<Int, Int>().apply { inPool.forEach { t -> t.forEach { merge(it, 1, Int::plus) } } }
        weights = counts(inLiked).mapValues { (tag, n) ->
            (n.toDouble() / inLiked.size).pow(1.5) * ln(1.0 + inPool.size.toDouble() / (common[tag] ?: 1))
        }
    }

    /** 0 to 1 for each candidate, 1 being the closest match among them. */
    fun scores(candidates: List<Rec>): Map<Rec, Double> {
        val raw = candidates.associateWith { r ->
            val tags = r.tagIds.orEmpty()
            // Heavily tagged titles would otherwise always win
            if (tags.isEmpty()) 0.0 else tags.sumOf { weights[it] ?: 0.0 } / sqrt(tags.size + 10.0)
        }
        val best = raw.values.maxOrNull()?.takeIf { it > 0 } ?: return raw.mapValues { 0.0 }
        return raw.mapValues { it.value / best }
    }

    companion object {
        /** Tags on at least two of the titles, and on how many. */
        private fun counts(liked: List<Set<Int>>): Map<Int, Int> =
            HashMap<Int, Int>().apply { liked.forEach { t -> t.forEach { merge(it, 1, Int::plus) } } }.filterValues { it > 1 }

        /** The filterable NSFW genres the liked titles have most often. */
        fun favourites(liked: List<Rec>, max: Int): List<Genre> {
            val n = counts(liked.mapNotNull { it.tagIds })
            return genresFor(GenreKind.NSFW, nsfwMode = true)
                .filter { it.mbTagId in n }
                .sortedByDescending { n.getValue(it.mbTagId) }
                .take(max)
        }
    }
}
