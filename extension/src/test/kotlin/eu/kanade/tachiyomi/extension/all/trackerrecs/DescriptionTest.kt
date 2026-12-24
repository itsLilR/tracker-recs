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

    @Test fun sourceCreditsGo() {
        fun left(text: String) = Description.of(Rec(description = text), false, null)
        listOf("(Source: Tapas)", "(source: Yen Press, edited)", "[Source: MU]", "_(Source: Kodansha (US))_", "(Source: [Viz](https://viz.com))").forEach {
            assertEquals(it, "A story.", left("A story. $it"))
            assertEquals(it, "A story.\n\nNote: one.", left("A story.\n\n$it\n\nNote: one."))
        }
        assertEquals("He is the source (of evil).", left("He is the source (of evil)."))
    }
}
