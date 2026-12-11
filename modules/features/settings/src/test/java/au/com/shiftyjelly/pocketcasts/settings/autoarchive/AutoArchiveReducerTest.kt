package au.com.shiftyjelly.pocketcasts.settings.autoarchive

import au.com.shiftyjelly.pocketcasts.models.to.AutoArchiveAfterPlaying
import au.com.shiftyjelly.pocketcasts.models.to.AutoArchiveInactive
import au.com.shiftyjelly.pocketcasts.mvi.ReduceResult
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoArchiveReducerTest {
    private val initialState = AutoArchiveState(
        starredEpisodes = true,
        archiveAfterPlaying = AutoArchiveAfterPlaying.Hours24,
        archiveInactive = AutoArchiveInactive.Weeks2,
    )

    @Test
    fun `screen shown tracks without changing state`() {
        val result = AutoArchiveReducer.reduce(initialState, AutoArchiveUiAction.ScreenShown)

        assertEquals(expectedResult(initialState, listOf(AutoArchiveInternalEffect.TrackScreenShown)), result)
    }

    @Test
    fun `archive after playing click opens its dialog`() {
        val result = AutoArchiveReducer.reduce(initialState, AutoArchiveUiAction.ArchiveAfterPlayingClicked)

        assertEquals(expectedResult(initialState.copy(openDialog = AutoArchiveDialog.ArchiveAfterPlaying)), result)
    }

    @Test
    fun `archive inactive click opens its dialog`() {
        val result = AutoArchiveReducer.reduce(initialState, AutoArchiveUiAction.ArchiveInactiveClicked)

        assertEquals(expectedResult(initialState.copy(openDialog = AutoArchiveDialog.ArchiveInactive)), result)
    }

    @Test
    fun `opening a dialog while another is open shows only the new one`() {
        val state = initialState.copy(openDialog = AutoArchiveDialog.ArchiveAfterPlaying)

        val result = AutoArchiveReducer.reduce(state, AutoArchiveUiAction.ArchiveInactiveClicked)

        assertEquals(AutoArchiveDialog.ArchiveInactive, result.state.openDialog)
    }

    @Test
    fun `dismiss closes the dialog without effects`() {
        val state = initialState.copy(openDialog = AutoArchiveDialog.ArchiveInactive)

        val result = AutoArchiveReducer.reduce(state, AutoArchiveUiAction.DialogDismissed)

        assertEquals(expectedResult(initialState), result)
    }

    @Test
    fun `repeated dismiss is a no-op`() {
        val result = AutoArchiveReducer.reduce(initialState, AutoArchiveUiAction.DialogDismissed)

        assertEquals(expectedResult(initialState), result)
    }

    @Test
    fun `selecting archive after playing updates state, closes dialog, saves and tracks`() {
        val state = initialState.copy(openDialog = AutoArchiveDialog.ArchiveAfterPlaying)

        val result = AutoArchiveReducer.reduce(
            state,
            AutoArchiveUiAction.ArchiveAfterPlayingSelected(AutoArchiveAfterPlaying.Weeks1),
        )

        assertEquals(
            expectedResult(
                initialState.copy(archiveAfterPlaying = AutoArchiveAfterPlaying.Weeks1),
                listOf(
                    AutoArchiveInternalEffect.SaveArchiveAfterPlaying(AutoArchiveAfterPlaying.Weeks1),
                    AutoArchiveInternalEffect.TrackArchiveAfterPlayingChanged(AutoArchiveAfterPlaying.Weeks1),
                ),
            ),
            result,
        )
    }

    @Test
    fun `selecting archive inactive updates state, closes dialog, saves and tracks`() {
        val state = initialState.copy(openDialog = AutoArchiveDialog.ArchiveInactive)

        val result = AutoArchiveReducer.reduce(
            state,
            AutoArchiveUiAction.ArchiveInactiveSelected(AutoArchiveInactive.Days90),
        )

        assertEquals(
            expectedResult(
                initialState.copy(archiveInactive = AutoArchiveInactive.Days90),
                listOf(
                    AutoArchiveInternalEffect.SaveArchiveInactive(AutoArchiveInactive.Days90),
                    AutoArchiveInternalEffect.TrackArchiveInactiveChanged(AutoArchiveInactive.Days90),
                ),
            ),
            result,
        )
    }

    @Test
    fun `selecting the current value still saves and tracks`() {
        val afterPlaying = AutoArchiveReducer.reduce(
            initialState,
            AutoArchiveUiAction.ArchiveAfterPlayingSelected(AutoArchiveAfterPlaying.Hours24),
        )
        val inactive = AutoArchiveReducer.reduce(
            initialState,
            AutoArchiveUiAction.ArchiveInactiveSelected(AutoArchiveInactive.Weeks2),
        )

        assertEquals(initialState, afterPlaying.state)
        assertEquals(
            listOf(
                AutoArchiveInternalEffect.SaveArchiveAfterPlaying(AutoArchiveAfterPlaying.Hours24),
                AutoArchiveInternalEffect.TrackArchiveAfterPlayingChanged(AutoArchiveAfterPlaying.Hours24),
            ),
            afterPlaying.effects,
        )
        assertEquals(initialState, inactive.state)
        assertEquals(
            listOf(
                AutoArchiveInternalEffect.SaveArchiveInactive(AutoArchiveInactive.Weeks2),
                AutoArchiveInternalEffect.TrackArchiveInactiveChanged(AutoArchiveInactive.Weeks2),
            ),
            inactive.effects,
        )
    }

    @Test
    fun `starred change updates state, saves and tracks`() {
        val result = AutoArchiveReducer.reduce(initialState, AutoArchiveUiAction.StarredChanged(enabled = false))

        assertEquals(
            expectedResult(
                initialState.copy(starredEpisodes = false),
                listOf(
                    AutoArchiveInternalEffect.SaveStarred(false),
                    AutoArchiveInternalEffect.TrackStarredToggled(false),
                ),
            ),
            result,
        )
    }

    @Test
    fun `starred change keeps an open dialog`() {
        val state = initialState.copy(openDialog = AutoArchiveDialog.ArchiveInactive)

        val result = AutoArchiveReducer.reduce(state, AutoArchiveUiAction.StarredChanged(enabled = false))

        assertEquals(AutoArchiveDialog.ArchiveInactive, result.state.openDialog)
    }

    @Test
    fun `back emits a navigation effect without changing state`() {
        val result = AutoArchiveReducer.reduce(initialState, AutoArchiveUiAction.BackClicked)

        assertEquals(expectedResult(initialState, listOf(AutoArchiveUiEffect.NavigateBack)), result)
    }

    @Test
    fun `rapid A to B to A selections end on A`() {
        val actions = listOf(
            AutoArchiveUiAction.ArchiveAfterPlayingSelected(AutoArchiveAfterPlaying.Never),
            AutoArchiveUiAction.ArchiveAfterPlayingSelected(AutoArchiveAfterPlaying.Days2),
            AutoArchiveUiAction.ArchiveAfterPlayingSelected(AutoArchiveAfterPlaying.Never),
        )

        val effects = mutableListOf<AutoArchiveEffect>()
        val finalState = actions.fold(initialState) { state, action ->
            val result = AutoArchiveReducer.reduce(state, action)
            effects += result.effects
            result.state
        }

        assertEquals(AutoArchiveAfterPlaying.Never, finalState.archiveAfterPlaying)
        assertEquals(
            listOf(
                AutoArchiveAfterPlaying.Never,
                AutoArchiveAfterPlaying.Days2,
                AutoArchiveAfterPlaying.Never,
            ),
            effects.filterIsInstance<AutoArchiveInternalEffect.SaveArchiveAfterPlaying>().map { it.value },
        )
    }

    @Test
    fun `reducer is deterministic`() {
        val action = AutoArchiveUiAction.StarredChanged(enabled = false)

        assertEquals(
            AutoArchiveReducer.reduce(initialState, action),
            AutoArchiveReducer.reduce(initialState, action),
        )
    }

    private fun expectedResult(
        state: AutoArchiveState,
        effects: List<AutoArchiveEffect> = emptyList(),
    ) = ReduceResult(state, effects)
}
