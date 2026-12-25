package eu.kanade.tachiyomi.extension.all.trackerrecs

/** The text shown on a title's page. */
internal object Description {
    /** A credit closing a line, such as "(Source: Tapas)", with any markdown around it. */
    private val CREDIT = Regex("""[ \t]*[*_~]*[(\[]\s*[*_]*source[*_]*\s*:(?:[^()\[\]\n]|\([^()\n]*\)|\[[^\[\]\n]*\])*[)\]][*_~.]*[ \t]*$""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

    private val LINK = Regex("""\[[^\[\]\n]*]\((?:[^()\n]|\([^()\n]*\))*\)|https?://\S+""")

    /** A line introducing a list of links, such as "**Original Webtoon:**" or "Official Translations:". */
    private val LINK_HEADING = Regex("""^[\s*_#>-]*(?:original|official|links?|source)\b[^:\[\]\n]{0,40}:[\s*_\\]*""", RegexOption.IGNORE_CASE)

    /** What may sit between the links of a list. */
    private val SEPARATORS = Regex("""[\s*_>,/|·•&\\-]+""")

    /** @param why the reason it was picked, if it needs saying */
    fun of(r: Rec, isNew: Boolean, why: String?): String {
        val rating = r.rating?.let { "★ ${it.toInt()}/100 community rating" }
        val al = r.alRating?.takeIf { r.rating == null || it.toInt() != r.rating?.toInt() }?.let { "AniList ${it.toInt()}%" }
        val facts = listOfNotNull(
            r.type?.let { t -> TYPES.firstOrNull { it.first == t }?.second ?: t },
            r.year?.toString(),
            r.status?.replaceFirstChar { it.uppercase() },
            r.chapters?.let { "$it ch" },
        )
        val top = listOfNotNull(
            listOfNotNull(rating, al).joinToString(" · "),
            facts.joinToString(" · "),
            "New since your last refresh".takeIf { isNew },
            why,
            englishNames(r),
        ).filter { it.isNotBlank() }.joinToString("\n")
        val synopsis = withoutLinkLists(r.description.orEmpty().replace(CREDIT, "")).replace(Regex("\n(?:[ \t\r]*\n){2,}"), "\n\n").trim()
        return listOf(top, synopsis).filter { it.isNotEmpty() }.joinToString("\n\n")
    }

    private fun englishNames(r: Rec): String? = r.englishTitles
        .filterNot { it.equals(r.title, ignoreCase = true) }
        .distinctBy { it.lowercase() }
        .take(6)
        .takeIf { it.isNotEmpty() }
        ?.joinToString(" / ", "Also known as: ")

    /** Synopses often end with lists of where to read the original and the official releases. */
    private fun withoutLinkLists(text: String): String {
        val lines = text.lines()
        fun besidesLinks(line: String) = line.replace(LINK, "").replace(SEPARATORS, "")
        fun isList(line: String) = LINK.containsMatchIn(line) && besidesLinks(line).isEmpty()
        // "Volumes: [..]" or "[..], Translated": links with only a few words of their own
        fun isLabelled(line: String) = LINK.containsMatchIn(line) && besidesLinks(line).length <= 30
        // A platform written without its link, such as "Bomtoon"
        fun isName(line: String) = line.trim().trimEnd('*', '_', '\\', ' ').let { it.isNotEmpty() && it.length <= 40 && it.last() !in ".!?…\"" }
        var underHeading = false
        var afterHeading = false
        return lines.filterIndexed { i, line ->
            val rest = LINK_HEADING.find(line)?.let { line.substring(it.range.last + 1) }
            val heading = rest != null && if (rest.isBlank()) {
                val next = lines.drop(i + 1).firstOrNull { it.isNotBlank() }.orEmpty()
                LINK.containsMatchIn(next) || isName(next)
            } else {
                isLabelled(rest) || isName(rest)
            }
            val drop = heading || isList(line) || (underHeading && isLabelled(line)) || (afterHeading && isName(line))
            underHeading = heading || (drop && underHeading)
            afterHeading = heading && rest.isNullOrBlank()
            !drop
        }.joinToString("\n")
    }

    /** Empty when it isn't based on anything read. */
    fun because(r: Rec): String =
        if (r.because.isEmpty()) "" else "Because you read: " + r.because.take(4).joinToString(", ")
}
