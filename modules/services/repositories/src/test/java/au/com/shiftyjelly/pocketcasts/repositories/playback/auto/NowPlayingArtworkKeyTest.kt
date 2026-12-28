package au.com.shiftyjelly.pocketcasts.repositories.playback.auto

import androidx.core.net.toUri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Config(manifest = Config.NONE)
@RunWith(RobolectricTestRunner::class)
class NowPlayingArtworkKeyTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `a remote artwork key is its url`() {
        val url = "https://example.com/artwork.jpg"

        assertEquals(url, AutoConverter.nowPlayingArtworkKey(url.toUri()))
    }

    @Test
    fun `a local artwork key changes when the file is rewritten`() {
        val file = temporaryFolder.newFile("episode-podcast_embedded_artwork.jpg").apply { writeBytes(byteArrayOf(1)) }
        val before = AutoConverter.nowPlayingArtworkKey(file.path.toUri())

        file.writeBytes(byteArrayOf(1, 2))
        file.setLastModified(file.lastModified() + 1_000)

        assertNotEquals(before, AutoConverter.nowPlayingArtworkKey(file.path.toUri()))
    }
}
