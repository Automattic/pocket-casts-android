package au.com.shiftyjelly.pocketcasts.settings.autoarchive

import au.com.shiftyjelly.pocketcasts.mvi.MviUiStateMapper
import au.com.shiftyjelly.pocketcasts.localization.R as LR

/**
 * Picks the labels and the open dialog that the Auto Archive screen shows for an [AutoArchiveState].
 */
internal object AutoArchiveUiStateMapper : MviUiStateMapper<AutoArchiveState, AutoArchiveUiState> {
    override fun map(state: AutoArchiveState) = AutoArchiveUiState(
        archiveAfterPlayingLabel = state.archiveAfterPlaying.stringRes,
        archiveInactiveLabel = state.archiveInactive.stringRes,
        starredEpisodes = state.starredEpisodes,
        starredSummary = if (state.starredEpisodes) {
            LR.string.settings_auto_archive_starred_summary
        } else {
            LR.string.settings_auto_archive_no_starred_summary
        },
        dialog = when (state.openDialog) {
            AutoArchiveDialog.ArchiveAfterPlaying -> AutoArchiveDialogUiState.ArchiveAfterPlaying(selected = state.archiveAfterPlaying)
            AutoArchiveDialog.ArchiveInactive -> AutoArchiveDialogUiState.ArchiveInactive(selected = state.archiveInactive)
            null -> null
        },
    )
}
