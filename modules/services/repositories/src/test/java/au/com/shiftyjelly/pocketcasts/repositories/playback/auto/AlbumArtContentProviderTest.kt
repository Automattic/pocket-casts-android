package au.com.shiftyjelly.pocketcasts.repositories.playback.auto

import android.content.Context
import android.graphics.BitmapFactory
import android.os.ParcelFileDescriptor
import androidx.core.net.toUri
import au.com.shiftyjelly.pocketcasts.models.entity.Folder
import au.com.shiftyjelly.pocketcasts.repositories.file.FileStorage
import au.com.shiftyjelly.pocketcasts.repositories.playback.EpisodeFileMetadata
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
    fun `serves embedded episode artwork from the cache dir`() {
        val bytes = byteArrayOf(1, 2, 3, 4)
        val artwork = EpisodeFileMetadata.artworkCacheFile(context, "episode-uuid").apply { writeBytes(bytes) }

        val descriptor = provider.openFile(artwork.toContentUri(), "r")

        assertNotNull(descriptor)
        descriptor?.use {
            ParcelFileDescriptor.AutoCloseInputStream(it).use { input ->
                assertArrayEquals(bytes, input.readBytes())
            }
        }
    }

    @Test
    fun `serves now playing artwork`() {
        val directory = File(context.cacheDir, NowPlayingArtworkStore.DIRECTORY).apply { mkdirs() }
        val artwork = File(directory, "abc123.png").apply { writeBytes(byteArrayOf(9)) }

        assertNotNull(provider.openFile(artwork.toContentUri(), "r"))
    }

    @Test
    fun `serves user file artwork`() {
        val roots = listOfNotNull(context.filesDir, context.getExternalFilesDir(null))
        roots.forEach { root ->
            val cloudDir = File(root, "${FileStorage.DIR_POCKET_CASTS}/${FileStorage.DIR_CLOUD_FILES}").apply { mkdirs() }
            val artwork = File(cloudDir, "file-uuid${FileStorage.CLOUD_FILE_IMAGE_SUFFIX}").apply { writeBytes(byteArrayOf(9)) }

            assertNotNull(provider.openFile(artwork.toContentUri(), "r"))
        }
    }

    @Test
    fun `refuses private files that are not artwork`() {
        val leakTargets = listOf(
            File(context.filesDir, "logs/debug.log"),
            File(context.filesDir, "email/debug.txt"),
            File(context.filesDir, "email/podcasts_opml.xml"),
            File(context.filesDir, "email/PocketCastsDatabaseExport.zip"),
            File(context.filesDir, "PocketCasts/podcasts/episode-uuid.mp3"),
            File(context.filesDir, "PocketCasts/cloud_files/file-uuid.mp3"),
            File(context.getExternalFilesDir(null), "PocketCasts/podcasts/episode-uuid.mp3"),
            File(context.cacheDir, "artwork.jpg"),
            File(context.cacheDir, "downloadTmp/episode-uuid.mp3"),
            File(context.filesDir, "now_playing_artwork/abc123.png"),
            File(context.filesDir, "episode-uuid-podcast_embedded_artwork.jpg"),
            File(context.cacheDir, "logs/x-podcast_embedded_artwork.jpg"),
            File(context.filesDir, "cloud_files/file-uuid_imagefile"),
        )
        leakTargets.forEach { file ->
            file.parentFile?.mkdirs()
            file.writeBytes(byteArrayOf(0))

            assertNull("Served $file", provider.openFile(file.toContentUri(), "r"))
        }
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
    fun `refuses traversal from an allowed artwork directory`() {
        val secret = File(context.filesDir, "logs/debug.log").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(0))
        }
        val traversalPath = "${context.cacheDir.absolutePath}/${NowPlayingArtworkStore.DIRECTORY}/../../files/logs/debug.log"
        assertEquals(secret.canonicalPath, File(traversalPath).canonicalPath)

        assertNull(provider.openFile(traversalPath.toUri().asAlbumArtContentUri(context), "r"))
    }

    @Test
    fun `refuses a missing artwork file`() {
        val missing = EpisodeFileMetadata.artworkCacheFile(context, "missing")

        assertNull(provider.openFile(missing.toContentUri(), "r"))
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

    private fun File.toContentUri() = absolutePath.toUri().asAlbumArtContentUri(context)
}
