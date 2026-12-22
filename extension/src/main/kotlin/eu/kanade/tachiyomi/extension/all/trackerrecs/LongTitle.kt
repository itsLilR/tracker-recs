package eu.kanade.tachiyomi.extension.all.trackerrecs

/**
 * Doujinshi sites pack everything into the title: "(C99) [Circle (Artist)] Romaji | English (Parody) [English]".
 * MangaBaka finds nothing for that, only for the romaji or English name on its own.
 */
internal object LongTitle {
    private val START = Regex("""^\s*(?:\([^)]*\)\s*)?\[[^\]]+]\s*(?=\S)""")
    private val END = Regex("""\s*(?:\[[^\]]*]|\([^)]*\)|\{[^}]*\})\s*$""")
    private val DASH = Regex("""\s[-–]\s""")

    /** What to search for, in order: the text as typed, then each name in it, then the parts around a dash. */
    fun searches(text: String): List<String> {
        var rest = text.replaceFirst(START, "")
        while (true) {
            val cut = rest.replaceFirst(END, "")
            if (cut == rest || cut.isBlank()) break
            rest = cut
        }
        val names = rest.split(" | ").map { it.trim() }.filter { it.isNotEmpty() }
        val parts = names.filter { DASH.containsMatchIn(it) }.flatMap { it.split(DASH) }.map { it.trim() }
            .filter { key(it).count { c -> c == ' ' } >= 2 } // one or two words could be anything
        return (listOf(text.trim()) + names + parts).distinct()
    }

    /** Circle and artist from the front of a long title, as [key]s. */
    fun people(text: String): Set<String> = START.find(text)?.value.orEmpty().substringAfter('[', "")
        .split('(', ')', ']', ',').map(::key).filter { it.isNotEmpty() }.toSet()

    /** For comparing titles: lower case, letters and digits only. */
    fun key(s: String) = s.lowercase().map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").trim().replace(Regex(" +"), " ")
}
