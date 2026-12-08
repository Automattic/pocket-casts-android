package au.com.shiftyjelly.pocketcasts.settings.autoarchive

import au.com.shiftyjelly.pocketcasts.mvi.MviReducer
import au.com.shiftyjelly.pocketcasts.mvi.ReduceResult
import au.com.shiftyjelly.pocketcasts.mvi.asResult
import au.com.shiftyjelly.pocketcasts.mvi.resultWithEffects
import au.com.shiftyjelly.pocketcasts.settings.autoarchive.AutoArchiveInternalEffect.SaveArchiveAfterPlaying
import au.com.shiftyjelly.pocketcasts.settings.autoarchive.AutoArchiveInternalEffect.SaveArchiveInactive
import au.com.shiftyjelly.pocketcasts.settings.autoarchive.AutoArchiveInternalEffect.SaveStarred
import au.com.shiftyjelly.pocketcasts.settings.autoarchive.AutoArchiveInternalEffect.TrackArchiveAfterPlayingChanged
import au.com.shiftyjelly.pocketcasts.settings.autoarchive.AutoArchiveInternalEffect.TrackArchiveInactiveChanged
import au.com.shiftyjelly.pocketcasts.settings.autoarchive.AutoArchiveInternalEffect.TrackScreenShown
import au.com.shiftyjelly.pocketcasts.settings.autoarchive.AutoArchiveInternalEffect.TrackStarredToggled

/**
 * Pure state transitions for the Auto Archive screen. It has no Android, settings or analytics dependencies.
 *
 * Selecting a value always saves and tracks it, even when it is already selected. This matches the MVVM
 * screen, where saving bumps the setting's modified timestamp used by sync.
 */
internal object AutoArchiveReducer : MviReducer<AutoArchiveState, AutoArchiveUiAction, AutoArchiveEffect> {
    override fun reduce(state: AutoArchiveState, action: AutoArchiveUiAction): RResult = when (action) {
        AutoArchiveUiAction.ScreenShown -> {
            state.resultWithEffects(TrackScreenShown)
        }

        AutoArchiveUiAction.ArchiveAfterPlayingClicked -> {
            state.copy(openDialog = AutoArchiveDialog.ArchiveAfterPlaying).asResult()
        }

        AutoArchiveUiAction.ArchiveInactiveClicked -> {
            state.copy(openDialog = AutoArchiveDialog.ArchiveInactive).asResult()
        }

        AutoArchiveUiAction.DialogDismissed -> {
            state.copy(openDialog = null).asResult()
        }

        is AutoArchiveUiAction.ArchiveAfterPlayingSelected -> {
            state
                .copy(archiveAfterPlaying = action.value, openDialog = null)
                .resultWithEffects(SaveArchiveAfterPlaying(action.value), TrackArchiveAfterPlayingChanged(action.value))
        }

        is AutoArchiveUiAction.ArchiveInactiveSelected -> {
            state
                .copy(archiveInactive = action.value, openDialog = null)
                .resultWithEffects(SaveArchiveInactive(action.value), TrackArchiveInactiveChanged(action.value))
        }

        is AutoArchiveUiAction.StarredChanged -> {
            state
                .copy(starredEpisodes = action.enabled)
                .resultWithEffects(SaveStarred(action.enabled), TrackStarredToggled(action.enabled))
        }

        AutoArchiveUiAction.BackClicked -> {
            state.resultWithEffects(AutoArchiveUiEffect.NavigateBack)
        }
    }
}

private typealias RResult = ReduceResult<AutoArchiveState, AutoArchiveEffect>
