package au.com.shiftyjelly.pocketcasts.wear.ui.episode

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import au.com.shiftyjelly.pocketcasts.models.entity.BaseEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.repositories.download.DownloadProgressCache
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackManager
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackState
import au.com.shiftyjelly.pocketcasts.repositories.playback.UpNextQueue
import au.com.shiftyjelly.pocketcasts.repositories.podcast.EpisodeManager
import au.com.shiftyjelly.pocketcasts.repositories.shownotes.ShowNotesManager
import au.com.shiftyjelly.pocketcasts.servers.shownotes.ShowNotesState
import au.com.shiftyjelly.pocketcasts.sharedtest.MainCoroutineRule
import com.jakewharton.rxrelay2.BehaviorRelay
import java.util.Date
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify

class EpisodeViewModelTest {

    @get:Rule
    val coroutineRule = MainCoroutineRule()

    private val episode = PodcastEpisode(uuid = "episode-uuid", podcastUuid = "podcast-uuid", publishedDate = Date())
    private val episodeFlow = MutableStateFlow<BaseEpisode>(episode)

    private val showNotesManager = mock<ShowNotesManager> {
        on { loadShowNotesFlow(any(), any()) } doReturn flowOf(ShowNotesState.NotFound)
    }

    @Test
    fun `show notes are loaded once when the episode is updated during playback`() = runTest {
        createViewModel().stateFlow.test {
            episodeFlow.value = episode.copy(playedUpTo = 5.0)

            val state = expectMostRecentItem() as EpisodeViewModel.State.Loaded
            assertEquals(5.0, state.episode.playedUpTo, 0.0)
            verify(showNotesManager, times(1)).loadShowNotesFlow("podcast-uuid", "episode-uuid")
        }
    }

    private fun createViewModel(): EpisodeViewModel {
        val upNextQueue = mock<UpNextQueue> {
            on { changesFlow } doReturn flowOf(UpNextQueue.State.Empty)
        }
        return EpisodeViewModel(
            savedStateHandle = SavedStateHandle(mapOf(EpisodeScreenFlow.EPISODE_UUID_ARGUMENT to episode.uuid)),
            downloadQueue = mock(),
            downloadProgressCache = DownloadProgressCache(),
            eventHorizon = mock(),
            episodeManager = mock<EpisodeManager> {
                on { findEpisodeByUuidFlow(episode.uuid) } doReturn episodeFlow
            },
            playbackManager = mock<PlaybackManager> {
                on { playbackStateRelay } doReturn BehaviorRelay.createDefault(PlaybackState())
                on { this.upNextQueue } doReturn upNextQueue
            },
            podcastManager = mock(),
            showNotesManager = showNotesManager,
            theme = mock(),
            appContext = mock<Application>(),
            applicationScope = mock(),
            audioOutputSelectorHelper = mock(),
            userEpisodeManager = mock(),
            backgroundDispatcher = coroutineRule.testDispatcher,
            imageLoader = mock(),
        )
    }
}
