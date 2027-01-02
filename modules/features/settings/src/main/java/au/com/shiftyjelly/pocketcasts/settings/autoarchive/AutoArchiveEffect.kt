package au.com.shiftyjelly.pocketcasts.settings.autoarchive

import androidx.compose.runtime.Immutable
import au.com.shiftyjelly.pocketcasts.models.to.AutoArchiveAfterPlaying
import au.com.shiftyjelly.pocketcasts.models.to.AutoArchiveInactive
import au.com.shiftyjelly.pocketcasts.mvi.MviEffect
import au.com.shiftyjelly.pocketcasts.mvi.MviUiEffect

@Immutable
internal sealed interface AutoArchiveEffect : MviEffect

/**
 * Effects the ViewModel runs itself. They never depend on the UI collecting anything.
 */
@Immutable
internal sealed interface AutoArchiveInternalEffect : AutoArchiveEffect {
    data class SaveStarred(
        val enabled: Boolean,
    ) : AutoArchiveInternalEffect

    data class SaveArchiveAfterPlaying(
        val value: AutoArchiveAfterPlaying,
    ) : AutoArchiveInternalEffect

    data class SaveArchiveInactive(
        val value: AutoArchiveInactive,
    ) : AutoArchiveInternalEffect

    data object TrackScreenShown : AutoArchiveInternalEffect

    data class TrackStarredToggled(
        val enabled: Boolean,
    ) : AutoArchiveInternalEffect

    data class TrackArchiveAfterPlayingChanged(
        val value: AutoArchiveAfterPlaying,
    ) : AutoArchiveInternalEffect

    data class TrackArchiveInactiveChanged(
        val value: AutoArchiveInactive,
    ) : AutoArchiveInternalEffect
}

/**
 * One-shot effects for the route to handle. Navigation stays with the Fragment.
 */
@Immutable
internal sealed interface AutoArchiveUiEffect :
    AutoArchiveEffect,
    MviUiEffect {
    data object NavigateBack : AutoArchiveUiEffect
}
