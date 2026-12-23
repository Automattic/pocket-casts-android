package au.com.shiftyjelly.pocketcasts.settings.viewmodel

import au.com.shiftyjelly.pocketcasts.models.entity.Podcast
import au.com.shiftyjelly.pocketcasts.preferences.model.AutoAddUpNextLimitBehaviour
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoAddSettingsStateTest {

    private val addToTopPodcast = Podcast(uuid = "top", autoAddToUpNext = Podcast.AutoAddUpNext.PLAY_NEXT)
    private val addToBottomPodcast = Podcast(uuid = "bottom", autoAddToUpNext = Podcast.AutoAddUpNext.PLAY_LAST)

    @Test
    fun `no notice when Up Next is below the limit`() {
        val state = state(upNextCount = 9, behaviour = AutoAddUpNextLimitBehaviour.STOP_ADDING)

        assertNull(state.limitNotice)
    }

    @Test
    fun `stop adding notice when Up Next is at the limit`() {
        val state = state(upNextCount = 10, behaviour = AutoAddUpNextLimitBehaviour.STOP_ADDING)

        assertEquals(AutoAddLimitNotice.STOP_ADDING, state.limitNotice)
    }

    @Test
    fun `stop adding notice when Up Next is above the limit`() {
        val state = state(upNextCount = 12, behaviour = AutoAddUpNextLimitBehaviour.STOP_ADDING)

        assertEquals(AutoAddLimitNotice.STOP_ADDING, state.limitNotice)
    }

    @Test
    fun `no notice when no podcasts are set to auto add`() {
        val state = state(upNextCount = 12, behaviour = AutoAddUpNextLimitBehaviour.STOP_ADDING, podcasts = emptyList())

        assertNull(state.limitNotice)
    }

    @Test
    fun `bottom skipped notice when only adding to top and a podcast adds to the bottom`() {
        val state = state(upNextCount = 10, behaviour = AutoAddUpNextLimitBehaviour.ONLY_ADD_TO_TOP)

        assertEquals(AutoAddLimitNotice.BOTTOM_SKIPPED, state.limitNotice)
    }

    @Test
    fun `no notice when only adding to top and every podcast adds to the top`() {
        val state = state(
            upNextCount = 10,
            behaviour = AutoAddUpNextLimitBehaviour.ONLY_ADD_TO_TOP,
            podcasts = listOf(addToTopPodcast),
        )

        assertNull(state.limitNotice)
    }

    private fun state(
        upNextCount: Int,
        behaviour: AutoAddUpNextLimitBehaviour,
        podcasts: List<Podcast> = listOf(addToTopPodcast, addToBottomPodcast),
    ) = AutoAddSettingsState(
        autoAddPodcasts = podcasts,
        limit = 10,
        behaviour = behaviour,
        upNextCount = upNextCount,
    )
}
