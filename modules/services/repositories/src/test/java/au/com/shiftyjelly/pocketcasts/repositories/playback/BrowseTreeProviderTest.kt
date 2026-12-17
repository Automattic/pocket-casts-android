package au.com.shiftyjelly.pocketcasts.repositories.playback

import androidx.media3.common.MediaItem
import au.com.shiftyjelly.pocketcasts.models.entity.Podcast
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.models.to.PlaylistEpisode
import au.com.shiftyjelly.pocketcasts.models.to.PlaylistIcon
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.preferences.model.ArtworkConfiguration
import au.com.shiftyjelly.pocketcasts.repositories.playback.auto.AutoMediaId
import au.com.shiftyjelly.pocketcasts.repositories.playlist.ManualPlaylist
import au.com.shiftyjelly.pocketcasts.repositories.playlist.ManualPlaylistPreview
import au.com.shiftyjelly.pocketcasts.repositories.playlist.Playlist
import au.com.shiftyjelly.pocketcasts.repositories.playlist.PlaylistManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.EpisodeManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.FolderManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.PodcastManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.UserEpisodeManager
import au.com.shiftyjelly.pocketcasts.servers.ServiceManager
import java.util.Date
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class BrowseTreeProviderTest {

    private lateinit var podcastManager: PodcastManager
    private lateinit var episodeManager: EpisodeManager
    private lateinit var folderManager: FolderManager
    private lateinit var userEpisodeManager: UserEpisodeManager
    private lateinit var playlistManager: PlaylistManager
    private lateinit var upNextQueue: UpNextQueue
    private lateinit var settings: Settings
    private lateinit var serviceManager: ServiceManager
    private lateinit var provider: BrowseTreeProvider

    @Before
    fun setUp() {
        podcastManager = mock()
        episodeManager = mock()
        folderManager = mock()
        userEpisodeManager = mock()
        playlistManager = mock()
        upNextQueue = mock()
        settings = mock()
        serviceManager = mock()
        provider = BrowseTreeProvider(
            podcastManager = podcastManager,
            episodeManager = episodeManager,
            folderManager = folderManager,
            userEpisodeManager = userEpisodeManager,
            playlistManager = playlistManager,
            upNextQueue = upNextQueue,
            settings = settings,
            serviceManager = serviceManager,
            listRepository = mock(),
        )
    }

    // --- getRootId ---

    @Test
    fun `getRootId returns RECENT_ROOT when isRecent and has current episode`() {
        val result = provider.getRootId(
            isRecent = true,
            isSuggested = false,
            hasCurrentEpisode = true,
            isAutomotive = false,
        )
        assertEquals(RECENT_ROOT, result)
    }

    @Test
    fun `getRootId returns null when isRecent but no current episode`() {
        val result = provider.getRootId(
            isRecent = true,
            isSuggested = false,
            hasCurrentEpisode = false,
            isAutomotive = false,
        )
        assertNull(result)
    }

    @Test
    fun `getRootId returns SUGGESTED_ROOT when isSuggested on automotive`() {
        val result = provider.getRootId(
            isRecent = false,
            isSuggested = true,
            hasCurrentEpisode = false,
            isAutomotive = true,
        )
        assertEquals(SUGGESTED_ROOT, result)
    }

    @Test
    fun `getRootId returns MEDIA_ID_ROOT when isSuggested on phone`() {
        val result = provider.getRootId(
            isRecent = false,
            isSuggested = true,
            hasCurrentEpisode = true,
            isAutomotive = false,
        )
        assertEquals(MEDIA_ID_ROOT, result)
    }

    @Test
    fun `getRootId returns MEDIA_ID_ROOT by default`() {
        val result = provider.getRootId(
            isRecent = false,
            isSuggested = false,
            hasCurrentEpisode = false,
            isAutomotive = false,
        )
        assertEquals(MEDIA_ID_ROOT, result)
    }

    @Test
    fun `getRootId prefers recent over suggested`() {
        val result = provider.getRootId(
            isRecent = true,
            isSuggested = true,
            hasCurrentEpisode = true,
            isAutomotive = true,
        )
        assertEquals(RECENT_ROOT, result)
    }

    // --- loadRecentChildren ---

    @Test
    fun `loadRecentChildren returns empty when no current episode`() = runTest {
        whenever(upNextQueue.currentEpisode).thenReturn(null)

        val result = provider.loadRecentChildren(mock())
        assertEquals(emptyList<MediaItem>(), result)
    }

    @Test
    fun `loadRecentChildren returns current episode`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val podcastOne = Podcast(uuid = UUID.randomUUID().toString())
        val currentEpisode = PodcastEpisode(
            uuid = UUID.randomUUID().toString(),
            podcastUuid = podcastOne.uuid,
            publishedDate = Date(),
            title = "Episode 1",
        )
        whenever(upNextQueue.currentEpisode).thenReturn(currentEpisode)
        whenever(podcastManager.findPodcastByUuid(podcastOne.uuid)).thenReturn(podcastOne)
        mockArtworkConfiguration()

        val result = provider.loadRecentChildren(context)

        assertEquals(1, result.size)
        assertEquals(
            AutoMediaId(currentEpisode.uuid, podcastOne.uuid).toMediaId(),
            result[0].mediaId,
        )
    }

    @Test
    fun `loadUpNextChildren returns empty when queue is empty`() = runTest {
        whenever(upNextQueue.currentEpisode).thenReturn(null)
        whenever(upNextQueue.queueEpisodes).thenReturn(emptyList())

        val result = provider.loadUpNextChildren(mock())
        assertEquals(emptyList<MediaItem>(), result)
    }

    @Test
    fun `loadUpNextChildren returns current episode and queue`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val podcastOne = Podcast(uuid = UUID.randomUUID().toString())
        val podcastTwo = Podcast(uuid = UUID.randomUUID().toString())

        val currentEpisode = PodcastEpisode(
            uuid = UUID.randomUUID().toString(),
            podcastUuid = podcastOne.uuid,
            publishedDate = Date(),
            title = "Current",
        )
        val queueEpisode = PodcastEpisode(
            uuid = UUID.randomUUID().toString(),
            podcastUuid = podcastTwo.uuid,
            publishedDate = Date(),
            title = "Queued",
        )

        whenever(upNextQueue.currentEpisode).thenReturn(currentEpisode)
        whenever(upNextQueue.queueEpisodes).thenReturn(listOf(queueEpisode))
        whenever(podcastManager.findPodcastByUuid(podcastOne.uuid)).thenReturn(podcastOne)
        whenever(podcastManager.findPodcastByUuid(podcastTwo.uuid)).thenReturn(podcastTwo)
        mockArtworkConfiguration()

        val result = provider.loadUpNextChildren(context)

        assertEquals(2, result.size)
        assertEquals(
            AutoMediaId(currentEpisode.uuid, podcastOne.uuid).toMediaId(),
            result[0].mediaId,
        )
        assertEquals(
            AutoMediaId(queueEpisode.uuid, podcastTwo.uuid).toMediaId(),
            result[1].mediaId,
        )
    }

    // --- loadSuggestedChildren ---

    @Test
    fun `loadSuggestedChildren returns empty when queue is empty and no latest episode`() = runTest {
        whenever(upNextQueue.currentEpisode).thenReturn(null)
        whenever(upNextQueue.queueEpisodes).thenReturn(emptyList())
        mockAutoShowPlayed(false)
        whenever(playlistManager.playlistPreviewsFlow()).thenReturn(flowOf(emptyList()))
        whenever(episodeManager.findLatestEpisodeToPlayBlocking()).thenReturn(null)

        val result = provider.loadSuggestedChildren(mock())
        assertEquals(emptyList<MediaItem>(), result)
    }

    @Test
    fun `loadSuggestedChildren returns up next, playlist, and latest episodes deduplicated`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val podcastOne = Podcast(uuid = UUID.randomUUID().toString())
        val podcastTwo = Podcast(uuid = UUID.randomUUID().toString())

        val currentEpisode = PodcastEpisode(
            uuid = UUID.randomUUID().toString(),
            podcastUuid = podcastOne.uuid,
            publishedDate = Date(),
            title = "Episode 1",
        )
        val queueEpisode1 = PodcastEpisode(
            uuid = UUID.randomUUID().toString(),
            podcastUuid = podcastTwo.uuid,
            publishedDate = Date(),
            title = "Episode 2",
        )
        val queueEpisode2 = PodcastEpisode(
            uuid = UUID.randomUUID().toString(),
            podcastUuid = podcastOne.uuid,
            publishedDate = Date(),
            title = "Episode 3",
        )
        val playlistOnlyEpisode = PodcastEpisode(
            uuid = UUID.randomUUID().toString(),
            podcastUuid = podcastOne.uuid,
            publishedDate = Date(),
            title = "Episode 4",
        )
        val latestEpisode = PodcastEpisode(
            uuid = UUID.randomUUID().toString(),
            podcastUuid = podcastTwo.uuid,
            publishedDate = Date(),
            title = "Episode 5",
        )

        whenever(upNextQueue.currentEpisode).thenReturn(currentEpisode)
        whenever(upNextQueue.queueEpisodes).thenReturn(listOf(queueEpisode1, queueEpisode2))
        mockAutoShowPlayed(false)

        val playlistPreview = ManualPlaylistPreview(
            uuid = UUID.randomUUID().toString(),
            title = "Playlist title",
            settings = Playlist.Settings.ForPreview,
            icon = PlaylistIcon(0),
        )
        whenever(playlistManager.playlistPreviewsFlow()).thenReturn(flowOf(listOf(playlistPreview)))
        whenever(playlistManager.smartPlaylistFlow(playlistPreview.uuid)).thenReturn(flowOf(null))
        whenever(playlistManager.manualPlaylistFlow(playlistPreview.uuid)).thenReturn(
            flowOf(
                ManualPlaylist(
                    uuid = playlistPreview.uuid,
                    title = playlistPreview.title,
                    episodes = listOf(
                        PlaylistEpisode.Available(playlistOnlyEpisode),
                        // duplicate of queueEpisode2 — should be filtered out
                        PlaylistEpisode.Available(queueEpisode2),
                    ),
                    settings = playlistPreview.settings,
                    metadata = Playlist.Metadata(
                        playbackDurationLeft = 0.seconds,
                        artworkUuids = emptyList(),
                        isShowingArchived = true,
                        totalEpisodeCount = 0,
                        displayedEpisodeCount = 0,
                        displayedAvailableEpisodeCount = 0,
                        archivedEpisodeCount = 0,
                    ),
                ),
            ),
        )

        whenever(episodeManager.findLatestEpisodeToPlayBlocking()).thenReturn(latestEpisode)
        whenever(podcastManager.findPodcastByUuid(podcastOne.uuid)).thenReturn(podcastOne)
        whenever(podcastManager.findPodcastByUuid(podcastTwo.uuid)).thenReturn(podcastTwo)
        mockArtworkConfiguration()

        val mediaItems = provider.loadSuggestedChildren(context)

        assertEquals(5, mediaItems.size)
        assertEquals(AutoMediaId(currentEpisode.uuid, podcastOne.uuid).toMediaId(), mediaItems[0].mediaId)
        assertEquals(AutoMediaId(queueEpisode1.uuid, podcastTwo.uuid).toMediaId(), mediaItems[1].mediaId)
        assertEquals(AutoMediaId(queueEpisode2.uuid, podcastOne.uuid).toMediaId(), mediaItems[2].mediaId)
        assertEquals(AutoMediaId(playlistOnlyEpisode.uuid, podcastOne.uuid).toMediaId(), mediaItems[3].mediaId)
        assertEquals(AutoMediaId(latestEpisode.uuid, podcastTwo.uuid).toMediaId(), mediaItems[4].mediaId)
    }

    // --- Up Next browse actions ---

    @Test
    fun `upNextCommands offers play next and play last for episodes not in Up Next`() {
        val episode = PodcastEpisode(uuid = "ep-1", publishedDate = Date())
        whenever(upNextQueue.contains("ep-1")).thenReturn(false)

        assertEquals(listOf(APP_ACTION_UP_NEXT_PLAY_NEXT, APP_ACTION_UP_NEXT_PLAY_LAST), provider.upNextCommands(episode))
    }

    @Test
    fun `upNextCommands offers only remove for queued episodes`() {
        val episode = PodcastEpisode(uuid = "ep-1", publishedDate = Date())
        whenever(upNextQueue.contains("ep-1")).thenReturn(true)

        assertEquals(listOf(APP_ACTION_UP_NEXT_REMOVE), provider.upNextCommands(episode))
    }

    @Test
    fun `upNextCommands offers nothing for the current episode`() {
        val episode = PodcastEpisode(uuid = "ep-1", publishedDate = Date())
        whenever(upNextQueue.isCurrentEpisode(episode)).thenReturn(true)
        whenever(upNextQueue.contains("ep-1")).thenReturn(true)

        assertEquals(emptyList<String>(), provider.upNextCommands(episode))
    }

    @Test
    fun `loadEpisodeItem rebuilds the row with its source and current Up Next actions`() = runTest {
        val podcast = Podcast(uuid = "pod-1", isSubscribed = true)
        val episode = PodcastEpisode(uuid = "ep-1", podcastUuid = podcast.uuid, publishedDate = Date(), title = "Episode")
        whenever(episodeManager.findEpisodeByUuid("ep-1")).thenReturn(episode)
        whenever(podcastManager.findPodcastByUuid("pod-1")).thenReturn(podcast)
        whenever(upNextQueue.contains("ep-1")).thenReturn(true)
        mockArtworkConfiguration()

        val item = provider.loadEpisodeItem("playlist-1#ep-1", RuntimeEnvironment.getApplication())

        assertEquals("playlist-1#ep-1", item?.mediaId)
        assertEquals(listOf(APP_ACTION_UP_NEXT_REMOVE), item?.mediaMetadata?.supportedCommands)
    }

    @Test
    fun `loadEpisodeItem returns null for an unknown episode`() = runTest {
        whenever(episodeManager.findEpisodeByUuid("missing")).thenReturn(null)

        assertNull(provider.loadEpisodeItem("pod-1#missing", RuntimeEnvironment.getApplication()))
    }

    private fun mockAutoShowPlayed(value: Boolean) {
        val mockAutoShowPlayed = mock<au.com.shiftyjelly.pocketcasts.preferences.UserSetting<Boolean>>()
        whenever(mockAutoShowPlayed.value).thenReturn(value)
        whenever(settings.autoShowPlayed).thenReturn(mockAutoShowPlayed)
    }

    private fun mockArtworkConfiguration() {
        val mockArtworkConfig = mock<au.com.shiftyjelly.pocketcasts.preferences.UserSetting<ArtworkConfiguration>>()
        whenever(mockArtworkConfig.value).thenReturn(ArtworkConfiguration(useEpisodeArtwork = false))
        whenever(settings.artworkConfiguration).thenReturn(mockArtworkConfig)
    }
}
