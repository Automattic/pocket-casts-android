package au.com.shiftyjelly.pocketcasts.repositories.playback

import au.com.shiftyjelly.pocketcasts.preferences.Settings.MediaNotificationControls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarBookmarkActionTest {

    private val nameOf: (MediaNotificationControls) -> String? = { it.key }

    @Test
    fun `bookmark goes right after speed`() {
        val controls = listOf(
            MediaNotificationControls.Star,
            MediaNotificationControls.PlaybackSpeed,
            MediaNotificationControls.Archive,
        )

        val buttons = buildActionsWithBookmark(controls, BOOKMARK, nameOf)

        assertEquals(listOf(STAR, SPEED, BOOKMARK, ARCHIVE), buttons)
    }

    @Test
    fun `bookmark goes last when speed is not visible`() {
        val controls = listOf(MediaNotificationControls.Star, MediaNotificationControls.Archive)

        val buttons = buildActionsWithBookmark(controls, BOOKMARK, nameOf)

        assertEquals(listOf(STAR, ARCHIVE, BOOKMARK), buttons)
    }

    @Test
    fun `bookmark goes last when speed button is unavailable`() {
        val controls = listOf(MediaNotificationControls.PlaybackSpeed, MediaNotificationControls.Star)

        val buttons = buildActionsWithBookmark(controls, BOOKMARK) { control ->
            control.key.takeIf { control != MediaNotificationControls.PlaybackSpeed }
        }

        assertEquals(listOf(STAR, BOOKMARK), buttons)
    }

    @Test
    fun `no bookmark keeps the existing actions`() {
        val controls = listOf(MediaNotificationControls.PlaybackSpeed, MediaNotificationControls.Star)

        val buttons = buildActionsWithBookmark(controls, bookmarkButton = null, buildButton = nameOf)

        assertEquals(listOf(SPEED, STAR), buttons)
    }

    @Test
    fun `bookmark does not push out user actions`() {
        val controls = MediaNotificationControls.All.take(MediaNotificationControls.MAX_VISIBLE_OPTIONS)

        val buttons = buildActionsWithBookmark(controls, BOOKMARK, nameOf)

        assertEquals(controls.size + 1, buttons.size)
        assertTrue(controls.all { it.key in buttons })
    }

    @Test
    fun `shown only when every condition holds`() {
        assertTrue(visible())
        assertFalse(visible(isFeatureEnabled = false))
        assertFalse(visible(isCarConnected = false))
        assertFalse(visible(canAddBookmark = false))
        assertFalse(visible(hasEpisode = false))
        assertFalse(visible(customActionsVisible = false))
    }

    private fun visible(
        isFeatureEnabled: Boolean = true,
        isCarConnected: Boolean = true,
        canAddBookmark: Boolean = true,
        hasEpisode: Boolean = true,
        customActionsVisible: Boolean = true,
    ) = shouldShowCarBookmarkAction(isFeatureEnabled, isCarConnected, canAddBookmark, hasEpisode, customActionsVisible)

    private companion object {
        init {
            // Initialise the sealed class before its objects to avoid a null in its companion.
            MediaNotificationControls.All
        }

        const val BOOKMARK = "bookmark"
        val STAR = MediaNotificationControls.Star.key
        val SPEED = MediaNotificationControls.PlaybackSpeed.key
        val ARCHIVE = MediaNotificationControls.Archive.key
    }
}
