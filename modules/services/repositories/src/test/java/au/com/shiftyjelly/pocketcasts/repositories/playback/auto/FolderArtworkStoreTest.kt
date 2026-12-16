package au.com.shiftyjelly.pocketcasts.repositories.playback.auto

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.ParcelFileDescriptor
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Native graphics need SDK 26 or later, and this module would otherwise run at its min SDK.
@Config(manifest = Config.NONE, sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
class FolderArtworkStoreTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val directory: File by lazy { File(temporaryFolder.root, "folder_artwork") }
    private val loadedUuids = mutableListOf<String>()
    private val failingUuids = mutableSetOf<String>()

    private var missingCoverLoads = 0

    private val store by lazy {
        FolderArtworkStore(
            directory = directory,
            loadCover = { podcastUuid ->
                loadedUuids += podcastUuid
                if (podcastUuid in failingUuids) null else solidBitmap(Color.RED)
            },
            loadMissingCover = {
                missingCoverLoads++
                solidBitmap(Color.GREEN)
            },
        )
    }

    private val request = FolderArtworkRequest.create(
        folderUuid = "folder-1",
        colorIndex = 4,
        isDark = true,
        podcastUuids = listOf("podcast-1", "podcast-2"),
    )

    @Test
    fun `caches a complete render`() {
        store.openArtwork(request).close()
        val bitmap = store.openArtwork(request).decode()

        assertNotNull(bitmap)
        assertEquals(listOf("podcast-1", "podcast-2"), loadedUuids)
        assertEquals(listOf(request.cacheFileName), directory.list()?.toList())
    }

    @Test
    fun `does not cache a render with a missing cover`() {
        failingUuids += "podcast-2"

        val bitmap = store.openArtwork(request).decode()

        assertNotNull(bitmap)
        assertEquals(emptyList<String>(), directory.list()?.toList())
    }

    @Test
    fun `draws the missing artwork image for a cover that fails to load`() {
        failingUuids += "podcast-2"

        val bitmap = store.openArtwork(request).decode()

        assertColorNear(Color.RED, bitmap.pixelAtCentre(slot = 0))
        assertColorNear(Color.GREEN, bitmap.pixelAtCentre(slot = 1))
        assertEquals(1, missingCoverLoads)
    }

    @Test
    fun `does not load the missing artwork image when every cover loads`() {
        store.openArtwork(request).close()

        assertEquals(0, missingCoverLoads)
    }

    @Test
    fun `renders again once a missing cover loads`() {
        failingUuids += "podcast-2"
        store.openArtwork(request).close()
        failingUuids.clear()

        store.openArtwork(request).close()

        assertTrue(File(directory, request.cacheFileName).exists())
        assertEquals(4, loadedUuids.size)
    }

    @Test
    fun `renders an empty folder without loading covers`() {
        val emptyFolder = request.copy(podcastUuids = emptyList())

        store.openArtwork(emptyFolder).close()

        assertTrue(File(directory, emptyFolder.cacheFileName).exists())
        assertTrue(loadedUuids.isEmpty())
    }

    @Test
    fun `deletes the folder's old render when it changes`() {
        val otherFolder = FolderArtworkRequest.create("folder-2", colorIndex = 1, isDark = true, podcastUuids = emptyList())
        val changedRequest = request.copy(colorIndex = 5)
        store.openArtwork(request).close()
        store.openArtwork(otherFolder).close()

        store.openArtwork(changedRequest).close()

        assertFalse(File(directory, request.cacheFileName).exists())
        assertTrue(File(directory, changedRequest.cacheFileName).exists())
        assertTrue(File(directory, otherFolder.cacheFileName).exists())
    }

    @Test
    fun `serves a render that another request deletes as stale before it is read`() {
        val descriptor = store.openArtwork(request)
        store.openArtwork(request.copy(colorIndex = 5)).close()

        assertFalse(File(directory, request.cacheFileName).exists())
        assertNotNull(descriptor.decode())
    }

    private fun ParcelFileDescriptor.decode(): Bitmap {
        return ParcelFileDescriptor.AutoCloseInputStream(this).use(BitmapFactory::decodeStream)
    }
}
