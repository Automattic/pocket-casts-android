package au.com.shiftyjelly.pocketcasts.repositories.sync.data

import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.models.type.EpisodePlayingStatus
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.EpisodeManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.PodcastManager
import com.google.protobuf.int32Value
import com.pocketcasts.service.api.syncUserEpisode
import java.util.Date
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class EpisodeSyncTest {

    private val episodeManager = mock<EpisodeManager>()
    private val playbackManager = mock<PlaybackManager>()
    private val episodeSync = EpisodeSync(
        episodeManager = episodeManager,
        podcastManager = mock<PodcastManager>(),
        playbackManager = playbackManager,
        settings = mock<Settings>(),
    )

    @Test
    fun `a known server playing status is applied`() = runTest {
        val episode = episode(EpisodePlayingStatus.NOT_PLAYED)
        whenever(episodeManager.findByUuids(any())).thenReturn(listOf(episode))

        episodeSync.processIncrementalResponse(listOf(serverEpisode(episode.uuid, playingStatus = 2)))

        assertEquals(EpisodePlayingStatus.IN_PROGRESS, episode.playingStatus)
        assertNull(episode.playingStatusModified)
    }

    @Test
    fun `a zero server playing status keeps the local status and its unsynced change`() = runTest {
        val episode = episode(EpisodePlayingStatus.COMPLETED, playingStatusModified = 1000L)
        whenever(episodeManager.findByUuids(any())).thenReturn(listOf(episode))

        episodeSync.processIncrementalResponse(listOf(serverEpisode(episode.uuid, playingStatus = 0)))

        assertEquals(EpisodePlayingStatus.COMPLETED, episode.playingStatus)
        assertEquals(1000L, episode.playingStatusModified)
    }

    @Test
    fun `a missing server playing status keeps the local status and its unsynced change`() = runTest {
        val episode = episode(EpisodePlayingStatus.COMPLETED, playingStatusModified = 1000L)
        whenever(episodeManager.findByUuids(any())).thenReturn(listOf(episode))

        episodeSync.processIncrementalResponse(listOf(serverEpisode(episode.uuid, playingStatus = null)))

        assertEquals(EpisodePlayingStatus.COMPLETED, episode.playingStatus)
        assertEquals(1000L, episode.playingStatusModified)
    }

    @Test
    fun `a known server playing status equal to the local one clears the unsynced change`() = runTest {
        val episode = episode(EpisodePlayingStatus.COMPLETED, playingStatusModified = 1000L)
        whenever(episodeManager.findByUuids(any())).thenReturn(listOf(episode))

        episodeSync.processIncrementalResponse(listOf(serverEpisode(episode.uuid, playingStatus = 3)))

        assertEquals(EpisodePlayingStatus.COMPLETED, episode.playingStatus)
        assertNull(episode.playingStatusModified)
    }

    @Test
    fun `an unknown server playing status keeps the local status and its unsynced change`() = runTest {
        val episode = episode(EpisodePlayingStatus.IN_PROGRESS, playingStatusModified = 1000L)
        whenever(episodeManager.findByUuids(any())).thenReturn(listOf(episode))

        episodeSync.processIncrementalResponse(listOf(serverEpisode(episode.uuid, playingStatus = 7)))

        assertEquals(EpisodePlayingStatus.IN_PROGRESS, episode.playingStatus)
        assertEquals(1000L, episode.playingStatusModified)
    }

    private fun episode(
        playingStatus: EpisodePlayingStatus,
        playingStatusModified: Long? = null,
    ) = PodcastEpisode(
        uuid = "episode-uuid",
        publishedDate = Date(),
        playingStatus = playingStatus,
        playingStatusModified = playingStatusModified,
    )

    private fun serverEpisode(uuid: String, playingStatus: Int?) = syncUserEpisode {
        this.uuid = uuid
        if (playingStatus != null) {
            this.playingStatus = int32Value { value = playingStatus }
        }
    }
}
