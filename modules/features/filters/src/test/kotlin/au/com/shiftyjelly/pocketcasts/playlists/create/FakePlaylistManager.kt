package au.com.shiftyjelly.pocketcasts.playlists.create

import app.cash.turbine.Turbine
import au.com.shiftyjelly.pocketcasts.models.entity.ManualPlaylistEpisodeSource
import au.com.shiftyjelly.pocketcasts.models.entity.ManualPlaylistPodcastSource
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.models.to.PlaylistEpisode
import au.com.shiftyjelly.pocketcasts.models.to.PlaylistEpisodeMetadata
import au.com.shiftyjelly.pocketcasts.models.to.PlaylistPreviewForEpisode
import au.com.shiftyjelly.pocketcasts.models.type.PlaylistEpisodeSortType
import au.com.shiftyjelly.pocketcasts.models.type.SmartRules
import au.com.shiftyjelly.pocketcasts.repositories.playlist.ManualPlaylist
import au.com.shiftyjelly.pocketcasts.repositories.playlist.Playlist
import au.com.shiftyjelly.pocketcasts.repositories.playlist.PlaylistManager
import au.com.shiftyjelly.pocketcasts.repositories.playlist.PlaylistPreview
import au.com.shiftyjelly.pocketcasts.repositories.playlist.SmartPlaylist
import au.com.shiftyjelly.pocketcasts.repositories.playlist.SmartPlaylistDraft
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class FakePlaylistManager : PlaylistManager {
    val playlistPreviews = MutableStateFlow(emptyList<PlaylistPreview>())
    override fun playlistPreviewsFlow(): Flow<List<PlaylistPreview>> {
        return playlistPreviews.asStateFlow()
    }

    override suspend fun findPlaylistPreview(playlistUuid: String): PlaylistPreview? {
        return null
    }

    override suspend fun getAutoPlayEpisodes(playlistUuid: String, currentEpisodeUuid: String?): List<PodcastEpisode> {
        return emptyList()
    }

    override suspend fun getAutoDownloadPlaylists(): List<Playlist> {
        return emptyList()
    }

    override fun getArtworkUuidsFlow(playlistUuid: String): StateFlow<List<String>?> {
        return MutableStateFlow(null)
    }

    override fun getEpisodeCountFlow(playlistUuid: String): StateFlow<Int?> {
        return MutableStateFlow(null)
    }

    override suspend fun refreshArtworkUuids(playlistUuid: String) = Unit

    override suspend fun refreshEpisodeCount(playlistUuid: String) = Unit

    override suspend fun sortPlaylists(sortedUuids: List<String>) = Unit

    override suspend fun updateName(uuid: String, name: String) = Unit

    override suspend fun updateSortType(uuid: String, type: PlaylistEpisodeSortType) = Unit

    override suspend fun updateAutoDownload(uuids: Collection<String>, isEnabled: Boolean) = Unit

    override suspend fun updateAutoDownloadLimit(uuid: String, limit: Int) = Unit

    override suspend fun toggleShowArchived(uuid: String) = Unit

    override suspend fun deletePlaylist(uuid: String) = Unit

    val createSmartPlaylistTurbine = Turbine<SmartPlaylistDraft>(name = "createSmartPlaylistTurbine")
    override suspend fun createSmartPlaylist(draft: SmartPlaylistDraft): String {
        createSmartPlaylistTurbine.add(draft)
        return UUID.randomUUID().toString()
    }

    val smartPlaylist = MutableStateFlow<SmartPlaylist?>(null)
    override fun smartPlaylistFlow(uuid: String, searchTerm: String?, includeArchived: Boolean): Flow<SmartPlaylist?> {
        return smartPlaylist
    }

    val smartEpisodes = MutableStateFlow(emptyList<PlaylistEpisode.Available>())
    override fun smartEpisodesFlow(
        rules: SmartRules,
        sortType: PlaylistEpisodeSortType,
        searchTerm: String?,
        includeArchived: Boolean,
    ): Flow<List<PlaylistEpisode.Available>> {
        return smartEpisodes
    }

    val smartEpisodesMetadata = MutableStateFlow(PlaylistEpisodeMetadata.Empty)
    override fun smartEpisodesMetadataFlow(rules: SmartRules): Flow<PlaylistEpisodeMetadata> {
        return smartEpisodesMetadata
    }

    override suspend fun updateSmartRules(uuidToRulesMap: Map<String, SmartRules>) = Unit

    val createManualPlaylistTurbine = Turbine<String>(name = "createManualPlaylistTurbine")
    override suspend fun createManualPlaylist(name: String): String {
        createManualPlaylistTurbine.add(name)
        return UUID.randomUUID().toString()
    }

    override suspend fun createManualPlaylistWithEpisodes(name: String, episodes: List<PodcastEpisode>): String {
        return ""
    }

    val manualPlaylist = MutableStateFlow<ManualPlaylist?>(null)
    override fun manualPlaylistFlow(uuid: String, searchTerm: String?, includeArchived: Boolean): Flow<ManualPlaylist?> {
        return manualPlaylist
    }

    val playlistPreviewsForEpisode = MutableStateFlow(emptyList<PlaylistPreviewForEpisode>())

    override fun playlistPreviewsForEpisodeFlow(searchTerm: String?): Flow<List<PlaylistPreviewForEpisode>> {
        return playlistPreviewsForEpisode.map { previews ->
            if (searchTerm.isNullOrBlank()) {
                previews
            } else {
                previews.filter { preview -> preview.title.contains(searchTerm, ignoreCase = true) }
            }
        }
    }

    override suspend fun getManualEpisodeSources(searchTerm: String?): List<ManualPlaylistEpisodeSource> {
        return emptyList()
    }

    override suspend fun getManualEpisodeSourcesForFolder(folderUuid: String, searchTerm: String?): List<ManualPlaylistPodcastSource> {
        return emptyList()
    }

    override fun notAddedManualEpisodesFlow(playlistUuid: String, podcastUuid: String, searchTerm: String?): Flow<List<PodcastEpisode>> {
        return flowOf(emptyList())
    }

    val addManualEpisodeTurbine = Turbine<Pair<String, String>>(name = "addManualEpisodeTurbine")
    override suspend fun addManualEpisodes(playlistUuid: String, episodeUuids: List<String>): Boolean {
        for (episodeUuid in episodeUuids) {
            addManualEpisodeTurbine.add(playlistUuid to episodeUuid)
        }
        return true
    }

    override suspend fun sortManualEpisodes(playlistUuid: String, episodeUuids: List<String>) = Unit

    val deleteManualEpisodeTurbine = Turbine<Pair<String, String>>(name = "deleteManualEpisodeTurbine")
    override suspend fun deleteManualEpisodes(playlistUuid: String, episodeUuids: Collection<String>) {
        for (episodeUuid in episodeUuids) {
            deleteManualEpisodeTurbine.add(playlistUuid to episodeUuid)
        }
    }
}
