package eu.kanade.tachiyomi.extension.all.trackerrecs

import org.junit.Assert.assertEquals
import org.junit.Test

class DescriptionTest {
    private fun rec(text: String?) = Rec(
        title = "T", altTitles = listOf("Other name"), type = "manhwa", year = 2025, status = "releasing", description = text,
    ).apply {
        rating = 80.0
        chapters = 96
        alVotes = 7
        reasons += "MangaBaka For You"
    }

    private val top = "★ 80/100 community rating\nManhwa · 2025 · Releasing · 96 ch"

    @Test fun pickBasedOnReading() {
        val r = rec("A story.\n\n(Source: Tapas)").apply { because += listOf("A", "B") }
        assertEquals("$top\nNew since your last refresh\nBecause you read: A, B\n\nA story.", Description.of(r, true, Description.because(r)))
    }

    @Test fun pickWithoutReasonHasNoEmptyLines() {
        val r = rec("A story.")
        assertEquals("$top\n\nA story.", Description.of(r, false, Description.because(r)))
        assertEquals("$top\n\nA story.", Description.of(r, false, null))
        assertEquals(top, Description.of(rec(null), false, ""))
        assertEquals("A story.", Description.of(Rec(description = "A story."), false, null))
    }

    @Test fun onlyEnglishNamesShow() {
        val r = Rec(title = "Solo Leveling", altTitles = listOf("나 혼자만 레벨업"), englishTitles = listOf("Solo Leveling", "Only I Level Up", "only i level up"))
        assertEquals("Also known as: Only I Level Up", Description.of(r, false, null))
        assertEquals("", Description.of(Rec(title = "T", altTitles = listOf("Na Honjaman"), englishTitles = listOf("t")), false, null))
    }

    @Test fun originalAndOfficialLinksGo() {
        fun left(text: String) = Description.of(Rec(description = text), false, null)
        val naver = "[Naver Series](https://series.naver.com/a?x=1)"
        val kakao = "[KakaoPage](https://page.kakao.com/content/2)"
        listOf(
            "**Original Webtoon:**  \n$naver, $kakao",
            "**Original Webtoon :**\n$naver\n\n**Official Translations:**  \n[Japanese](https://mechacomic.jp/books/1)",
            "**Original Novel:**  \nVolumes: $kakao, $naver  \nChapters: KakaoPage ([R19](https://a.b/1), [R15](https://a.b/2))",
            "**Original Webtoon:**\nShortz, $kakao",
            "Original Webtoon: $naver",
            "[Official Korean](https://ridibooks.com/v2/Detail?id=7)",
            "**Original Webtoon:**  \nBomtoon",
            "Original Webtoon: Kodoku Stu",
            "Source: $naver",
            "Source: $naver, Translated",
        ).forEach { assertEquals(it, "A story.", left("A story.\n\n$it")) }
        val notes = "## Notes\nAfter story specials are included in [Kimi no Iru Machi](https://mangabaka.org/search?q=1)."
        assertEquals("A story.\n\n$notes", left("A story.\n\n**Original Webtoon:**\n$naver\n\n$notes"))
        assertEquals("Official: the king has spoken.", left("Official: the king has spoken."))
    }

    @Test fun sourceCreditsGo() {
        fun left(text: String) = Description.of(Rec(description = text), false, null)
        listOf("(Source: Tapas)", "(source: Yen Press, edited)", "[Source: MU]", "_(Source: Kodansha (US))_", "(Source: [Viz](https://viz.com))").forEach {
            assertEquals(it, "A story.", left("A story. $it"))
            assertEquals(it, "A story.\n\nNote: one.", left("A story.\n\n$it\n\nNote: one."))
        }
        assertEquals("He is the source (of evil).", left("He is the source (of evil)."))
    }
}
