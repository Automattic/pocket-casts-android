package au.com.shiftyjelly.pocketcasts.repositories.playback

import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoTimeoutException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Config(manifest = Config.NONE)
@RunWith(RobolectricTestRunner::class)
class PlayerReleaseTimeoutTest {

    @Test
    fun `release timeout is detected`() {
        assertTrue(timeoutError(ExoTimeoutException.TIMEOUT_OPERATION_RELEASE).isReleaseTimeout())
    }

    @Test
    fun `other timeouts are not release timeouts`() {
        assertFalse(timeoutError(ExoTimeoutException.TIMEOUT_OPERATION_SET_FOREGROUND_MODE).isReleaseTimeout())
    }

    @Test
    fun `non timeout errors are not release timeouts`() {
        val error = PlaybackException("Boom", IllegalStateException(), PlaybackException.ERROR_CODE_UNSPECIFIED)
        assertFalse(error.isReleaseTimeout())
    }

    private fun timeoutError(operation: Int) = ExoPlaybackException.createForUnexpected(
        ExoTimeoutException(operation),
        PlaybackException.ERROR_CODE_TIMEOUT,
    )
}
