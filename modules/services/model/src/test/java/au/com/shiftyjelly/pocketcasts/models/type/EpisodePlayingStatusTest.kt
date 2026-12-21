package au.com.shiftyjelly.pocketcasts.models.type

import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertNull
import org.junit.Test

class EpisodePlayingStatusTest {

    @Test
    fun `to-from int round trip`() {
        EpisodePlayingStatus.values().forEach {
            assertEquals(it, EpisodePlayingStatus.fromInt(it.toInt()))
        }
    }

    @Test
    fun `fromIntOrNull returns null for unknown values`() {
        listOf(0, 4, -1).forEach {
            assertNull(EpisodePlayingStatus.fromIntOrNull(it))
        }
    }

    @Test
    fun `fromInt still falls back to not played for unknown values`() {
        assertEquals(EpisodePlayingStatus.NOT_PLAYED, EpisodePlayingStatus.fromInt(0))
    }
}
