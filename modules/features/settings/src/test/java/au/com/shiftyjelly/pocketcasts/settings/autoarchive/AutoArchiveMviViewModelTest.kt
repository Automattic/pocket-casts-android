package au.com.shiftyjelly.pocketcasts.settings.autoarchive

import app.cash.turbine.test
import au.com.shiftyjelly.pocketcasts.analytics.testing.TestEventSink
import au.com.shiftyjelly.pocketcasts.models.to.AutoArchiveAfterPlaying
import au.com.shiftyjelly.pocketcasts.models.to.AutoArchiveInactive
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.preferences.UserSetting
import au.com.shiftyjelly.pocketcasts.sharedtest.MainCoroutineRule
import com.automattic.eventhorizon.EventHorizon
import com.automattic.eventhorizon.SettingsAutoArchiveInactiveChangedEvent
import com.automattic.eventhorizon.SettingsAutoArchiveIncludeStarredToggledEvent
import com.automattic.eventhorizon.SettingsAutoArchivePlayedChangedEvent
import com.automattic.eventhorizon.SettingsAutoArchiveShownEvent
import java.time.Clock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import au.com.shiftyjelly.pocketcasts.localization.R as LR

/**
 * Mirrors [au.com.shiftyjelly.pocketcasts.settings.viewmodel.AutoArchiveFragmentViewModelTest], so both
 * implementations are held to the same settings and analytics behavior.
 */
class AutoArchiveMviViewModelTest {
    @get:Rule
    val coroutineRule = MainCoroutineRule()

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

    // Created lazily, after the rule has replaced the main dispatcher that viewModelScope uses.
    private val viewModel by lazy {
        AutoArchiveMviViewModel(
            settings = settings,
            eventHorizon = EventHorizon(eventSink),
        )
    }

    @Test
    fun `initial state is read from settings`() {
        assertEquals(
            AutoArchiveUiState(
                archiveAfterPlayingLabel = AutoArchiveAfterPlaying.Hours24.stringRes,
                archiveInactiveLabel = AutoArchiveInactive.Weeks2.stringRes,
                starredEpisodes = true,
                starredSummary = LR.string.settings_auto_archive_starred_summary,
                dialog = null,
            ),
            viewModel.uiState.value,
        )
    }

    @Test
    fun `creating the view model does not track or write anything`() {
        viewModel.uiState

        assertTrue(eventSink.isEmpty())
        verify(starredSetting, times(0)).set(any(), any(), any(), any())
        verify(afterPlayingSetting, times(0)).set(any(), any(), any(), any())
        verify(inactiveSetting, times(0)).set(any(), any(), any(), any())
    }

    @Test
    fun `screen shown tracks once per action`() {
        viewModel.onUiAction(AutoArchiveUiAction.ScreenShown)

        assertEquals(SettingsAutoArchiveShownEvent, eventSink.pollEvent())
        assertTrue(eventSink.isEmpty())
    }

    @Test
    fun `starred change writes setting, tracks event and updates state`() {
        viewModel.onUiAction(AutoArchiveUiAction.StarredChanged(enabled = false))

        verify(starredSetting).set(eq(false), eq(true), any(), any<Clock>())
        assertEquals(SettingsAutoArchiveIncludeStarredToggledEvent(enabled = false), eventSink.pollEvent())
        assertTrue(eventSink.isEmpty())
        assertEquals(false, viewModel.uiState.value.starredEpisodes)
    }

    @Test
    fun `archive after playing change writes setting, tracks event, updates state and closes dialog`() {
        viewModel.onUiAction(AutoArchiveUiAction.ArchiveAfterPlayingClicked)
        viewModel.onUiAction(AutoArchiveUiAction.ArchiveAfterPlayingSelected(AutoArchiveAfterPlaying.Weeks1))

        verify(afterPlayingSetting).set(eq(AutoArchiveAfterPlaying.Weeks1), eq(true), any(), any<Clock>())
        assertEquals(
            SettingsAutoArchivePlayedChangedEvent(value = AutoArchiveAfterPlaying.Weeks1.analyticsValue),
            eventSink.pollEvent(),
        )
        assertTrue(eventSink.isEmpty())
        assertEquals(AutoArchiveAfterPlaying.Weeks1.stringRes, viewModel.uiState.value.archiveAfterPlayingLabel)
        assertEquals(null, viewModel.uiState.value.dialog)
    }

    @Test
    fun `archive inactive change writes setting, tracks event, updates state and closes dialog`() {
        viewModel.onUiAction(AutoArchiveUiAction.ArchiveInactiveClicked)
        viewModel.onUiAction(AutoArchiveUiAction.ArchiveInactiveSelected(AutoArchiveInactive.Days90))

        verify(inactiveSetting).set(eq(AutoArchiveInactive.Days90), eq(true), any(), any<Clock>())
        assertEquals(
            SettingsAutoArchiveInactiveChangedEvent(value = AutoArchiveInactive.Days90.analyticsValue),
            eventSink.pollEvent(),
        )
        assertTrue(eventSink.isEmpty())
        assertEquals(AutoArchiveInactive.Days90.stringRes, viewModel.uiState.value.archiveInactiveLabel)
        assertEquals(null, viewModel.uiState.value.dialog)
    }

