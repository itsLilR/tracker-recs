package eu.kanade.tachiyomi.animeextension.all.animetrackerrecs

import java.time.LocalDate

/** How many placeholder episodes a title gets, and which season is "now". Pure, so it's unit tested. */
object Episodes {

    /**
     * Episodes aired so far: the next episode to air minus one when AniList has a schedule, else the
     * total (finished titles). Never more than the total when that is known. A movie is always one.
     */
    fun aired(format: String?, status: String?, total: Int?, next: Int?): Int {
        if (format == "MOVIE") return 1
        if (status == "NOT_YET_RELEASED" && next == null) return 0
        val n = when {
            next != null -> next - 1
            status == "FINISHED" -> total ?: 1
            else -> total ?: 0
        }
        val capped = if (total != null && total > 0) minOf(n, total) else n
        return capped.coerceAtLeast(0)
    }

    fun name(n: Int) = "Episode $n"

    /** AniList season for a date: winter Jan-Mar, spring Apr-Jun, summer Jul-Sep, fall Oct-Dec. */
    fun season(date: LocalDate): Pair<String, Int> {
        val s = when (date.monthValue) {
            in 1..3 -> "WINTER"
            in 4..6 -> "SPRING"
            in 7..9 -> "SUMMER"
            else -> "FALL"
        }
        return s to date.year
    }
}
