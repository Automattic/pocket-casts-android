package au.com.shiftyjelly.pocketcasts.preferences

import au.com.shiftyjelly.pocketcasts.preferences.Settings.MediaNotificationControls
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaNotificationControlsTest {

    private val defaults = MediaNotificationControls.All

    @Test
    fun `plus users see the top 4 actions, with bookmark in slot 4`() {
        val result = MediaNotificationControls.visibleItems(defaults, isBookmarkEnabled = true, canAddBookmark = true)

        assertEquals(
            listOf(
                MediaNotificationControls.PlaybackSpeed,
                MediaNotificationControls.Star,
                MediaNotificationControls.MarkAsPlayed,
                MediaNotificationControls.Bookmark,
            ),
            result,
        )
    }

    @Test
    fun `free users don't see bookmark, and the next action takes its slot`() {
        val result = MediaNotificationControls.visibleItems(defaults, isBookmarkEnabled = true, canAddBookmark = false)

        assertEquals(
            listOf(
                MediaNotificationControls.PlaybackSpeed,
                MediaNotificationControls.Star,
                MediaNotificationControls.MarkAsPlayed,
                MediaNotificationControls.PlayNext,
            ),
            result,
        )
    }

    @Test
    fun `with the flag off, the top 3 show without bookmark`() {
        val result = MediaNotificationControls.visibleItems(defaults, isBookmarkEnabled = false, canAddBookmark = true)

        assertEquals(
            listOf(
                MediaNotificationControls.PlaybackSpeed,
                MediaNotificationControls.Star,
                MediaNotificationControls.MarkAsPlayed,
            ),
            result,
        )
    }
}
