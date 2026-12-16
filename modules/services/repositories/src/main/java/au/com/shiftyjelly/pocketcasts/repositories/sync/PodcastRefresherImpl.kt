package au.com.shiftyjelly.pocketcasts.repositories.sync

import android.os.SystemClock
import au.com.shiftyjelly.pocketcasts.analytics.SourceView
import au.com.shiftyjelly.pocketcasts.models.db.AppDatabase
import au.com.shiftyjelly.pocketcasts.models.entity.Podcast
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.models.type.EpisodeDownloadStatus
import au.com.shiftyjelly.pocketcasts.models.type.EpisodePlayingStatus
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.EpisodeManager
import au.com.shiftyjelly.pocketcasts.servers.podcast.PodcastCacheServiceManager
import au.com.shiftyjelly.pocketcasts.utils.DateUtil
import au.com.shiftyjelly.pocketcasts.utils.log.LogBuffer
import com.automattic.android.tracks.crashlogging.CrashLogging
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject

class PodcastRefresherImpl @Inject constructor(
    private val episodeManager: EpisodeManager,
    private val appDatabase: AppDatabase,
    private val cacheServiceManager: PodcastCacheServiceManager,
    private val crashLogging: CrashLogging,
) : PodcastRefresher {
    private val playlistDao = appDatabase.playlistDao()
    private val alternateEnclosureDao = appDatabase.alternateEnclosureDao()

    override suspend fun refreshPodcast(existingPodcast: Podcast, playbackManager: PlaybackManager) {
        try {
            val podcastResponse = cacheServiceManager.getPodcastResponse(existingPodcast.uuid)
            val updatedPodcast = podcastResponse.body()?.toPodcast()

            if (updatedPodcast == null) {
                LogBuffer.e(LogBuffer.TAG_BACKGROUND_TASKS, "Refreshing podcast ${existingPodcast.uuid} not required as no response")
                return
            }

            val startTime = SystemClock.elapsedRealtime()

            val existingEpisodes = episodeManager.findEpisodesByPodcastOrderedByPublishDate(existingPodcast)
            val mostRecentEpisode = existingEpisodes.firstOrNull()
            val insertEpisodes = mutableListOf<PodcastEpisode>()
            // Episodes that end up persisted (updated or inserted) whose alternate enclosures we should store.
            val persistedEpisodes = mutableListOf<PodcastEpisode>()
            updatedPodcast.episodes.forEach { newEpisode ->
                val existingEpisode = existingEpisodes.find { it.uuid == newEpisode.uuid }
                if (existingEpisode != null) {
                    val originalEpisode = existingEpisode.copy()
                    existingEpisode.title = newEpisode.title
                    existingEpisode.downloadUrl = newEpisode.downloadUrl
                    existingEpisode.fileType = newEpisode.fileType
                    // after downloading an episode use file size instead of the feed XML size
                    if (newEpisode.sizeInBytes > 0 && !existingEpisode.isDownloaded) {
                        existingEpisode.sizeInBytes = newEpisode.sizeInBytes
                    }
                    if (newEpisode.duration != 0.0) {
                        existingEpisode.duration = newEpisode.duration
                    }
                    existingEpisode.publishedDate = newEpisode.publishedDate
                    existingEpisode.season = newEpisode.season
                    existingEpisode.number = newEpisode.number
                    existingEpisode.type = newEpisode.type
                    existingEpisode.hasGeneratedTranscript = newEpisode.hasGeneratedTranscript
                    // only update the db if the fields have changed
                    if (originalEpisode != existingEpisode) {
                        episodeManager.update(existingEpisode)
                    }
                    persistedEpisodes.add(newEpisode)
                } else {
                    // don't add anything newer than the latest episode so it runs through the refresh logic (auto download, auto add to Up Next etc
                    if (!existingPodcast.isSubscribed || (mostRecentEpisode != null && newEpisode.publishedDate.before(mostRecentEpisode.publishedDate))) {
                        newEpisode.podcastUuid = existingPodcast.uuid
                        newEpisode.downloadStatus = EpisodeDownloadStatus.DownloadNotRequested
                        newEpisode.playingStatus = EpisodePlayingStatus.NOT_PLAYED

                        // for podcast you're subscribed to, if we find episodes older than a week, we add them in as archived so they don't flood your filters, etc
                        val newEpisodeIs7DaysOld = if (mostRecentEpisode != null) {
                            DateUtil.daysBetweenTwoDates(newEpisode.publishedDate, mostRecentEpisode.publishedDate) >= 7
                        } else {
                            true
                        }
                        newEpisode.isArchived = existingPodcast.isSubscribed && newEpisodeIs7DaysOld

                        newEpisode.archivedModified = Date().time
                        newEpisode.lastArchiveInteraction = Date().time
                        // give it an old added date so it doesn't trigger a new episode notification
                        newEpisode.addedDate = existingPodcast.addedDate ?: Date()
                        existingPodcast.addEpisode(newEpisode)
                        insertEpisodes.add(newEpisode)
                        persistedEpisodes.add(newEpisode)
                    }
                }
            }
            if (insertEpisodes.isNotEmpty()) {
                episodeManager.add(
                    episodes = insertEpisodes,
                    podcastUuid = existingPodcast.uuid,
                    downloadMetaData = false,
                )
            }
            // Store alternate enclosures once the episode rows exist (the table has a cascading FK on episode_uuid).
            // Only rewrite when they actually changed so an unchanged feed doesn't churn delete+insert every refresh.
            persistedEpisodes.forEach { episode ->
                val incoming = episode.alternateEnclosures
                if (incoming.isNotEmpty()) {
                    val stored = alternateEnclosureDao.findByEpisodeUuid(episode.uuid).map { it.copy(id = 0) }
                    if (stored != incoming) {
                        alternateEnclosureDao.replaceForEpisode(episode.uuid, incoming)
                    }
                }
            }

            val twoWeeksAgo = Calendar.getInstance()
                .apply { add(Calendar.DAY_OF_MONTH, -14) }
                .time
            val episodesInPlaylists = playlistDao.getEpisodesAddedToManualPlaylists()
            val episodesToDelete = existingEpisodes
                .map(PodcastEpisode::uuid)
                .subtract(updatedPodcast.episodes.mapTo(mutableSetOf(), PodcastEpisode::uuid))
                .mapNotNull { uuid -> existingEpisodes.find { it.uuid == uuid } }
                .filter {
                    it.addedDate.before(twoWeeksAgo) && episodeManager.episodeCanBeCleanedUp(it, playbackManager) && it.uuid !in episodesInPlaylists
                }
            if (episodesToDelete.isNotEmpty()) {
                episodeManager.deleteAllEpisodes(episodesToDelete, SourceView.UNKNOWN)
            }

            updatePodcastIfRequired(existingPodcast, updatedPodcast)

            LogBuffer.i(LogBuffer.TAG_BACKGROUND_TASKS, "Refreshing podcast ${existingPodcast.uuid} - ${String.format(Locale.ENGLISH, "%d ms", SystemClock.elapsedRealtime() - startTime)}")
        } catch (e: Exception) {
            LogBuffer.e(LogBuffer.TAG_BACKGROUND_TASKS, e, "Error refreshing podcast ${existingPodcast.uuid} in background")
            crashLogging.sendReport(e)
        }
    }

    internal suspend fun updatePodcastIfRequired(existingPodcast: Podcast, updatedPodcast: Podcast) {
        if (existingPodcast.title != updatedPodcast.title ||
            existingPodcast.author != updatedPodcast.author ||
            existingPodcast.podcastCategory != updatedPodcast.podcastCategory ||
            existingPodcast.podcastDescription != updatedPodcast.podcastDescription ||
            existingPodcast.estimatedNextEpisode != updatedPodcast.estimatedNextEpisode ||
            existingPodcast.episodeFrequency != updatedPodcast.episodeFrequency ||
            existingPodcast.refreshAvailable != updatedPodcast.refreshAvailable ||
            existingPodcast.fundingUrl != updatedPodcast.fundingUrl ||
            existingPodcast.explicit != updatedPodcast.explicit ||
            existingPodcast.webFeed != updatedPodcast.webFeed ||
            existingPodcast.networkListId != updatedPodcast.networkListId ||
            existingPodcast.podcastUrl != updatedPodcast.podcastUrl ||
            existingPodcast.isPrivate != updatedPodcast.isPrivate
        ) {
            LogBuffer.i(LogBuffer.TAG_BACKGROUND_TASKS, "Refresh required update for podcast ${existingPodcast.uuid}")
            appDatabase.podcastDao().updateRefresh(
                uuid = existingPodcast.uuid,
                title = updatedPodcast.title,
                author = updatedPodcast.author,
                podcastCategory = updatedPodcast.podcastCategory,
                podcastDescription = updatedPodcast.podcastDescription,
                estimatedNextEpisode = updatedPodcast.estimatedNextEpisode,
                episodeFrequency = updatedPodcast.episodeFrequency,
                refreshAvailable = updatedPodcast.refreshAvailable,
                fundingUrl = updatedPodcast.fundingUrl,
                explicit = updatedPodcast.explicit,
                webFeed = updatedPodcast.webFeed,
                networkListId = updatedPodcast.networkListId,
                podcastUrl = updatedPodcast.podcastUrl,
                isPrivate = updatedPodcast.isPrivate,
            )
        }
    }
}
