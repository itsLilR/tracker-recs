package eu.kanade.tachiyomi.extension.all.trackerrecs

/** The text shown on a title's page. */
internal object Description {
    /** A credit closing a line, such as "(Source: Tapas)", with any markdown around it. */
    private val CREDIT = Regex("""[ \t]*[*_~]*[(\[]\s*[*_]*source[*_]*\s*:(?:[^()\[\]\n]|\([^()\n]*\)|\[[^\[\]\n]*\])*[)\]][*_~.]*[ \t]*$""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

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
        ).filter { it.isNotBlank() }.joinToString("\n")
        val synopsis = r.description.orEmpty().replace(CREDIT, "").replace(Regex("\n{3,}"), "\n\n").trim()
        return listOf(top, synopsis).filter { it.isNotEmpty() }.joinToString("\n\n")
    }

    /** Empty when it isn't based on anything read. */
    fun because(r: Rec): String =
        if (r.because.isEmpty()) "" else "Because you read: " + r.because.take(4).joinToString(", ")
}
