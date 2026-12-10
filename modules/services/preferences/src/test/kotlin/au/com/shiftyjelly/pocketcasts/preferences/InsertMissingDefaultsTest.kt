package au.com.shiftyjelly.pocketcasts.preferences

import au.com.shiftyjelly.pocketcasts.preferences.Settings.MediaNotificationControls
import org.junit.Assert.assertEquals
import org.junit.Test

class InsertMissingDefaultsTest {

    @Test
    fun `existing users get the bookmark action in slot 4`() {
        val stored = listOf(
            MediaNotificationControls.Star,
            MediaNotificationControls.PlaybackSpeed,
            MediaNotificationControls.Archive,
            MediaNotificationControls.PlayNext,
            MediaNotificationControls.MarkAsPlayed,
        )

        val result = insertMissingDefaults(stored, MediaNotificationControls.All)

        assertEquals(
            listOf(
                MediaNotificationControls.Star,
                MediaNotificationControls.PlaybackSpeed,
                MediaNotificationControls.Archive,
                MediaNotificationControls.Bookmark,
                MediaNotificationControls.PlayNext,
                MediaNotificationControls.MarkAsPlayed,
            ),
            result,
        )
    }

    @Test
    fun `a stored order with every default is unchanged`() {
        val stored = MediaNotificationControls.All.reversed()

        assertEquals(stored, insertMissingDefaults(stored, MediaNotificationControls.All))
    }

    @Test
    fun `a missing default past the end is appended`() {
        assertEquals(listOf("a", "b", "c"), insertMissingDefaults(listOf("a"), listOf("a", "b", "c")))
    }

    @Test
    fun `the stored list reads with the bookmark in slot 4`() {
        val sharedPrefs = FakeSharedPreferences()
        sharedPrefs.edit().putString("key", "default_media_control_archive,default_media_control_star_key,default_media_control_play_next_key").commit()
        val setting = UserSetting.PrefListFromString(
            sharedPrefKey = "key",
            sharedPrefs = sharedPrefs,
            defaultValue = MediaNotificationControls.All,
            fromString = { MediaNotificationControls.itemForId(it) },
            toString = { it.key },
            addMissingDefaultValues = true,
        )

        assertEquals(
            listOf(
                MediaNotificationControls.PlaybackSpeed,
                MediaNotificationControls.Star,
                MediaNotificationControls.MarkAsPlayed,
                MediaNotificationControls.Bookmark,
                MediaNotificationControls.PlayNext,
                MediaNotificationControls.Archive,
            ).toSet(),
            setting.value.toSet(),
        )
        assertEquals(MediaNotificationControls.Bookmark, setting.value[3])
    }
}
