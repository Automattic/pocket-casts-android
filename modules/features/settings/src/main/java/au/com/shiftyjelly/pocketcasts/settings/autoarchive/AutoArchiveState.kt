package au.com.shiftyjelly.pocketcasts.settings.autoarchive

import au.com.shiftyjelly.pocketcasts.models.to.AutoArchiveAfterPlaying
import au.com.shiftyjelly.pocketcasts.models.to.AutoArchiveInactive

/**
 * The state [AutoArchiveReducer] works with: the three settings and which dialog is open.
 * [AutoArchiveUiStateMapper] turns it into the [AutoArchiveUiState] the screen renders.
 */
internal data class AutoArchiveState(
    val starredEpisodes: Boolean,
    val archiveAfterPlaying: AutoArchiveAfterPlaying,
    val archiveInactive: AutoArchiveInactive,
    // The ViewModel owns the dialog, so an open dialog stays open after rotation. The MVVM screen keeps it in
    // `remember`, which closes it. This is an intentional change (PCDROID-889).
    val openDialog: AutoArchiveDialog? = null,
)

internal enum class AutoArchiveDialog {
    ArchiveAfterPlaying,
    ArchiveInactive,
}
