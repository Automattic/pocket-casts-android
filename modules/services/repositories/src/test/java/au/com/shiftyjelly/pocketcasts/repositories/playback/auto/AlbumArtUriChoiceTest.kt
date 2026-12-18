package au.com.shiftyjelly.pocketcasts.repositories.playback.auto

import androidx.core.net.toUri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Config(manifest = Config.NONE)
@RunWith(RobolectricTestRunner::class)
class AlbumArtUriChoiceTest {

    private val copyUri = "content://provider/now_playing_artwork/copy.webp".toUri()
    private val originalUri = "content://provider/https://example.com/artwork.jpg".toUri()

    private var originalRequested = false

    private fun original() = originalUri.also { originalRequested = true }

    @Test
    fun `a phone gets the sRGB copy`() {
        val uri = AutoConverter.chooseAlbumArtUri(isPhone = true, nowPlayingArtworkUri = { copyUri }, originalArtworkUri = ::original)

        assertEquals(copyUri, uri)
    }

    @Test
    fun `a phone gets no uri when the copy can't be made`() {
        val uri = AutoConverter.chooseAlbumArtUri(isPhone = true, nowPlayingArtworkUri = { null }, originalArtworkUri = ::original)

        assertNull(uri)
        assertFalse(originalRequested)
    }

    @Test
    fun `other platforms keep the original artwork`() {
        val uri = AutoConverter.chooseAlbumArtUri(isPhone = false, nowPlayingArtworkUri = { copyUri }, originalArtworkUri = ::original)

        assertEquals(originalUri, uri)
    }
}
