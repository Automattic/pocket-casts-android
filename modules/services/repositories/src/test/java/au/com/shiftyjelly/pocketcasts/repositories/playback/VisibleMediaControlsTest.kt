package au.com.shiftyjelly.pocketcasts.repositories.playback

import au.com.shiftyjelly.pocketcasts.preferences.Settings.MediaNotificationControls
import au.com.shiftyjelly.pocketcasts.sharedtest.InMemoryFeatureFlagRule
import au.com.shiftyjelly.pocketcasts.utils.featureflag.Feature
import au.com.shiftyjelly.pocketcasts.utils.featureflag.FeatureFlag
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class VisibleMediaControlsTest {

    @get:Rule
    val featureFlagRule = InMemoryFeatureFlagRule()

    private val defaults = MediaNotificationControls.All

    @Test
    fun `plus users see the top 4 actions, with bookmark in slot 4`() {
        FeatureFlag.setEnabled(Feature.MEDIA_ACTION_BOOKMARK, true)

        val result = MediaNotificationControls.visibleItems(defaults, canAddBookmark = true)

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
        FeatureFlag.setEnabled(Feature.MEDIA_ACTION_BOOKMARK, true)

        val result = MediaNotificationControls.visibleItems(defaults, canAddBookmark = false)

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
        FeatureFlag.setEnabled(Feature.MEDIA_ACTION_BOOKMARK, false)

        val result = MediaNotificationControls.visibleItems(defaults, canAddBookmark = true)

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