    @Test
    fun `selecting the current value still writes and tracks`() {
        viewModel.onUiAction(AutoArchiveUiAction.ArchiveAfterPlayingSelected(AutoArchiveAfterPlaying.Hours24))
        viewModel.onUiAction(AutoArchiveUiAction.ArchiveInactiveSelected(AutoArchiveInactive.Weeks2))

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
        viewModel.onUiAction(AutoArchiveUiAction.ArchiveAfterPlayingSelected(AutoArchiveAfterPlaying.Never))
        viewModel.onUiAction(AutoArchiveUiAction.ArchiveAfterPlayingSelected(AutoArchiveAfterPlaying.Days2))
        viewModel.onUiAction(AutoArchiveUiAction.ArchiveAfterPlayingSelected(AutoArchiveAfterPlaying.Never))

        inOrder(afterPlayingSetting) {
            verify(afterPlayingSetting).set(eq(AutoArchiveAfterPlaying.Never), eq(true), any(), any<Clock>())
            verify(afterPlayingSetting).set(eq(AutoArchiveAfterPlaying.Days2), eq(true), any(), any<Clock>())
            verify(afterPlayingSetting).set(eq(AutoArchiveAfterPlaying.Never), eq(true), any(), any<Clock>())
        }
        assertEquals(3, eventSink.size)
        assertEquals(AutoArchiveAfterPlaying.Never.stringRes, viewModel.uiState.value.archiveAfterPlayingLabel)
    }

    @Test
    fun `toggling starred repeatedly writes and tracks every time`() {
        viewModel.onUiAction(AutoArchiveUiAction.StarredChanged(enabled = false))
        viewModel.onUiAction(AutoArchiveUiAction.StarredChanged(enabled = true))

        inOrder(starredSetting) {
            verify(starredSetting).set(eq(false), eq(true), any(), any<Clock>())
            verify(starredSetting).set(eq(true), eq(true), any(), any<Clock>())
        }
        assertEquals(SettingsAutoArchiveIncludeStarredToggledEvent(enabled = false), eventSink.pollEvent())
        assertEquals(SettingsAutoArchiveIncludeStarredToggledEvent(enabled = true), eventSink.pollEvent())
        assertEquals(true, viewModel.uiState.value.starredEpisodes)
    }

    @Test
    fun `dialog actions change state without writing or tracking`() {
        viewModel.onUiAction(AutoArchiveUiAction.ArchiveInactiveClicked)
        assertEquals(AutoArchiveDialogUiState.ArchiveInactive(selected = AutoArchiveInactive.Weeks2), viewModel.uiState.value.dialog)

        viewModel.onUiAction(AutoArchiveUiAction.DialogDismissed)
        viewModel.onUiAction(AutoArchiveUiAction.DialogDismissed)
        assertEquals(null, viewModel.uiState.value.dialog)

        assertTrue(eventSink.isEmpty())
        verify(inactiveSetting, times(0)).set(any(), any(), any(), any())
    }

    @Test
    fun `settings writes and analytics do not need state or effect collectors`() {
        // Nothing collects uiState or uiEffects here, yet the business effects still run.
        viewModel.onUiAction(AutoArchiveUiAction.StarredChanged(enabled = false))
        viewModel.onUiAction(AutoArchiveUiAction.BackClicked)

        verify(starredSetting).set(eq(false), eq(true), any(), any<Clock>())
        assertEquals(1, eventSink.size)
    }

    @Test
    fun `back emits a single navigation effect`() = runTest {
        viewModel.onUiAction(AutoArchiveUiAction.BackClicked)

        viewModel.uiEffects.test {
            assertEquals(AutoArchiveUiEffect.NavigateBack, awaitItem())
            expectNoEvents()
        }
    }

    @Test
    fun `navigation effect is not replayed to a second collector`() = runTest {
        viewModel.onUiAction(AutoArchiveUiAction.BackClicked)

        viewModel.uiEffects.test {
            assertEquals(AutoArchiveUiEffect.NavigateBack, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        viewModel.uiEffects.test {
            expectNoEvents()
        }
    }

    @Test
    fun `multiple state collectors do not trigger extra effects`() = runTest {
        viewModel.uiState.test {
            awaitItem()
            viewModel.uiState.test {
                awaitItem()

                viewModel.onUiAction(AutoArchiveUiAction.StarredChanged(enabled = false))

                assertEquals(false, awaitItem().starredEpisodes)
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(false, awaitItem().starredEpisodes)
            cancelAndIgnoreRemainingEvents()
        }

        verify(starredSetting, times(1)).set(any(), any(), any(), any())
        assertEquals(SettingsAutoArchiveIncludeStarredToggledEvent(enabled = false), eventSink.pollEvent())
        assertTrue(eventSink.isEmpty())
    }
}
