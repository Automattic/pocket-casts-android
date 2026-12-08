package au.com.shiftyjelly.pocketcasts.repositories.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepPlaybackServiceTest {

    @Test
    fun `keeps the service when a single episode is queued`() {
        assertTrue(
            shouldKeepPlaybackServiceForNextEpisode(
                isPlaying = true,
                queuedEpisodeCount = 1,
                autoPlayNextEpisodeOnEmpty = false,
            ),
        )
    }

    @Test
    fun `keeps the service when nothing is queued but Autoplay is on`() {
        assertTrue(
            shouldKeepPlaybackServiceForNextEpisode(
                isPlaying = true,
                queuedEpisodeCount = 0,
                autoPlayNextEpisodeOnEmpty = true,
            ),
        )
    }

    @Test
    fun `stops the service when nothing can play next`() {
        assertFalse(
            shouldKeepPlaybackServiceForNextEpisode(
                isPlaying = true,
                queuedEpisodeCount = 0,
                autoPlayNextEpisodeOnEmpty = false,
            ),
        )
    }

    @Test
    fun `stops the service when not playing`() {
        assertFalse(
            shouldKeepPlaybackServiceForNextEpisode(
                isPlaying = false,
                queuedEpisodeCount = 3,
                autoPlayNextEpisodeOnEmpty = true,
            ),
        )
    }
}
