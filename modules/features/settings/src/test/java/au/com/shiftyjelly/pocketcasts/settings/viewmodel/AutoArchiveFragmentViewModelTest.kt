package au.com.shiftyjelly.pocketcasts.settings.viewmodel

import au.com.shiftyjelly.pocketcasts.analytics.testing.TestEventSink
import au.com.shiftyjelly.pocketcasts.models.to.AutoArchiveAfterPlaying
import au.com.shiftyjelly.pocketcasts.models.to.AutoArchiveInactive
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.preferences.UserSetting
import com.automattic.eventhorizon.EventHorizon
import com.automattic.eventhorizon.SettingsAutoArchiveInactiveChangedEvent
import com.automattic.eventhorizon.SettingsAutoArchiveIncludeStarredToggledEvent
import com.automattic.eventhorizon.SettingsAutoArchivePlayedChangedEvent
import com.automattic.eventhorizon.SettingsAutoArchiveShownEvent
import java.time.Clock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify

/**
 * Characterization tests for the existing MVVM Auto Archive screen. They record the current behavior,
 * so the MVI implementation (PCDROID-889) can be checked against the same expectations.
 */
class AutoArchiveFragmentViewModelTest {
    private val eventSink = TestEventSink()

    private val starredSetting = mock<UserSetting<Boolean>> { on { value } doReturn true }
    private val afterPlayingSetting = mock<UserSetting<AutoArchiveAfterPlaying>> {
        on { value } doReturn AutoArchiveAfterPlaying.Hours24
    }
    private val inactiveSetting = mock<UserSetting<AutoArchiveInactive>> {
        on { value } doReturn AutoArchiveInactive.Weeks2
    }
    private val settings = mock<Settings> {
        on { autoArchiveIncludesStarred } doReturn starredSetting
        on { autoArchiveAfterPlaying } doReturn afterPlayingSetting
        on { autoArchiveInactive } doReturn inactiveSetting
    }

    private lateinit var viewModel: AutoArchiveFragmentViewModel

    @Before
    fun setUp() {
        viewModel = AutoArchiveFragmentViewModel(
            settings = settings,
            eventHorizon = EventHorizon(eventSink),
        )
    }

    @Test
    fun `initial state is read from settings`() {
        assertEquals(
            AutoArchiveFragmentViewModel.State(
                starredEpisodes = true,
                archiveAfterPlaying = AutoArchiveAfterPlaying.Hours24,
                archiveInactive = AutoArchiveInactive.Weeks2,
            ),
            viewModel.state.value,
        )
    }

    @Test
    fun `creating the view model does not track or write anything`() {
        assertTrue(eventSink.isEmpty())
        verify(starredSetting, times(0)).set(any(), any(), any(), any())
        verify(afterPlayingSetting, times(0)).set(any(), any(), any(), any())
        verify(inactiveSetting, times(0)).set(any(), any(), any(), any())
    }

    @Test
    fun `track screen shown`() {
        viewModel.trackOnViewShownEvent()

        assertEquals(SettingsAutoArchiveShownEvent, eventSink.pollEvent())
        assertTrue(eventSink.isEmpty())
    }

    @Test
    fun `starred change writes setting, tracks event and updates state`() {
        viewModel.onStarredChanged(false)

        verify(starredSetting).set(eq(false), eq(true), any(), any<Clock>())
        assertEquals(SettingsAutoArchiveIncludeStarredToggledEvent(enabled = false), eventSink.pollEvent())
        assertTrue(eventSink.isEmpty())
        assertEquals(false, viewModel.state.value.starredEpisodes)
    }

    @Test
    fun `archive after playing change writes setting, tracks event and updates state`() {
        viewModel.onPlayedEpisodesAfterChanged(AutoArchiveAfterPlaying.Weeks1)

        verify(afterPlayingSetting).set(eq(AutoArchiveAfterPlaying.Weeks1), eq(true), any(), any<Clock>())
        assertEquals(
            SettingsAutoArchivePlayedChangedEvent(value = AutoArchiveAfterPlaying.Weeks1.analyticsValue),
            eventSink.pollEvent(),
        )
        assertTrue(eventSink.isEmpty())
        assertEquals(AutoArchiveAfterPlaying.Weeks1, viewModel.state.value.archiveAfterPlaying)
    }

    @Test
    fun `archive inactive change writes setting, tracks event and updates state`() {
        viewModel.onInactiveChanged(AutoArchiveInactive.Days90)

        verify(inactiveSetting).set(eq(AutoArchiveInactive.Days90), eq(true), any(), any<Clock>())
        assertEquals(
            SettingsAutoArchiveInactiveChangedEvent(value = AutoArchiveInactive.Days90.analyticsValue),
            eventSink.pollEvent(),
        )
        assertTrue(eventSink.isEmpty())
        assertEquals(AutoArchiveInactive.Days90, viewModel.state.value.archiveInactive)
    }

    @Test
    fun `selecting the current value still writes and tracks`() {
        viewModel.onPlayedEpisodesAfterChanged(AutoArchiveAfterPlaying.Hours24)
        viewModel.onInactiveChanged(AutoArchiveInactive.Weeks2)

        verify(afterPlayingSetting).set(eq(AutoArchiveAfterPlaying.Hours24), eq(true), any(), any<Clock>())
        verify(inactiveSetting).set(eq(AutoArchiveInactive.Weeks2), eq(true), any(), any<Clock>())
        assertEquals(
            SettingsAutoArchivePlayedChangedEvent(value = AutoArchiveAfterPlaying.Hours24.analyticsValue),
            eventSink.pollEvent(),
        )
        assertEquals(
            SettingsAutoArchiveInactiveChangedEvent(value = AutoArchiveInactive.Weeks2.analyticsValue),
            eventSink.pollEvent(),
        )
        assertTrue(eventSink.isEmpty())
    }

    @Test
    fun `rapid changes write in order and end on the last value`() {
        viewModel.onPlayedEpisodesAfterChanged(AutoArchiveAfterPlaying.Never)
        viewModel.onPlayedEpisodesAfterChanged(AutoArchiveAfterPlaying.Days2)
        viewModel.onPlayedEpisodesAfterChanged(AutoArchiveAfterPlaying.Never)

        inOrder(afterPlayingSetting) {
            verify(afterPlayingSetting).set(eq(AutoArchiveAfterPlaying.Never), eq(true), any(), any<Clock>())
            verify(afterPlayingSetting).set(eq(AutoArchiveAfterPlaying.Days2), eq(true), any(), any<Clock>())
            verify(afterPlayingSetting).set(eq(AutoArchiveAfterPlaying.Never), eq(true), any(), any<Clock>())
        }
        assertEquals(3, eventSink.size)
        assertEquals(AutoArchiveAfterPlaying.Never, viewModel.state.value.archiveAfterPlaying)
    }

    @Test
    fun `toggling starred repeatedly writes and tracks every time`() {
        viewModel.onStarredChanged(false)
        viewModel.onStarredChanged(true)

        inOrder(starredSetting) {
            verify(starredSetting).set(eq(false), eq(true), any(), any<Clock>())
            verify(starredSetting).set(eq(true), eq(true), any(), any<Clock>())
        }
        assertEquals(SettingsAutoArchiveIncludeStarredToggledEvent(enabled = false), eventSink.pollEvent())
        assertEquals(SettingsAutoArchiveIncludeStarredToggledEvent(enabled = true), eventSink.pollEvent())
        assertEquals(true, viewModel.state.value.starredEpisodes)
    }
}
