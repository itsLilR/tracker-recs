package eu.kanade.tachiyomi.extension.all.trackerrecs

import java.util.TimeZone

/**
 * Remembers on how many days each For You pick was shown, so that the same ones don't sit on top for ever.
 * Kept as one line per title: url, days shown, last day shown.
 */
internal class Seen(
    private val load: () -> String,
    private val save: (String) -> Unit,
    private val today: () -> Long = ::localDay,
) {
    private class Entry(val days: Int, val last: Long)

    /** Titles shown on [TOO_OFTEN] earlier days go after the rest, otherwise in the same order. */
    @Synchronized
    fun sink(recs: List<Rec>): List<Rec> {
        val now = today()
        val known = read(now)
        // Today doesn't count, so the list keeps one order all day
        val (stale, fresh) = recs.partition { r ->
            val e = known[r.url]
            e != null && (if (e.last == now) e.days - 1 else e.days) >= TOO_OFTEN
        }
        return fresh + stale
    }

    @Synchronized
    fun record(urls: List<String>) {
        val now = today()
        val known = read(now)
        var changed = false
        urls.forEach { url ->
            val e = known[url]
            if (e?.last != now) {
                known[url] = Entry((e?.days ?: 0) + 1, now)
                changed = true
            }
        }
        if (changed) save(known.entries.joinToString("\n") { "${it.key}\t${it.value.days}\t${it.value.last}" })
    }

    /** Without the titles not shown for [FORGET_AFTER] days, which start afresh. */
    private fun read(now: Long): LinkedHashMap<String, Entry> {
        val out = LinkedHashMap<String, Entry>()
        load().lineSequence().forEach { line ->
            val parts = line.split('\t')
            if (parts.size != 3) return@forEach
            val days = parts[1].toIntOrNull() ?: return@forEach
            val last = parts[2].toLongOrNull() ?: return@forEach
            if (now - last <= FORGET_AFTER) out[parts[0]] = Entry(days, last)
        }
        return out
    }

    companion object {
        private const val TOO_OFTEN = 3
        private const val FORGET_AFTER = 14
        private const val DAY_MS = 24 * 60 * 60 * 1000L

        private fun localDay(): Long {
            val now = System.currentTimeMillis()
            return (now + TimeZone.getDefault().getOffset(now)) / DAY_MS
        }
    }
}
