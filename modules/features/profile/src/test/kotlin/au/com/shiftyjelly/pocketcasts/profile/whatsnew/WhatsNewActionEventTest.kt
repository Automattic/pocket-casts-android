package au.com.shiftyjelly.pocketcasts.profile.whatsnew

import au.com.shiftyjelly.pocketcasts.servers.whatsnew.WhatsNewAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WhatsNewActionEventTest {
    @Test
    fun `every supported catalog event maps to its action`() {
        val keys = listOf("open_podcasts", "open_discover", "open_up_next", "open_playlists", "open_profile", "open_settings", "open_upsell", "create_playlist", "open_link", "open_networks", "open_files", "open_playback")

        assertEquals(WhatsNewActionEvent.entries, keys.map(WhatsNewActionEvent::fromKey))
    }

    @Test
    fun `every tracked action reports its catalog key`() {
        WhatsNewActionEvent.entries.forEach { event ->
            event.analyticsValue?.let { value -> assertEquals(event.key, value.toString()) }
        }
    }

    @Test
    fun `the files action has no analytics value`() {
        assertNull(WhatsNewActionEvent.OpenFiles.analyticsValue)
    }

    @Test
    fun `the playback action has no analytics value`() {
        assertNull(WhatsNewActionEvent.OpenPlayback.analyticsValue)
    }

    @Test
    fun `the link action matches the catalog's link type`() {
        assertEquals(WhatsNewAction.OPEN_LINK, WhatsNewActionEvent.OpenLink.key)
    }

    @Test
    fun `an unknown event is not supported`() {
        assertNull(WhatsNewActionEvent.fromKey("open_time_machine"))
    }
}
