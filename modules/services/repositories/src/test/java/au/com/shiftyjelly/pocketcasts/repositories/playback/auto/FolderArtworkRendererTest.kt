package au.com.shiftyjelly.pocketcasts.repositories.playback.auto

import android.graphics.Color
import android.graphics.RectF
import au.com.shiftyjelly.pocketcasts.models.entity.Folder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Native graphics need SDK 26 or later, and this module would otherwise run at its min SDK.
@Config(manifest = Config.NONE, sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
class FolderArtworkRendererTest {

    @Test
    fun `lays out a 2x2 grid in phone order`() {
        assertEquals(RectF(80f, 80f, 460f, 460f), FolderArtworkRenderer.slotBounds(0))
        assertEquals(RectF(500f, 80f, 880f, 460f), FolderArtworkRenderer.slotBounds(1))
        assertEquals(RectF(80f, 500f, 460f, 880f), FolderArtworkRenderer.slotBounds(2))
        assertEquals(RectF(500f, 500f, 880f, 880f), FolderArtworkRenderer.slotBounds(3))
    }

    @Test
    fun `fills the folder with the light or dark folder colour`() {
        val light = FolderArtworkRenderer.render(colorIndex = 3, isDark = false, artwork = emptyList())
        val dark = FolderArtworkRenderer.render(colorIndex = 3, isDark = true, artwork = emptyList())

        assertColorNear(Folder.Colors.get(3, isDark = false), light.getPixel(480, 0))
        assertColorNear(Folder.Colors.get(3, isDark = true), dark.getPixel(480, 0))
    }

    @Test
    fun `draws covers in their slots and tints empty slots`() {
        val cover = solidBitmap(Color.BLUE)

        val rendered = FolderArtworkRenderer.render(colorIndex = 3, isDark = true, artwork = listOf(cover, null))

        assertEquals(FolderArtworkRenderer.SIZE_PX, rendered.width)
        assertEquals(FolderArtworkRenderer.SIZE_PX, rendered.height)
        assertColorNear(Color.BLUE, rendered.pixelAtCentre(0))
        val background = rendered.getPixel(480, 240)
        val emptySlot = rendered.pixelAtCentre(1)
        assertTrue("empty slot should be darker than the folder", luminance(emptySlot) < luminance(background))
        assertTrue("an empty slot shouldn't be the cover colour", emptySlot != rendered.pixelAtCentre(0))
    }

    @Test
    fun `shades the folder darker towards the bottom`() {
        val rendered = FolderArtworkRenderer.render(colorIndex = 0, isDark = false, artwork = emptyList())

        assertTrue(luminance(rendered.getPixel(480, 940)) < luminance(rendered.getPixel(480, 20)))
    }

    private fun luminance(color: Int) = Color.red(color) * 0.299 + Color.green(color) * 0.587 +
        Color.blue(color) * 0.114
}
