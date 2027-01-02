package au.com.shiftyjelly.pocketcasts.playlists.smart

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import au.com.shiftyjelly.pocketcasts.analytics.SourceView
import au.com.shiftyjelly.pocketcasts.compose.text.SearchFieldState
import au.com.shiftyjelly.pocketcasts.coroutines.flow.combine
import au.com.shiftyjelly.pocketcasts.models.entity.Podcast
import au.com.shiftyjelly.pocketcasts.models.to.PlaylistEpisode
import au.com.shiftyjelly.pocketcasts.models.type.SmartRules.DownloadStatusRule
import au.com.shiftyjelly.pocketcasts.models.type.SmartRules.MediaTypeRule
import au.com.shiftyjelly.pocketcasts.models.type.SmartRules.ReleaseDateRule
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.preferences.model.ArtworkConfiguration.Element
import au.com.shiftyjelly.pocketcasts.repositories.playlist.PlaylistManager
import com.automattic.eventhorizon.EventHorizon
import com.automattic.eventhorizon.FilterUpdatedEvent
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel(assistedFactory = EditRulesViewModel.Factory::class)
class EditRulesViewModel @AssistedInject constructor(
    private val playlistManager: PlaylistManager,
    rulesEditorFactory: SmartRulesEditor.Factory,
    settings: Settings,
    private val eventHorizon: EventHorizon,
    @Assisted private val playlistUuid: String,
) : ViewModel() {
    private var rulesEditor: SmartRulesEditor? = null

    val podcastSearchState = SearchFieldState()

    private val areSmartRulesEditedFlow = MutableStateFlow(false)

    val uiState = flow {
        val playlist = playlistManager.smartPlaylistFlow(playlistUuid).first()
        if (playlist != null) {
            val smartRules = playlist.smartRules
            val editor = rulesEditorFactory.create(
                scope = viewModelScope,
                initialBuilder = RulesBuilder.Empty.applyRules(smartRules),
                initialAppliedRules = AppliedRules(
                    episodeStatus = smartRules.episodeStatus,
                    downloadStatus = smartRules.downloadStatus,
                    mediaType = smartRules.mediaType,
                    releaseDate = smartRules.releaseDate,
                    starred = smartRules.starred,
                    podcasts = smartRules.podcasts,
                    episodeDuration = smartRules.episodeDuration,
                ),
                sortType = playlist.settings.sortType,
                podcastSearchState = podcastSearchState,
            )
            rulesEditor = editor

            // Add a small delay to prevent rendering all data while the bottom sheet is still animating in
            delay(350)
            emitAll(
                combine(
                    editor.rulesFlow,
                    editor.builderFlow,
                    editor.followedPodcasts,
                    combine(editor.followedPodcastUuids, editor.selectedPodcastCount, ::Pair),
                    editor.smartEpisodes,
                    editor.smartStarredEpisodes,
                    editor.starredEpisodeCount,
                    settings.artworkConfiguration.flow.map { it.useEpisodeArtwork(Element.Filters) },
                    areSmartRulesEditedFlow,
                ) { rules, builder, podcasts, (podcastUuids, podcastCount), episodes, smartEpisodes, episodeCount, showEpisodeArtwork, areSmartRulesEdited ->
                    UiState(
                        playlistTitle = playlist.title,
                        appliedRules = rules,
                        rulesBuilder = builder,
                        followedPodcasts = podcasts,
                        followedPodcastUuids = podcastUuids,
                        selectedPodcastCount = podcastCount,
                        smartEpisodes = episodes,
                        smartStarredEpisodes = smartEpisodes,
                        starredEpisodeCount = episodeCount,
                        useEpisodeArtwork = showEpisodeArtwork,
                        areSmartRulesEdited = areSmartRulesEdited,
                    )
                },
            )
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, initialValue = null)

    fun applyRule(type: RuleType) {
        rulesEditor?.applyRule(type)
        areSmartRulesEditedFlow.value = true
        viewModelScope.launch {
            withContext(NonCancellable) {
                val smartRules = uiState.value?.appliedRules?.toSmartRules()
                if (smartRules != null) {
                    playlistManager.updateSmartRules(playlistUuid, smartRules)
                    trackRulesUpdated(type)
                }
            }
        }
    }

    fun useAllPodcasts(shouldUse: Boolean) {
        rulesEditor?.useAllPodcasts(shouldUse)
    }

    fun selectPodcast(uuid: String) {
        rulesEditor?.selectPodcast(uuid)
    }

    fun deselectPodcast(uuid: String) {
        rulesEditor?.deselectPodcast(uuid)
    }

    fun selectAllPodcasts() {
        rulesEditor?.selectAllPodcasts()
    }

    fun deselectAllPodcasts() {
        rulesEditor?.deselectAllPodcasts()
    }

    fun useUnplayedEpisodes(shouldUse: Boolean) {
        rulesEditor?.useUnplayedEpisodes(shouldUse)
    }

    fun useInProgressEpisodes(shouldUse: Boolean) {
        rulesEditor?.useInProgressEpisodes(shouldUse)
    }

    fun useCompletedEpisodes(shouldUse: Boolean) {
        rulesEditor?.useCompletedEpisodes(shouldUse)
    }

    fun useReleaseDate(rule: ReleaseDateRule) {
        rulesEditor?.useReleaseDate(rule)
    }

    fun useConstrainedDuration(shouldUse: Boolean) {
        rulesEditor?.useConstrainedDuration(shouldUse)
    }

    fun decrementMinDuration() {
        rulesEditor?.decrementMinDuration()
    }

    fun incrementMinDuration() {
        rulesEditor?.incrementMinDuration()
    }

    fun decrementMaxDuration() {
        rulesEditor?.decrementMaxDuration()
    }

    fun incrementMaxDuration() {
        rulesEditor?.incrementMaxDuration()
    }

    fun useDownloadStatus(rule: DownloadStatusRule) {
        rulesEditor?.useDownloadStatus(rule)
    }

    fun useMediaType(rule: MediaTypeRule) {
        rulesEditor?.useMediaType(rule)
    }

    fun useStarredEpisodes(shouldUse: Boolean) {
        rulesEditor?.useStarredEpisodes(shouldUse)
    }

    fun clearTransientRules() {
        rulesEditor?.clearTransientRules()
    }

    fun trackRulesUpdated(type: RuleType) {
        eventHorizon.track(
            FilterUpdatedEvent(
                group = type.analyticsValue,
                source = SourceView.FILTERS.analyticsValue,
            ),
        )
    }

    data class UiState(
        val playlistTitle: String,
        val appliedRules: AppliedRules,
        val rulesBuilder: RulesBuilder,
        val followedPodcasts: List<Podcast>,
        val followedPodcastUuids: Set<String>,
        val selectedPodcastCount: Int,
        val smartEpisodes: List<PlaylistEpisode.Available>,
        val smartStarredEpisodes: List<PlaylistEpisode.Available>,
        val starredEpisodeCount: Int,
        val useEpisodeArtwork: Boolean,
        val areSmartRulesEdited: Boolean,
    )

    @AssistedFactory
    interface Factory {
        fun create(playlistUuid: String): EditRulesViewModel
    }
}
