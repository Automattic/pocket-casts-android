package au.com.shiftyjelly.pocketcasts.settings.autoarchive

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import au.com.shiftyjelly.pocketcasts.models.to.AutoArchiveAfterPlaying
import au.com.shiftyjelly.pocketcasts.models.to.AutoArchiveInactive

/**
 * What the Auto Archive screen renders, mapped from [AutoArchiveState] by [AutoArchiveUiStateMapper].
 */
@Immutable
internal data class AutoArchiveUiState(
    @StringRes val archiveAfterPlayingLabel: Int,
    @StringRes val archiveInactiveLabel: Int,
    val starredEpisodes: Boolean,
    @StringRes val starredSummary: Int,
    val dialog: AutoArchiveDialogUiState?,
)

@Immutable
internal sealed interface AutoArchiveDialogUiState {
    data class ArchiveAfterPlaying(val selected: AutoArchiveAfterPlaying) : AutoArchiveDialogUiState

    data class ArchiveInactive(val selected: AutoArchiveInactive) : AutoArchiveDialogUiState
}
