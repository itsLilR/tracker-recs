package eu.kanade.tachiyomi.extension.all.trackerrecs

import java.util.concurrent.ConcurrentHashMap

/** Genres typed in the filter: any of MangaBaka's tags, so that not all of them need a tick box. */
object OtherGenres {
    class Tag(val id: Int, val name: String, val titles: Int)

    /** The same tag has to be the same object each time, or saved lists wouldn't be found again. */
    private val made = ConcurrentHashMap<Int, Genre>()

    /** "Vampires, -Zombies" to what to include and what to exclude. [tags] is only read for names not in [GENRES]. */
    fun parse(text: String, tags: () -> List<Tag>, blocked: Set<Int>): Pair<List<Genre>, List<Genre>> {
        val (exclude, include) = text.split(',', ';').map { it.trim() }.filter { it.any(Char::isLetterOrDigit) }.partition { it.startsWith("-") }
        return include.map { find(it, tags, blocked) }.distinct() to exclude.map { find(it.drop(1), tags, blocked) }.distinct()
    }

    private fun find(typed: String, tags: () -> List<Tag>, blocked: Set<Int>): Genre {
        val key = LongTitle.key(typed)
        NEVER_SHOW_CHOICES.firstOrNull { g -> LongTitle.key(g.name.substringBefore(" (")) == key || g.aniList.any { LongTitle.key(it) == key } }?.let { return it }
        if (key == LongTitle.key(DOUJINSHI.name)) return DOUJINSHI
        val all = tags()
        // A few names are used twice; the bigger one is the one people mean
        val tag = all.filter { LongTitle.key(it.name) == key }.maxByOrNull { it.titles }
        if (tag == null) {
            val close = all.filter { it.id !in blocked && key in LongTitle.key(it.name) }.sortedByDescending { it.titles }.take(4)
            throw ApiException("No genre called \"${typed.trim()}\"." + if (close.isEmpty()) "" else " Did you mean ${close.joinToString(" / ") { it.name }}?")
        }
        if (tag.id in blocked) throw ApiException("\"${tag.name}\" is always blocked.")
        return NEVER_SHOW_CHOICES.firstOrNull { it.mbTagId == tag.id } ?: made.getOrPut(tag.id) { Genre(tag.name, tag.id, setOf(tag.name)) }
    }
}
