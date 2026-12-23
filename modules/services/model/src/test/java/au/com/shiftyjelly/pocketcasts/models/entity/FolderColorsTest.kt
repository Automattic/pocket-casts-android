package au.com.shiftyjelly.pocketcasts.models.entity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class FolderColorsTest {

    @Test
    fun `has a distinct colour for every folder colour in each palette`() {
        listOf(false, true).forEach { isDark ->
            val colors = (0 until 12).map { index -> Folder.Colors.get(index, isDark) }

            assertEquals(12, colors.toSet().size)
        }
    }

    @Test
    fun `light and dark palettes differ`() {
        assertNotEquals(Folder.Colors.get(0, isDark = false), Folder.Colors.get(0, isDark = true))
    }

    @Test
    fun `falls back to the first colour for an unknown index`() {
        assertEquals(Folder.Colors.get(0, isDark = false), Folder.Colors.get(42, isDark = false))
        assertEquals(Folder.Colors.get(0, isDark = true), Folder.Colors.get(-1, isDark = true))
    }
}
