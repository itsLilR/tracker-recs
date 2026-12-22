package eu.kanade.tachiyomi.animeextension.all.animetrackerrecs

import org.junit.Assert.assertEquals
import org.junit.Test
import java.security.MessageDigest

class EpisodesTest {
    @Test fun finishedUsesTotal() = assertEquals(12, Episodes.aired("TV", "FINISHED", 12, null))

    @Test fun releasingIsNextMinusOne() = assertEquals(5, Episodes.aired("TV", "RELEASING", 12, 6))

    @Test fun releasingNeverExceedsTotal() = assertEquals(12, Episodes.aired("TV", "RELEASING", 12, 20))

    @Test fun releasingWithoutScheduleOrTotalIsEmpty() = assertEquals(0, Episodes.aired("TV", "RELEASING", null, null))

    @Test fun firstEpisodeNotAiredYet() = assertEquals(0, Episodes.aired("TV", "RELEASING", 12, 1))

    @Test fun notYetReleasedHasNone() = assertEquals(0, Episodes.aired("TV", "NOT_YET_RELEASED", 12, null))

    @Test fun moviesAreOne() {
        assertEquals(1, Episodes.aired("MOVIE", "FINISHED", 1, null))
        assertEquals(1, Episodes.aired("MOVIE", "NOT_YET_RELEASED", null, null))
    }

    @Test fun finishedWithUnknownTotalIsOne() = assertEquals(1, Episodes.aired("OVA", "FINISHED", null, null))

    @Test fun hiatusKeepsWhatAired() = assertEquals(7, Episodes.aired("TV", "HIATUS", 24, 8))

    @Test fun neverNegative() = assertEquals(0, Episodes.aired("TV", "RELEASING", null, 0))

    @Test fun sourceIdIsPinned() {
        val bytes = MessageDigest.getInstance("MD5").digest("anime tracker recs/all/1".toByteArray())
        val id = (0..7).map { bytes[it].toLong() and 0xff shl 8 * (7 - it) }.reduce(Long::or) and Long.MAX_VALUE
        assertEquals(id, AnimeTrackerRecsSource.SOURCE_ID)
    }
}
