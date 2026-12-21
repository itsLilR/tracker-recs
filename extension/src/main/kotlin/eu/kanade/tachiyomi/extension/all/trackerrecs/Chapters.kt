package eu.kanade.tachiyomi.extension.all.trackerrecs

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Placeholder chapters, so a title added to the library from here can be migrated to a real
 * source with chapters lined up (the app matches chapters by number when migrating).
 *
 * Numbers and dates come from MangaUpdates' release list where known; chapters it doesn't list
 * are filled in up to the tracker's chapter count, with dates estimated between known ones.
 */
internal class Placeholder(val number: Float, val date: Long, val note: String)

internal class MangaUpdates(private val http: Http) {
    private val api = "https://api.mangaupdates.com/v1"

    /** Chapter number -> earliest release date (ms, 0 if unknown) and the groups that released it. */
    fun releases(muId: String, maxPages: Int = 8): Map<Float, Pair<Long, Set<String>>> {
        val seriesId = runCatching { muId.toLong(36) }.getOrNull() ?: return emptyMap()
        val out = HashMap<Float, Pair<Long, Set<String>>>()
        var page = 1
        while (page <= maxPages) {
            val body = JSONObject()
                .put("search", seriesId.toString())
                .put("search_type", "series")
                .put("perpage", PER_PAGE)
                .put("page", page)
                .put("orderby", "date")
                .put("asc", "desc")
            val o = JSONObject(http.postJson("$api/releases/search", body, cacheMs = HOUR))
            val results = o.arr("results").objects()
            results.forEach { r ->
                val rec = r.obj("record") ?: return@forEach
                val date = parseDate(rec.str("release_date"))
                val groups = rec.arr("groups").objects().mapNotNull { it.str("name") }.toSet()
                chapterNumbers(rec.str("chapter")).forEach { n ->
                    val prev = out[n]
                    out[n] = when {
                        prev == null -> date to groups
                        // Keep the earliest real date; collect every group
                        date > 0 && (prev.first == 0L || date < prev.first) -> date to (prev.second + groups)
                        else -> prev.first to (prev.second + groups)
                    }
                }
            }
            val total = o.int("total_hits") ?: 0
            if (results.size < PER_PAGE || page * PER_PAGE >= total) break
            page++
        }
        return out
    }

    companion object {
        private const val PER_PAGE = 100
        private const val HOUR = 60 * 60 * 1000L

        private val RANGE = Regex("""^\D*(\d+(?:\.\d+)?)(?:\s*-\s*(\d+(?:\.\d+)?))?""")

        /** "147" -> [147], "10.5" -> [10.5], "402-405" -> [402..405], "362v2" -> [362]; junk -> []. */
        fun chapterNumbers(raw: String?): List<Float> {
            val m = RANGE.find(raw?.trim() ?: return emptyList()) ?: return emptyList()
            val a = m.groupValues[1].toFloatOrNull() ?: return emptyList()
            val b = m.groupValues[2].toFloatOrNull()
            if (b == null || b <= a || b - a > 50 || a % 1f != 0f || b % 1f != 0f) return listOf(a)
            return (a.toInt()..b.toInt()).map { it.toFloat() }
        }

        fun parseDate(s: String?): Long {
            if (s.isNullOrBlank()) return 0
            val t = runCatching { fmt().parse(s.take(10))?.time }.getOrNull() ?: return 0
            return if (t < MIN_DATE) 0 else t // MangaUpdates uses 1111-11-11 for "unknown"
        }

        fun fmt() = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

        private val MIN_DATE = -631152000000L // 1950-01-01
    }
}

internal object ChapterPlan {
    private const val MAX_CHAPTERS = 5000

    /**
     * Every whole chapter from 1 to the highest known number, plus any decimal chapters
     * MangaUpdates lists. Newest first, as sources return them.
     */
    fun build(rec: Rec, known: Map<Float, Pair<Long, Set<String>>>): List<Placeholder> {
        val maxKnown = known.keys.filter { it % 1f == 0f }.maxOrNull()?.toInt() ?: 0
        val last = maxOf(rec.chapters ?: 0, maxKnown).coerceAtMost(MAX_CHAPTERS)
        if (last <= 0 && known.isEmpty()) return emptyList()

        val numbers = (1..last).map { it.toFloat() }.toSortedSet()
        known.keys.filter { it > 0f && it <= MAX_CHAPTERS }.forEach { numbers += it }

        // Real dates that fit the order (newest chapters first). Older chapters re-released later,
        // e.g. a whole back catalogue put on a new platform, would otherwise get recent dates.
        val trusted = HashMap<Float, Long>()
        var floor = Long.MAX_VALUE
        known.entries.filter { it.value.first > 0 }.sortedByDescending { it.key }.forEach { (n, v) ->
            if (v.first <= floor) {
                trusted[n] = v.first
                floor = v.first
            }
        }

        // Anchors for estimates: start date at chapter 1, trusted dates, end date at the last chapter
        val anchors = sortedMapOf<Float, Long>()
        trusted.forEach { (n, d) -> anchors[n] = d }
        MangaUpdates.parseDate(rec.startDate).takeIf { it > 0 }?.let { start ->
            if (start <= (anchors[1f] ?: Long.MAX_VALUE) && start <= floor) anchors[1f] = start
        }
        if (rec.status == "completed" || rec.status == "cancelled") {
            MangaUpdates.parseDate(rec.endDate).takeIf { it > 0 }?.let { end ->
                if (anchors.isEmpty() || anchors.lastKey() < last) anchors[last.toFloat()] = end
            }
        }
        val points = monotonic(anchors)

        return numbers.map { n ->
            val groups = known[n]?.second.orEmpty().take(3).joinToString(", ")
            val real = trusted[n]
            val date = real ?: estimate(points, n)
            val note = when {
                real != null -> groups.ifBlank { "Released" }
                date > 0 -> listOf(groups, "estimated date").filter { it.isNotBlank() }.joinToString(" · ")
                else -> groups.ifBlank { "Placeholder" }
            }
            Placeholder(n, date, note)
        }.sortedByDescending { it.number }
    }

    /** Drops anchors whose date goes backwards, so estimates stay in order. */
    private fun monotonic(anchors: Map<Float, Long>): List<Pair<Float, Long>> {
        val out = ArrayList<Pair<Float, Long>>()
        anchors.forEach { (n, d) -> if (out.isEmpty() || d >= out.last().second) out += n to d }
        return out
    }

    private fun estimate(points: List<Pair<Float, Long>>, n: Float): Long {
        if (points.isEmpty()) return 0
        if (n <= points.first().first) return points.first().second
        if (n >= points.last().first) return points.last().second
        val i = points.indexOfFirst { it.first >= n }
        val (n1, d1) = points[i - 1]
        val (n2, d2) = points[i]
        return d1 + ((d2 - d1) * ((n - n1) / (n2 - n1))).toLong()
    }

    fun name(n: Float): String {
        val num = if (n % 1f == 0f) n.toInt().toString() else n.toString()
        return "Chapter $num"
    }
}
