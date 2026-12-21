package eu.kanade.tachiyomi.extension.all.trackerrecs

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class ChaptersTest {
    @Test fun parsesChapterNumbers() {
        assertEquals(listOf(147f), MangaUpdates.chapterNumbers("147"))
        assertEquals(listOf(10.5f), MangaUpdates.chapterNumbers("10.5"))
        assertEquals(listOf(402f, 403f, 404f, 405f), MangaUpdates.chapterNumbers("402-405"))
        assertEquals(listOf(362f), MangaUpdates.chapterNumbers("362v2"))
        assertEquals(listOf(12f), MangaUpdates.chapterNumbers("c.12"))
        assertEquals(emptyList<Float>(), MangaUpdates.chapterNumbers("Oneshot"))
        assertEquals(0L, MangaUpdates.parseDate("1111-11-11"))
    }

    @Test fun fillsGapsAndEstimatesDates() {
        val d = { s: String -> MangaUpdates.parseDate(s) }
        val rec = Rec(mbId = 1, chapters = 10, startDate = "2020-01-01", endDate = "2020-10-01", status = "completed")
        val known = mapOf(5f to (d("2020-05-01") to setOf("G")), 5.5f to (d("2020-05-10") to setOf("G")))
        val p = ChapterPlan.build(rec, known)
        assertEquals(11, p.size)
        assertEquals(10f, p.first().number)
        assertEquals(1f, p.last().number)
        assertEquals(d("2020-01-01"), p.last().date)
        assertEquals(d("2020-10-01"), p.first().date)
        assertEquals("G", p.first { it.number == 5f }.note)
        assertTrue(p.first { it.number == 3f }.note.contains("estimated"))
        // dates never go up as chapters go down
        assertTrue(p.zipWithNext().all { (a, b) -> a.date >= b.date })
    }

    @Test fun live() {
        assumeTrue(System.getenv("LIVE_API") == "1")
        val settings = object : Settings {
            override val mangaBakaToken = ""; override val aniListUser = ""; override val useMangaBaka = true
            override val useAniList = true; override val allowedRatings = ContentMode.SFW.ratings; override val titleLanguage = "en"
            override val hideListed = false; override val seedCount = 25
        }
        val c = OkHttpClient()
        val mb = MangaBaka(Http({ c }, 400, "MB"), settings)
        val mu = MangaUpdates(Http({ c }, 1000, "MU"))
        for (id in listOf(1995)) {
            val rec = mb.series(id)
            val t = System.currentTimeMillis()
            val p = ChapterPlan.build(rec, mu.releases(rec.muId!!))
            val f = MangaUpdates.fmt()
            println("${rec.title}: mu=${rec.muId} total=${rec.chapters} -> ${p.size} chapters in ${System.currentTimeMillis() - t}ms")
            (p.take(4) + p.takeLast(3)).forEach { println("  ${ChapterPlan.name(it.number)}  ${if (it.date > 0) f.format(it.date) else "-"}  ${it.note}") }
            assertTrue(p.size >= 147)
        }
        val op = mb.findByTitle("One Piece")!!.let { mb.series(it.mbId!!) }
        val t = System.currentTimeMillis()
        val p = ChapterPlan.build(op, mu.releases(op.muId!!))
        val f = MangaUpdates.fmt()
        println("${op.title}: total=${op.chapters} -> ${p.size} chapters in ${System.currentTimeMillis() - t}ms")
        (p.take(3) + p.filter { it.number in listOf(300f, 800f, 1000f, 1050f) } + p.takeLast(2)).forEach { println("  ${ChapterPlan.name(it.number)}  ${if (it.date > 0) f.format(it.date) else "-"}  ${it.note}") }
    }
}
