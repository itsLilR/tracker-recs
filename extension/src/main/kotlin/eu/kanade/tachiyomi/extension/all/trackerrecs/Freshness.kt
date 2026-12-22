package eu.kanade.tachiyomi.extension.all.trackerrecs

/** The short message shown when "For you" opens. Android cuts these off after two lines. */
internal object Freshness {

    /**
     * @param ageMs   how long ago the list was fetched; null = just now
     * @param missing a tracker that didn't respond
     * @param newCount picks that weren't there last time; null = nothing to compare with
     */
    fun message(ageMs: Long?, missing: String?, newCount: Int?): String = when {
        missing != null -> "$missing didn't respond, so its picks are missing. Open the list again to retry"
        ageMs != null -> "Saved picks from ${ago(ageMs)}. For new ones: Filter → Refresh now"
        newCount == null -> "Picks updated just now"
        newCount == 0 -> "Picks updated just now: nothing new since last time"
        else -> "Picks updated just now: $newCount new"
    }

    private fun ago(ms: Long): String = (ms / 60_000).let { if (it < 1) "less than a minute ago" else "$it min ago" }
}
