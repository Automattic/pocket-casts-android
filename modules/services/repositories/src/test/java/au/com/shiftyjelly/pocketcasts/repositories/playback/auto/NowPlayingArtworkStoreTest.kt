package au.com.shiftyjelly.pocketcasts.repositories.playback.auto

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ColorSpace
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
class NowPlayingArtworkStoreTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val directory: File by lazy { File(temporaryFolder.root, "now_playing_artwork") }
    private val store by lazy { NowPlayingArtworkStore(directory) }

    private var loads = 0

    private fun loadRed(): Bitmap {
        loads++
        return solidBitmap(Color.RED)
    }

    @Test
    fun `writes the artwork and reuses it for the same source`() {
        val first = store.artworkFile("https://example.com/a.jpg", ::loadRed)
        val second = store.artworkFile("https://example.com/a.jpg", ::loadRed)

        assertNotNull(first)
        assertEquals(first, second)
        assertEquals(1, loads)
        assertColorNear(Color.RED, BitmapFactory.decodeFile(first!!.path).getPixel(16, 16))
    }

    @Test
    fun `keeps only the current artwork when the source changes`() {
        val first = store.artworkFile("https://example.com/a.jpg", ::loadRed)
        val second = store.artworkFile("https://example.com/b.jpg") { solidBitmap(Color.BLUE) }

        assertFalse(first!!.exists())
        assertEquals(listOf(second), directory.listFiles()?.toList())
        assertColorNear(Color.BLUE, BitmapFactory.decodeFile(second!!.path).getPixel(16, 16))
    }

    @Test
    fun `never holds more than one file`() {
        repeat(5) { index -> store.artworkFile("https://example.com/$index.jpg", ::loadRed) }

        assertEquals(1, directory.listFiles()?.size)
    }

    @Test
    fun `removes files left behind by an interrupted write`() {
        directory.mkdirs()
        val leftover = File(directory, "_render_123.$artworkFileExtension").apply { writeBytes(byteArrayOf(1)) }

        val artwork = store.artworkFile("https://example.com/a.jpg", ::loadRed)

        assertFalse(leftover.exists())
        assertEquals(listOf(artwork), directory.listFiles()?.toList())
    }

    @Test
    fun `writes nothing when the artwork can't be loaded`() {
        val artwork = store.artworkFile("https://example.com/a.jpg") { null }

        assertNull(artwork)
        assertTrue(directory.listFiles().isNullOrEmpty())
    }

    @Test
    fun `tries again after a failed load`() {
        store.artworkFile("https://example.com/a.jpg") { null }
        val artwork = store.artworkFile("https://example.com/a.jpg", ::loadRed)

        assertNotNull(artwork)
        assertEquals(1, loads)
    }

    @Test
    fun `clear removes the artwork`() {
        val artwork = store.artworkFile("https://example.com/a.jpg", ::loadRed)

        store.clear()

        assertFalse(artwork!!.exists())
        assertTrue(directory.listFiles().isNullOrEmpty())
    }

    @Test
    fun `stores artwork in sRGB`() {
        val displayP3 = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888, false, ColorSpace.get(ColorSpace.Named.DISPLAY_P3))
            .apply { eraseColor(Color.GREEN) }

        val artwork = store.artworkFile("https://example.com/a.jpg") { displayP3 }

        val decoded = BitmapFactory.decodeFile(artwork!!.path)
        assertEquals(ColorSpace.get(ColorSpace.Named.SRGB), decoded.colorSpace)
    }

    @Test
    fun `doesn't recycle the loaded bitmap`() {
        val bitmap = solidBitmap(Color.RED)

        store.artworkFile("https://example.com/a.jpg") { bitmap }

        assertFalse(bitmap.isRecycled)
    }
}
