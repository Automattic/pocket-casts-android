package au.com.shiftyjelly.pocketcasts.compose

import androidx.compose.ui.graphics.toArgb
import au.com.shiftyjelly.pocketcasts.models.entity.Folder
import org.junit.Assert.assertEquals
import org.junit.Test

class FolderColorsMatchThemeTest {

    @Test
    fun `light folder colours match the light theme palette`() {
        ThemeLightColors.folderColors.forEach { (id, color) ->
            assertEquals("Folder colour $id", color.toArgb(), Folder.Colors.get(id, isDark = false))
        }
    }

    @Test
    fun `dark folder colours match the dark theme palette`() {
        ThemeDarkColors.folderColors.forEach { (id, color) ->
            assertEquals("Folder colour $id", color.toArgb(), Folder.Colors.get(id, isDark = true))
        }
    }
}
