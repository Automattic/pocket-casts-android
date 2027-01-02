package au.com.shiftyjelly.pocketcasts.repositories.playback.auto

import org.junit.Assert.assertEquals
import org.junit.Test
import au.com.shiftyjelly.pocketcasts.images.R as IR

class DefaultArtworkTest {

    @Test
    fun `uses the light missing artwork image`() {
        assertEquals(IR.drawable.defaultartwork, DefaultArtwork.drawableId(isDark = false))
    }

    @Test
    fun `uses the dark missing artwork image`() {
        assertEquals(IR.drawable.defaultartwork_dark, DefaultArtwork.drawableId(isDark = true))
    }
}
