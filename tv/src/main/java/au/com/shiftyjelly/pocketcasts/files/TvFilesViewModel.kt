package au.com.shiftyjelly.pocketcasts.files

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import au.com.shiftyjelly.pocketcasts.analytics.SourceView
import au.com.shiftyjelly.pocketcasts.models.entity.UserEpisode
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.UserEpisodeManager
import com.automattic.eventhorizon.EventHorizon
import com.automattic.eventhorizon.UploadedFilesShownEvent
import com.automattic.eventhorizon.UploadedFilesSortByChangedEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import timber.log.Timber

@HiltViewModel
class TvFilesViewModel @Inject constructor(
    private val userEpisodeManager: UserEpisodeManager,
    private val playbackManager: PlaybackManager,
    private val settings: Settings,
    private val eventHorizon: EventHorizon,
) : ViewModel() {

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<TvFilesUiState> = settings.cloudSortOrder.flow
        .flatMapLatest { sortOrder ->
            userEpisodeManager.userEpisodesSortedFlow(sortOrder).map { files ->
                if (files.isEmpty()) {
                    TvFilesUiState.Empty
                } else {
                    TvFilesUiState.Loaded(files = files, sortOrder = sortOrder)
                }
            }
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(stopTimeout = 300.milliseconds, replayExpiration = Duration.ZERO),
            TvFilesUiState.Loading,
        )

    fun onShown() {
        userEpisodeManager.syncFilesInBackground(playbackManager)
    }

    fun trackFilesShown() {
        eventHorizon.track(UploadedFilesShownEvent)
    }

    fun changeSortOrder(sortOrder: Settings.CloudSortOrder) {
        if (sortOrder == settings.cloudSortOrder.value) {
            return
        }
        eventHorizon.track(UploadedFilesSortByChangedEvent(sortBy = sortOrder.analyticsValue))
        settings.cloudSortOrder.set(sortOrder, updateModifiedAt = true)
    }

    fun play(file: UserEpisode) {
        viewModelScope.launch {
            try {
                playbackManager.playNowSuspend(episode = file, sourceView = SourceView.FILES)
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                Timber.e(exception, "Failed to play file from TV files")
            }
        }
    }
}

sealed interface TvFilesUiState {
    data object Loading : TvFilesUiState

    data object Empty : TvFilesUiState

    data class Loaded(
        val files: List<UserEpisode>,
        val sortOrder: Settings.CloudSortOrder,
    ) : TvFilesUiState
}
