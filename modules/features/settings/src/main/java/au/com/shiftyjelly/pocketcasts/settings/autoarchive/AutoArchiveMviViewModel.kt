package au.com.shiftyjelly.pocketcasts.settings.autoarchive

import au.com.shiftyjelly.pocketcasts.mvi.MviViewModel
import au.com.shiftyjelly.pocketcasts.mvi.uiEffectInInternalLayerError
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import com.automattic.eventhorizon.EventHorizon
import com.automattic.eventhorizon.SettingsAutoArchiveInactiveChangedEvent
import com.automattic.eventhorizon.SettingsAutoArchiveIncludeStarredToggledEvent
import com.automattic.eventhorizon.SettingsAutoArchivePlayedChangedEvent
import com.automattic.eventhorizon.SettingsAutoArchiveShownEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/**
 * MVI implementation of the Auto Archive settings screen, selected by [au.com.shiftyjelly.pocketcasts.utils.featureflag.Feature.MVI_SCREENS].
 *
 * [MviViewModel] handles one action at a time, in order: reduce with [AutoArchiveReducer], run the effects, then publish
 * the new state, mapped for the screen by [AutoArchiveUiStateMapper]. Settings writes are synchronous, so they keep the write order of the MVVM screen, and settings writes
 * and analytics never depend on the UI collecting anything.
 *
 * Settings are read once when the ViewModel is created and are not observed, which matches the MVVM screen.
 */
@HiltViewModel
internal class AutoArchiveMviViewModel @Inject constructor(
    private val settings: Settings,
    private val eventHorizon: EventHorizon,
) : MviViewModel<AutoArchiveState, AutoArchiveUiState, AutoArchiveUiAction, AutoArchiveUiAction, AutoArchiveEffect>(
    initialState = AutoArchiveState(
        starredEpisodes = settings.autoArchiveIncludesStarred.value,
        archiveAfterPlaying = settings.autoArchiveAfterPlaying.value,
        archiveInactive = settings.autoArchiveInactive.value,
    ),
    reducer = AutoArchiveReducer,
    uiStateMapper = AutoArchiveUiStateMapper,
) {
    init {
        setupActionFlows()
    }

    override fun handleInternalEffect(effect: AutoArchiveEffect) {
        when (effect) {
            is AutoArchiveInternalEffect.SaveStarred -> {
                settings.autoArchiveIncludesStarred.set(effect.enabled, updateModifiedAt = true)
            }

            is AutoArchiveInternalEffect.SaveArchiveAfterPlaying -> {
                settings.autoArchiveAfterPlaying.set(effect.value, updateModifiedAt = true)
            }

            is AutoArchiveInternalEffect.SaveArchiveInactive -> {
                settings.autoArchiveInactive.set(effect.value, updateModifiedAt = true)
            }

            AutoArchiveInternalEffect.TrackScreenShown -> {
                eventHorizon.track(SettingsAutoArchiveShownEvent)
            }

            is AutoArchiveInternalEffect.TrackStarredToggled -> {
                eventHorizon.track(SettingsAutoArchiveIncludeStarredToggledEvent(enabled = effect.enabled))
            }

            is AutoArchiveInternalEffect.TrackArchiveAfterPlayingChanged -> {
                eventHorizon.track(SettingsAutoArchivePlayedChangedEvent(value = effect.value.analyticsValue))
            }

            is AutoArchiveInternalEffect.TrackArchiveInactiveChanged -> {
                eventHorizon.track(SettingsAutoArchiveInactiveChangedEvent(value = effect.value.analyticsValue))
            }

            is AutoArchiveUiEffect -> uiEffectInInternalLayerError(effect)
        }
    }
}
