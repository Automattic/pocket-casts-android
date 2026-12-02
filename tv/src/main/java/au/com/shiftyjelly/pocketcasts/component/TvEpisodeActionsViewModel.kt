package au.com.shiftyjelly.pocketcasts.component

import androidx.lifecycle.ViewModel
import au.com.shiftyjelly.pocketcasts.analytics.SourceView
import au.com.shiftyjelly.pocketcasts.coroutines.di.ApplicationScope
import au.com.shiftyjelly.pocketcasts.models.entity.BaseEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.repositories.di.IoDispatcher
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.EpisodeManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.PodcastManager
import com.automattic.eventhorizon.EpisodeActionsShownEvent
import com.automattic.eventhorizon.EpisodeArchivedEvent
import com.automattic.eventhorizon.EpisodeMarkedAsPlayedEvent
import com.automattic.eventhorizon.EpisodeMarkedAsUnplayedEvent
import com.automattic.eventhorizon.EpisodeUnarchivedEvent
import com.automattic.eventhorizon.EpisodeViewSourceType
import com.automattic.eventhorizon.EventHorizon
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import timber.log.Timber

enum class TvEpisodeActionContext(val source: SourceView, val episodeViewSource: EpisodeViewSourceType) {
    PodcastDetails(SourceView.PODCAST_SCREEN, EpisodeViewSourceType.PodcastScreen),
    SearchResults(SourceView.SEARCH_RESULTS, EpisodeViewSourceType.Search),
    Playlist(SourceView.FILTERS, EpisodeViewSourceType.Filters),
    UpNext(SourceView.UP_NEXT, EpisodeViewSourceType.UpNext),
    NowPlaying(SourceView.PLAYER, EpisodeViewSourceType.NowPlaying),
    Starred(SourceView.STARRED, EpisodeViewSourceType.Starred),
    ListeningHistory(SourceView.LISTENING_HISTORY, EpisodeViewSourceType.ListeningHistory),
    Files(SourceView.FILES, EpisodeViewSourceType.Files),
}

interface TvEpisodeActions {
    fun play(episode: BaseEpisode, source: SourceView)
    fun playNext(episode: BaseEpisode, source: SourceView)
    fun playLast(episode: BaseEpisode, source: SourceView)
    fun markAsPlayed(episode: BaseEpisode, source: SourceView)
    fun markAsUnplayed(episode: BaseEpisode, source: SourceView)
    fun archive(episode: BaseEpisode, source: SourceView)
    fun unarchive(episode: BaseEpisode, source: SourceView)
    fun removeFromUpNext(episode: BaseEpisode, source: SourceView)
    fun trackActionsShown(source: EpisodeViewSourceType)
}

@HiltViewModel
class TvEpisodeActionsViewModel @Inject constructor(
    private val episodeManager: EpisodeManager,
    private val playbackManager: PlaybackManager,
    private val podcastManager: PodcastManager,
    private val eventHorizon: EventHorizon,
    @ApplicationScope private val applicationScope: CoroutineScope,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel(),
    TvEpisodeActions {

    override fun play(episode: BaseEpisode, source: SourceView) = launchWrite {
        playbackManager.playNowSuspend(episode = episode, sourceView = source)
    }

    override fun playNext(episode: BaseEpisode, source: SourceView) = launchWrite {
        playbackManager.playNext(episode = episode, source = source)
    }

    override fun playLast(episode: BaseEpisode, source: SourceView) = launchWrite {
        playbackManager.playLast(episode = episode, source = source)
    }

    override fun markAsPlayed(episode: BaseEpisode, source: SourceView) = launchWrite {
        episodeManager.markAsPlayedBlocking(episode, playbackManager, podcastManager)
        eventHorizon.track(EpisodeMarkedAsPlayedEvent(source = source.analyticsValue, episodeUuid = episode.uuid))
    }

    override fun markAsUnplayed(episode: BaseEpisode, source: SourceView) = launchWrite {
        episodeManager.markAsNotPlayedBlocking(episode)
        eventHorizon.track(EpisodeMarkedAsUnplayedEvent(source = source.analyticsValue, episodeUuid = episode.uuid))
    }

    override fun archive(episode: BaseEpisode, source: SourceView) = launchWrite {
        // Only podcast episodes can be archived; uploaded files have no archive state to change.
        if (episode !is PodcastEpisode) return@launchWrite
        episodeManager.archiveBlocking(episode, playbackManager)
        eventHorizon.track(EpisodeArchivedEvent(source = source.analyticsValue, episodeUuid = episode.uuid))
    }

    override fun unarchive(episode: BaseEpisode, source: SourceView) = launchWrite {
        episodeManager.unarchiveBlocking(episode)
        eventHorizon.track(EpisodeUnarchivedEvent(source = source.analyticsValue, episodeUuid = episode.uuid))
    }

    override fun removeFromUpNext(episode: BaseEpisode, source: SourceView) {
        playbackManager.removeEpisode(episodeToRemove = episode, source = source)
    }

    override fun trackActionsShown(source: EpisodeViewSourceType) {
        eventHorizon.track(EpisodeActionsShownEvent(source = source))
    }

    private fun launchWrite(block: suspend () -> Unit) {
        applicationScope.launch(ioDispatcher) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "TV episode action failed")
            }
        }
    }
}
