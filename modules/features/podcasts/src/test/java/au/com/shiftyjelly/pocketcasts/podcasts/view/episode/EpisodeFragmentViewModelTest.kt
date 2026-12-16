package au.com.shiftyjelly.pocketcasts.podcasts.view.episode

import androidx.lifecycle.MutableLiveData
import au.com.shiftyjelly.pocketcasts.analytics.SourceView
import au.com.shiftyjelly.pocketcasts.analytics.testing.TestEventSink
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.repositories.download.DownloadProgressCache
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackManager
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackState
import au.com.shiftyjelly.pocketcasts.repositories.playback.UpNextQueue
import au.com.shiftyjelly.pocketcasts.sharedtest.MainCoroutineRule
import com.automattic.eventhorizon.EpisodeRemovedFromUpNextUndoneEvent
import com.automattic.eventhorizon.EventHorizon
import java.util.Date
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.timeout
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyBlocking
import org.mockito.kotlin.whenever

class EpisodeFragmentViewModelTest {
    @get:Rule
    val coroutineRule = MainCoroutineRule()

    private val episode = PodcastEpisode(uuid = "episode", publishedDate = Date())
    private val current = PodcastEpisode(uuid = "current", publishedDate = Date())
    private val other = PodcastEpisode(uuid = "other", publishedDate = Date())

    private val upNextState = MutableStateFlow<UpNextQueue.State>(UpNextQueue.State.Empty)
    private val upNextQueue = mock<UpNextQueue> {
        on { changesFlow } doReturn upNextState
    }
    private val playbackManager = mock<PlaybackManager> {
        on { upNextQueue } doReturn upNextQueue
        on { playbackStateLive } doReturn MutableLiveData<PlaybackState>()
    }

    private val eventSink = TestEventSink()

    private lateinit var viewModel: EpisodeFragmentViewModel

    @Before
    fun setUp() {
        val downloadProgressCache = mock<DownloadProgressCache> {
            on { progressFlow(any()) } doReturn MutableStateFlow(null)
        }
        viewModel = EpisodeFragmentViewModel(
            episodeManager = mock(),
            podcastManager = mock(),
            theme = mock(),
            playbackManager = playbackManager,
            settings = mock(),
            downloadQueue = mock(),
            downloadProgressCache = downloadProgressCache,
            showNotesManager = mock(),
            eventHorizon = EventHorizon(eventSink),
            transcriptManager = mock(),
        )
        viewModel.setup(
            episodeUuid = episode.uuid,
            podcastUuid = null,
            timestamp = null,
            autoPlay = false,
            forceDark = false,
        )
        viewModel.episode = episode
    }

    @Test
    fun `status is not in Up Next when Up Next is empty`() {
        assertEquals(UpNextStatus.NotInUpNext, viewModel.upNextStatus.value)
    }

    @Test
    fun `status follows Up Next changes`() {
        upNextState.value = loaded(current = current, queue = listOf(other, episode))
        assertEquals(UpNextStatus.Queued, viewModel.upNextStatus.value)

        upNextState.value = loaded(current = episode, queue = listOf(other))
        assertEquals(UpNextStatus.Current, viewModel.upNextStatus.value)

        upNextState.value = loaded(current = current, queue = listOf(other))
        assertEquals(UpNextStatus.NotInUpNext, viewModel.upNextStatus.value)
    }

    @Test
    fun `removing a queued episode returns its queue index`() {
        whenever(upNextQueue.queueEpisodes).thenReturn(listOf(other, episode))

        val queueIndex = viewModel.removeFromUpNext()

        assertEquals(1, queueIndex)
        verify(playbackManager, timeout(1_000)).removeEpisode(eq(episode), any(), any(), any())
    }

    @Test
    fun `removing the current episode returns no queue index`() {
        whenever(upNextQueue.queueEpisodes).thenReturn(listOf(other))

        val queueIndex = viewModel.removeFromUpNext()

        assertNull(queueIndex)
        verify(playbackManager, timeout(1_000)).removeEpisode(eq(episode), any(), any(), any())
    }

    @Test
    fun `undoing a remove puts the episode back at its queue index`() {
        viewModel.undoRemoveFromUpNext(queueIndex = 2)

        verifyBlocking(playbackManager, timeout(1_000)) { insertIntoUpNext(episode, 2) }
    }

    @Test
    fun `undoing a remove tracks the undone event`() {
        viewModel.undoRemoveFromUpNext(queueIndex = 2)

        assertEquals(
            EpisodeRemovedFromUpNextUndoneEvent(
                episodeUuid = episode.uuid,
                source = SourceView.EPISODE_DETAILS.analyticsValue,
            ),
            eventSink.pollEvent(),
        )
        assertTrue(eventSink.isEmpty())
    }

    @Test
    fun `removing does not track the undone event`() {
        whenever(upNextQueue.queueEpisodes).thenReturn(listOf(other, episode))

        viewModel.removeFromUpNext()

        assertTrue(eventSink.isEmpty())
    }

    @Test
    fun `status of an episode in a loaded Up Next`() {
        val state = loaded(current = current, queue = listOf(other, episode))

        assertEquals(UpNextStatus.Queued, state.upNextStatusOf("episode"))
        assertEquals(UpNextStatus.Current, state.upNextStatusOf("current"))
        assertEquals(UpNextStatus.NotInUpNext, state.upNextStatusOf("missing"))
        assertEquals(UpNextStatus.NotInUpNext, state.upNextStatusOf(null))
        assertEquals(UpNextStatus.NotInUpNext, UpNextQueue.State.Empty.upNextStatusOf("episode"))
    }

    private fun loaded(current: PodcastEpisode, queue: List<PodcastEpisode>): UpNextQueue.State {
        return UpNextQueue.State.Loaded(episode = current, podcast = null, queue = queue)
    }
}
