package au.com.shiftyjelly.pocketcasts.repositories.playback.auto

import android.content.Context
import android.graphics.Color
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.asImage
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import java.io.File
import java.io.IOException
import java.util.Date
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Native graphics need SDK 26 or later, and this module would otherwise run at its min SDK.
@Config(manifest = Config.NONE, sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
@OptIn(DelicateCoilApi::class)
class NowPlayingArtworkUriTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val context: Context = RuntimeEnvironment.getApplication()
    private val directory: File by lazy { File(temporaryFolder.root, "now_playing_artwork") }

    @Before
    fun setUp() {
        // A real failed load carries the request's error drawable, so a null image here wouldn't catch it being stored.
        val failingInterceptor = Interceptor { chain ->
            ErrorResult(solidBitmap(Color.RED).asImage(), chain.request, IOException("No network"))
        }
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).components { add(failingInterceptor) }.build())
    }

    @After
    fun tearDown() {
        SingletonImageLoader.reset()
    }

    @Test
    fun `a failed load gives no uri and doesn't store the error drawable`() {
        val episode = PodcastEpisode(uuid = "episode-uuid", publishedDate = Date(), imageUrl = "https://example.com/artwork.jpg")

        val uri = AutoConverter.getNowPlayingArtworkUri(
            podcast = null,
            episode = episode,
            context = context,
            useEpisodeArtwork = true,
            store = NowPlayingArtworkStore(directory),
        )

        assertNull(uri)
        assertTrue(directory.listFiles().isNullOrEmpty())
    }
}
