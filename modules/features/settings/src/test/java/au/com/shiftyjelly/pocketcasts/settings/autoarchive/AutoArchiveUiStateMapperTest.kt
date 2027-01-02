package au.com.shiftyjelly.pocketcasts.settings.autoarchive

import au.com.shiftyjelly.pocketcasts.models.to.AutoArchiveAfterPlaying
import au.com.shiftyjelly.pocketcasts.models.to.AutoArchiveInactive
import org.junit.Assert.assertEquals
import org.junit.Test
import au.com.shiftyjelly.pocketcasts.localization.R as LR

class AutoArchiveUiStateMapperTest {
    private val state = AutoArchiveState(
        starredEpisodes = true,
        archiveAfterPlaying = AutoArchiveAfterPlaying.Hours24,
        archiveInactive = AutoArchiveInactive.Weeks2,
    )

    @Test
    fun `maps the selected values to their labels`() {
        assertEquals(
            AutoArchiveUiState(
                archiveAfterPlayingLabel = AutoArchiveAfterPlaying.Hours24.stringRes,
                archiveInactiveLabel = AutoArchiveInactive.Weeks2.stringRes,
                starredEpisodes = true,
                starredSummary = LR.string.settings_auto_archive_starred_summary,
                dialog = null,
            ),
            AutoArchiveUiStateMapper.map(state),
        )
    }

    @Test
    fun `excluding starred episodes shows the no starred summary`() {
        val uiState = AutoArchiveUiStateMapper.map(state.copy(starredEpisodes = false))

        assertEquals(false, uiState.starredEpisodes)
        assertEquals(LR.string.settings_auto_archive_no_starred_summary, uiState.starredSummary)
    }

    @Test
    fun `archive after playing dialog selects the current value`() {
        val uiState = AutoArchiveUiStateMapper.map(state.copy(openDialog = AutoArchiveDialog.ArchiveAfterPlaying))

        assertEquals(AutoArchiveDialogUiState.ArchiveAfterPlaying(selected = AutoArchiveAfterPlaying.Hours24), uiState.dialog)
    }

    @Test
    fun `archive inactive dialog selects the current value`() {
        val uiState = AutoArchiveUiStateMapper.map(state.copy(openDialog = AutoArchiveDialog.ArchiveInactive))

        assertEquals(AutoArchiveDialogUiState.ArchiveInactive(selected = AutoArchiveInactive.Weeks2), uiState.dialog)
    }

    @Test
    fun `equal states map to equal ui states`() {
        assertEquals(AutoArchiveUiStateMapper.map(state), AutoArchiveUiStateMapper.map(state.copy()))
    }
}
