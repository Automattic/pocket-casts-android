package au.com.shiftyjelly.pocketcasts.podcasts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import au.com.shiftyjelly.pocketcasts.models.entity.Podcast
import au.com.shiftyjelly.pocketcasts.models.to.FolderItem
import au.com.shiftyjelly.pocketcasts.models.type.PodcastsSortType
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.repositories.di.DefaultDispatcher
import au.com.shiftyjelly.pocketcasts.repositories.podcast.FolderManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.PodcastManager
import com.automattic.eventhorizon.EventHorizon
import com.automattic.eventhorizon.FolderShownEvent
import com.automattic.eventhorizon.FolderSortByChangedEvent
import com.automattic.eventhorizon.PodcastListBadgeType
import com.automattic.eventhorizon.PodcastListLayoutType
import com.automattic.eventhorizon.PodcastsListDiscoverButtonTappedEvent
import com.automattic.eventhorizon.PodcastsListFolderTappedEvent
import com.automattic.eventhorizon.PodcastsListPodcastTappedEvent
import com.automattic.eventhorizon.PodcastsListShownEvent
import com.automattic.eventhorizon.PodcastsListSortOrderChangedEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TvYourPodcastsViewModel @Inject constructor(
    private val podcastManager: PodcastManager,
    private val folderManager: FolderManager,
    private val settings: Settings,
    private val eventHorizon: EventHorizon,
    @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
) : ViewModel() {

    val uiState: StateFlow<TvYourPodcastsUiState> = combine(
        folderManager.observeFolders(),
        settings.podcastsSortType.flow.flatMapLatest { sortType ->
            when (sortType) {
                PodcastsSortType.RECENTLY_PLAYED -> podcastManager.observePodcastsBySortedRecentlyPlayed()
                PodcastsSortType.EPISODE_DATE_NEWEST_TO_OLDEST -> podcastManager.observePodcastsSortedByLatestEpisode()
                else -> podcastManager.findSubscribedFlow()
            }
        },
        settings.podcastsSortType.flow,
    ) { folders, podcasts, sortType -> Triple(folders, podcasts, sortType) }
        .distinctUntilChanged()
        .mapLatest { (_, _, sortType) ->
            // The home folder is ordered by the podcasts sort setting.
            val items = folderManager.getHomeFolder()
                .map { item ->
                    when (item) {
                        is FolderItem.Folder -> item.copy(podcasts = folderManager.findFolderPodcastsSorted(item.folder.uuid))
                        is FolderItem.Podcast -> item
                    }
                }
            if (items.isEmpty()) {
                TvYourPodcastsUiState.Empty
            } else {
                TvYourPodcastsUiState.Loaded(items, sortType)
            }
        }
        .flowOn(defaultDispatcher)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(stopTimeout = 300.milliseconds),
            TvYourPodcastsUiState.Loading,
        )

    suspend fun folderPodcasts(folderUuid: String): List<Podcast> {
        return folderManager.findFolderPodcastsSorted(folderUuid)
    }

    fun changeSortType(sortType: PodcastsSortType) {
        if (sortType == settings.podcastsSortType.value) return
        settings.podcastsSortType.set(sortType, updateModifiedAt = true)
        eventHorizon.track(PodcastsListSortOrderChangedEvent(sortBy = sortType.analyticsValue))
    }

    suspend fun changeFolderSortType(folderUuid: String, sortType: PodcastsSortType) {
        eventHorizon.track(FolderSortByChangedEvent(sortOrder = sortType.analyticsValue))
        folderManager.updateSortType(folderUuid = folderUuid, podcastsSortType = sortType)
    }

    fun trackPodcastsListShown(items: List<FolderItem>) {
        eventHorizon.track(
            PodcastsListShownEvent(
                numberOfPodcasts = items.count { it is FolderItem.Podcast }.toLong(),
                numberOfFolders = items.count { it is FolderItem.Folder }.toLong(),
                badgeType = PodcastListBadgeType.Off,
                layout = PodcastListLayoutType.LargeArtwork,
                sortOrder = settings.podcastsSortType.value.analyticsValue,
            ),
        )
    }

    fun trackPodcastTapped() {
        eventHorizon.track(PodcastsListPodcastTappedEvent)
    }

    fun trackFolderTapped() {
        eventHorizon.track(PodcastsListFolderTappedEvent)
    }

    fun trackDiscoverButtonTapped() {
        eventHorizon.track(PodcastsListDiscoverButtonTappedEvent)
    }

    fun trackFolderShown(numberOfPodcasts: Int, sortType: PodcastsSortType) {
        eventHorizon.track(
            FolderShownEvent(
                numberOfPodcasts = numberOfPodcasts.toLong(),
                sortOrder = sortType.analyticsValue,
            ),
        )
    }
}

sealed interface TvYourPodcastsUiState {
    data object Loading : TvYourPodcastsUiState

    data object Empty : TvYourPodcastsUiState

    data class Loaded(
        val items: List<FolderItem>,
        val sortType: PodcastsSortType,
    ) : TvYourPodcastsUiState
}
