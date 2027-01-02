package au.com.shiftyjelly.pocketcasts.wear.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import au.com.shiftyjelly.pocketcasts.coroutines.di.ApplicationScope
import au.com.shiftyjelly.pocketcasts.models.to.RefreshState
import au.com.shiftyjelly.pocketcasts.models.type.SignInState
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.repositories.di.IoDispatcher
import au.com.shiftyjelly.pocketcasts.repositories.file.FileStorage
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackManager
import au.com.shiftyjelly.pocketcasts.repositories.playback.UpNextQueue
import au.com.shiftyjelly.pocketcasts.repositories.podcast.EpisodeManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.FolderManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.PodcastManager
import au.com.shiftyjelly.pocketcasts.repositories.searchhistory.SearchHistoryManager
import au.com.shiftyjelly.pocketcasts.repositories.user.UserManager
import au.com.shiftyjelly.pocketcasts.utils.log.LogBuffer
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactive.asFlow

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val playbackManager: PlaybackManager,
    private val podcastManager: PodcastManager,
    private val userManager: UserManager,
    private val settings: Settings,
    private val upNextQueue: UpNextQueue,
    private val folderManager: FolderManager,
    private val searchHistoryManager: SearchHistoryManager,
    private val episodeManager: EpisodeManager,
    private val fileStorage: FileStorage,
    @ApplicationScope private val applicationScope: CoroutineScope,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    data class State(
        val refreshState: RefreshState?,
        val signInState: SignInState?,
        val showDataWarning: Boolean,
        val refreshInBackground: Boolean,
    )

    private val _state = MutableStateFlow(
        State(
            refreshState = null,
            signInState = null,
            showDataWarning = settings.warnOnMeteredNetwork.value,
            refreshInBackground = settings.backgroundRefreshPodcasts.value,
        ),
    )
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            userManager.getSignInState()
                .asFlow()
                .collectLatest { signInState ->
                    _state.update { it.copy(signInState = signInState) }
                }
        }

        viewModelScope.launch {
            settings.refreshStateFlow
                .collectLatest { refreshState ->
                    _state.update { it.copy(refreshState = refreshState) }
                }
        }
        viewModelScope.launch {
            settings.warnOnMeteredNetwork.flow.collectLatest { warnOnMeteredNetwork ->
                _state.update { it.copy(showDataWarning = warnOnMeteredNetwork) }
            }
        }
        viewModelScope.launch {
            settings.backgroundRefreshPodcasts.flow.collectLatest { refreshInBackground ->
                _state.update { it.copy(refreshInBackground = refreshInBackground) }
            }
        }
    }

    fun setWarnOnMeteredNetwork(warnOnMeteredNetwork: Boolean) {
        settings.warnOnMeteredNetwork.set(warnOnMeteredNetwork, updateModifiedAt = true)
    }

    fun setRefreshPodcastsInBackground(isChecked: Boolean) {
        settings.backgroundRefreshPodcasts.set(isChecked, updateModifiedAt = true)
    }

    fun signOutAndClearData() {
        applicationScope.launch(ioDispatcher) {
            // Changes saved while still signed in are synced at the next login, so finish signing out before clearing.
            userManager.signOut(playbackManager, wasInitiatedByUser = true)?.join()
            userManager.signOutAndClearData(
                playbackManager = playbackManager,
                upNextQueue = upNextQueue,
                folderManager = folderManager,
                searchHistoryManager = searchHistoryManager,
                episodeManager = episodeManager,
                wasInitiatedByUser = false,
            )
            // Without this, logging back in to the same account treats the empty Up Next as already up to date.
            settings.setUpNextServerModified(0)
            // Clearing the data leaves the files of finished downloads behind.
            runCatching { fileStorage.getOrCreateEpisodesDir()?.deleteRecursively() }
                .onFailure { LogBuffer.e(LogBuffer.TAG_BACKGROUND_TASKS, it, "Failed to delete downloads on sign out") }
        }
    }

    fun refresh() {
        if (_state.value.refreshState is RefreshState.Refreshing) {
            return
        }
        podcastManager.refreshPodcasts("watch - settings")
    }
}
