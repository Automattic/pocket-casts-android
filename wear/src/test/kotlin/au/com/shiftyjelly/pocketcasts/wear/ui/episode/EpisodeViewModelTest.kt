package au.com.shiftyjelly.pocketcasts.wear.ui.episode

import androidx.lifecycle.SavedStateHandle
import au.com.shiftyjelly.pocketcasts.analytics.SourceView
import au.com.shiftyjelly.pocketcasts.analytics.testing.TestEventSink
import au.com.shiftyjelly.pocketcasts.models.entity.BaseEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.UserEpisode
import au.com.shiftyjelly.pocketcasts.models.type.EpisodeDownloadStatus
import au.com.shiftyjelly.pocketcasts.models.type.UserEpisodeServerStatus
import au.com.shiftyjelly.pocketcasts.repositories.download.DownloadProgress
import au.com.shiftyjelly.pocketcasts.repositories.download.DownloadProgressCache
import au.com.shiftyjelly.pocketcasts.repositories.download.DownloadQueue
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackManager
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackState
import au.com.shiftyjelly.pocketcasts.repositories.playback.UpNextQueue
import au.com.shiftyjelly.pocketcasts.repositories.podcast.EpisodeManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.PodcastManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.UserEpisodeManager
import au.com.shiftyjelly.pocketcasts.repositories.shownotes.ShowNotesManager
import au.com.shiftyjelly.pocketcasts.sharedtest.MainCoroutineRule
import au.com.shiftyjelly.pocketcasts.ui.theme.Theme
import au.com.shiftyjelly.pocketcasts.wear.ui.player.AudioOutputSelectorHelper
import coil3.ImageLoader
import com.automattic.eventhorizon.EventHorizon
import com.jakewharton.rxrelay2.BehaviorRelay
import java.util.Date
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.never
import org.mockito.kotlin.timeout
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class EpisodeViewModelTest {
    @get:Rule
    val coroutineRule = MainCoroutineRule()

    @Mock
    private lateinit var downloadQueue: DownloadQueue

    @Mock
    private lateinit var downloadProgressCache: DownloadProgressCache

    @Mock
    private lateinit var episodeManager: EpisodeManager

    @Mock
    private lateinit var playbackManager: PlaybackManager

    @Mock
    private lateinit var upNextQueue: UpNextQueue

    @Mock
    private lateinit var podcastManager: PodcastManager

    @Mock
    private lateinit var showNotesManager: ShowNotesManager

    @Mock
    private lateinit var theme: Theme

    @Mock
    private lateinit var audioOutputSelectorHelper: AudioOutputSelectorHelper

    @Mock
    private lateinit var userEpisodeManager: UserEpisodeManager

    @Mock
    private lateinit var imageLoader: ImageLoader

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)
        whenever(playbackManager.playbackStateRelay).thenReturn(BehaviorRelay.create<PlaybackState>())
        whenever(playbackManager.upNextQueue).thenReturn(upNextQueue)
        whenever(upNextQueue.changesFlow).thenReturn(flowOf(UpNextQueue.State.Empty))
    }

    @Test
    fun `deleteDownloadedEpisode removes uploaded cloud file from device only`() = runTest {
        val episode = UserEpisode(
            uuid = "uploaded-cloud-file-uuid",
            publishedDate = Date(0),
            downloadStatus = EpisodeDownloadStatus.Downloaded,
            serverStatus = UserEpisodeServerStatus.UPLOADED,
            tintColorIndex = 1,
        )
        val viewModel = createViewModel(episode)
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.stateFlow.collect {}
        }
        viewModel.stateFlow.first { it is EpisodeViewModel.State.Loaded }

        viewModel.deleteDownloadedEpisode()

        verify(episodeManager, timeout(2000)).disableAutoDownload(episode)
        verify(downloadQueue, timeout(2000)).cancel(episode.uuid, SourceView.EPISODE_DETAILS)
        verify(userEpisodeManager, never()).removeFromCloud(any())
        verify(userEpisodeManager, never()).delete(any(), any())
        collectJob.cancel()
    }

    @Test
    fun `deleteDownloadedEpisode deletes local-only user episode from device without cloud call`() = runTest {
        val episode = UserEpisode(
            uuid = "local-only-file-uuid",
            publishedDate = Date(0),
            downloadStatus = EpisodeDownloadStatus.Downloaded,
            serverStatus = UserEpisodeServerStatus.LOCAL,
            tintColorIndex = 1,
        )
        val viewModel = createViewModel(episode)
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.stateFlow.collect {}
        }
        viewModel.stateFlow.first { it is EpisodeViewModel.State.Loaded }

        viewModel.deleteDownloadedEpisode()

        verify(episodeManager, timeout(2000)).disableAutoDownload(episode)
        verify(userEpisodeManager, timeout(2000)).delete(episode, playbackManager)
        verify(userEpisodeManager, never()).removeFromCloud(any())
        verify(downloadQueue, never()).cancel(any(), any())
        collectJob.cancel()
    }

    private fun createViewModel(episode: BaseEpisode): EpisodeViewModel {
        whenever(episodeManager.findEpisodeByUuidFlow(episode.uuid)).thenReturn(flowOf(episode))
        whenever(downloadProgressCache.progressFlow(episode.uuid)).thenReturn(MutableStateFlow<DownloadProgress?>(null))
        return EpisodeViewModel(
            savedStateHandle = SavedStateHandle(mapOf(EpisodeScreenFlow.EPISODE_UUID_ARGUMENT to episode.uuid)),
            downloadQueue = downloadQueue,
            downloadProgressCache = downloadProgressCache,
            eventHorizon = EventHorizon(TestEventSink()),
            episodeManager = episodeManager,
            playbackManager = playbackManager,
            podcastManager = podcastManager,
            showNotesManager = showNotesManager,
            theme = theme,
            appContext = RuntimeEnvironment.getApplication(),
            applicationScope = CoroutineScope(Dispatchers.Unconfined),
            audioOutputSelectorHelper = audioOutputSelectorHelper,
            userEpisodeManager = userEpisodeManager,
            backgroundDispatcher = UnconfinedTestDispatcher(),
            imageLoader = imageLoader,
        )
    }
}
