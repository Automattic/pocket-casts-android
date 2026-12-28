package au.com.shiftyjelly.pocketcasts.repositories.playback.auto

import android.content.Context
import android.graphics.BitmapFactory
import android.os.ParcelFileDescriptor
import androidx.core.net.toUri
import au.com.shiftyjelly.pocketcasts.models.entity.Folder
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@Config(manifest = Config.NONE)
@RunWith(RobolectricTestRunner::class)
class AlbumArtContentProviderTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val provider = Robolectric.buildContentProvider(AlbumArtContentProvider::class.java).create().get()

    @Test
    fun `serves artwork file stored inside the cache dir`() {
        val bytes = byteArrayOf(1, 2, 3, 4)
        val artwork = File(context.cacheDir, "artwork.jpg").apply { writeBytes(bytes) }
        val uri = artwork.absolutePath.toUri().asAlbumArtContentUri(context)

        val descriptor = provider.openFile(uri, "r")

        assertNotNull(descriptor)
        descriptor?.use {
            ParcelFileDescriptor.AutoCloseInputStream(it).use { input ->
                assertArrayEquals(bytes, input.readBytes())
            }
        }
    }

    @Test
    fun `serves artwork file stored inside the files dir`() {
        val artwork = File(context.filesDir, "artwork.jpg").apply { writeBytes(byteArrayOf(9)) }
        val uri = artwork.absolutePath.toUri().asAlbumArtContentUri(context)

        assertNotNull(provider.openFile(uri, "r"))
    }

    @Test
    fun `refuses files outside the app's private storage`() {
        // A sibling of the cache/files dirs, e.g. where databases and shared_prefs live.
        val secret = File(context.filesDir.parentFile, "secret.txt").apply { writeBytes(byteArrayOf(0)) }
        val uri = secret.absolutePath.toUri().asAlbumArtContentUri(context)

        assertNull(provider.openFile(uri, "r"))
    }

    @Test
    fun `refuses path traversal that escapes the cache dir`() {
        // Target really exists, so a null result proves the containment check rejected it
        // rather than the file simply being missing.
        val secret = File(context.cacheDir.parentFile, "secret.db").apply { writeBytes(byteArrayOf(0)) }
        val traversalPath = "${context.cacheDir.absolutePath}/../${secret.name}"
        val uri = traversalPath.toUri().asAlbumArtContentUri(context)

        assertNull(provider.openFile(uri, "r"))
    }

    @Test
    fun `refuses a missing file inside the cache dir`() {
        val missing = File(context.cacheDir, "does-not-exist.jpg")
        val uri = missing.absolutePath.toUri().asAlbumArtContentUri(context)

        assertNull(provider.openFile(uri, "r"))
    }

    @Test
    @Config(sdk = [35])
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `serves rendered folder artwork`() {
        val request = FolderArtworkRequest.create("folder-uuid", colorIndex = 10, isDark = false, podcastUuids = emptyList())

        val descriptor = provider.openFile(request.toContentUri(context), "r")

        assertNotNull(descriptor)
        descriptor?.use {
            ParcelFileDescriptor.AutoCloseInputStream(it).use { input ->
                val bitmap = BitmapFactory.decodeStream(input)
                assertEquals(FolderArtworkRenderer.SIZE_PX, bitmap.width)
                assertColorNear(Folder.Colors.get(10, isDark = false), bitmap.getPixel(480, 0))
            }
        }
    }

    @Test
    fun `refuses a malformed folder artwork request`() {
        val uri = "pocketcasts-folder-artwork://..%2F..?color=0&podcasts=".toUri().asAlbumArtContentUri(context)

        assertNull(provider.openFile(uri, "r"))
    }
}
