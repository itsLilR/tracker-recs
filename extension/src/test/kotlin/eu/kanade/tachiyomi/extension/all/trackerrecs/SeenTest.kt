package eu.kanade.tachiyomi.extension.all.trackerrecs

import org.junit.Assert.assertEquals
import org.junit.Test

class SeenTest {
    private var saved = ""
    private var day = 100L
    private val seen = Seen({ saved }, { saved = it }, { day })

    private val recs = listOf(Rec(mbId = 1), Rec(mbId = 2), Rec(mbId = 3))

    private fun order() = seen.sink(recs).map { it.mbId }

    private fun showOn(vararg days: Long) = days.forEach {
        day = it
        seen.record(listOf("/manga/1"))
    }

    @Test fun sinksOnlyAfterThreeEarlierDays() {
        showOn(100, 101, 102)
        assertEquals("today doesn't count", listOf(1, 2, 3), order())
        day = 103
        assertEquals(listOf(2, 3, 1), order())
    }

    @Test fun showingTwiceInADayCountsOnce() {
        showOn(100, 100, 100, 100)
        day = 101
        assertEquals(listOf(1, 2, 3), order())
    }

    @Test fun comesBackAfterTwoWeeksOutOfSight() {
        showOn(100, 101, 102)
        day = 116
        assertEquals(listOf(2, 3, 1), order())
        day = 117
        assertEquals(listOf(1, 2, 3), order())
    }

    @Test fun damagedStoreIsIgnored() {
        saved = "junk\n/manga/1\tx\ty"
        assertEquals(listOf(1, 2, 3), order())
    }
}
