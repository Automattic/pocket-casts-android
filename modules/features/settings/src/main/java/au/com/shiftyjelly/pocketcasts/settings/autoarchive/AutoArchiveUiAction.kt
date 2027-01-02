package au.com.shiftyjelly.pocketcasts.settings.autoarchive

import androidx.compose.runtime.Immutable
import au.com.shiftyjelly.pocketcasts.models.to.AutoArchiveAfterPlaying
import au.com.shiftyjelly.pocketcasts.models.to.AutoArchiveInactive
import au.com.shiftyjelly.pocketcasts.mvi.MviUiAction

/**
 * User and lifecycle intent from the Auto Archive screen.
 *
 * The screen has no asynchronous sources (settings are read once and written synchronously),
 * so there are no internal actions.
 */
@Immutable
internal sealed interface AutoArchiveUiAction : MviUiAction {
    data object ScreenShown : AutoArchiveUiAction

    data object ArchiveAfterPlayingClicked : AutoArchiveUiAction

    data object ArchiveInactiveClicked : AutoArchiveUiAction

    data object DialogDismissed : AutoArchiveUiAction

    data class ArchiveAfterPlayingSelected(
        val value: AutoArchiveAfterPlaying,
    ) : AutoArchiveUiAction

    data class ArchiveInactiveSelected(
        val value: AutoArchiveInactive,
    ) : AutoArchiveUiAction

    data class StarredChanged(
        val enabled: Boolean,
    ) : AutoArchiveUiAction

    data object BackClicked : AutoArchiveUiAction
}
