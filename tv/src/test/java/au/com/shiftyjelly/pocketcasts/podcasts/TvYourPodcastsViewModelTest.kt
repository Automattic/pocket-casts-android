package au.com.shiftyjelly.pocketcasts.podcasts

import app.cash.turbine.test
import au.com.shiftyjelly.pocketcasts.models.entity.Folder
import au.com.shiftyjelly.pocketcasts.models.entity.Podcast
import au.com.shiftyjelly.pocketcasts.models.to.FolderItem
import au.com.shiftyjelly.pocketcasts.models.type.PodcastsSortType
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.preferences.UserSetting
import au.com.shiftyjelly.pocketcasts.repositories.podcast.FolderManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.PodcastManager
import au.com.shiftyjelly.pocketcasts.sharedtest.MainCoroutineRule
import com.automattic.eventhorizon.EventHorizon
import com.automattic.eventhorizon.FolderShownEvent
import com.automattic.eventhorizon.FolderSortByChangedEvent
import com.automattic.eventhorizon.PodcastListBadgeType
import com.automattic.eventhorizon.PodcastListLayoutType
import com.automattic.eventhorizon.PodcastListSortType
import com.automattic.eventhorizon.PodcastsListDiscoverButtonTappedEvent
import com.automattic.eventhorizon.PodcastsListFolderTappedEvent
import com.automattic.eventhorizon.PodcastsListPodcastTappedEvent
import com.automattic.eventhorizon.PodcastsListShownEvent
import com.automattic.eventhorizon.PodcastsListSortOrderChangedEvent
import java.util.Date
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

@OptIn(ExperimentalCoroutinesApi::class)
class TvYourPodcastsViewModelTest {

    @get:Rule
    val coroutineRule = MainCoroutineRule()

    private val subscribed = MutableSharedFlow<List<Podcast>>(replay = 1)
    private val latestEpisode = MutableSharedFlow<List<Podcast>>(replay = 1)
    private val recentlyPlayed = MutableSharedFlow<List<Podcast>>(replay = 1)
    private val folders = MutableSharedFlow<List<Folder>>(replay = 1)
    private var homeFolder: List<FolderItem> = emptyList()
    private var folderPodcasts: Map<String, List<Podcast>> = emptyMap()
    private val podcastManager = mock<PodcastManager> {
        on { findSubscribedFlow() } doReturn subscribed
        on { observePodcastsSortedByLatestEpisode() } doReturn latestEpisode
        on { observePodcastsBySortedRecentlyPlayed() } doReturn recentlyPlayed
    }
    private val folderManager = mock<FolderManager> {
        on { observeFolders() } doReturn folders
        on { getHomeFolder() } doAnswer { homeFolder }
        on { findFolderPodcastsSorted(any()) } doAnswer { invocation ->
            folderPodcasts[invocation.getArgument<String>(0)].orEmpty()
        }
    }
    private val eventHorizon = mock<EventHorizon>()
    private val sortType = MutableStateFlow(PodcastsSortType.NAME_A_TO_Z)
    private val sortTypeSetting = mock<UserSetting<PodcastsSortType>> {
        on { flow } doReturn sortType
        on { value } doAnswer { sortType.value }
    }
    private val settings = mock<Settings> {
        on { podcastsSortType } doReturn sortTypeSetting
    }

    @Test
    fun `no podcasts or folders map to the empty state`() = runTest {
        val viewModel = createViewModel()

        viewModel.uiState.test {
            assertEquals(TvYourPodcastsUiState.Loading, awaitItem())

            folders.emit(emptyList())
            subscribed.emit(emptyList())

            assertEquals(TvYourPodcastsUiState.Empty, awaitItem())
        }
    }

    @Test
    fun `folders and podcasts are exposed in the home folder order`() = runTest {
        val viewModel = createViewModel()
        val zebra = podcastItem("Zebra Cast")
        val apple = podcastItem("Apple Cast")
        val theBeat = folderItem("The Beat")
        homeFolder = listOf(zebra, apple, theBeat)

        viewModel.uiState.test {
            assertEquals(TvYourPodcastsUiState.Loading, awaitItem())

            folders.emit(emptyList())
            subscribed.emit(listOf(Podcast(uuid = "any")))

            assertEquals(
                TvYourPodcastsUiState.Loaded(listOf(zebra, apple, theBeat), PodcastsSortType.NAME_A_TO_Z),
                awaitItem(),
            )
        }
    }

    @Test
    fun `the grid is re-queried when the folders change`() = runTest {
        val viewModel = createViewModel()
        val apple = podcastItem("Apple Cast")
        homeFolder = listOf(apple)

        viewModel.uiState.test {
            assertEquals(TvYourPodcastsUiState.Loading, awaitItem())

            folders.emit(emptyList())
            subscribed.emit(emptyList())
            assertEquals(TvYourPodcastsUiState.Loaded(listOf(apple), PodcastsSortType.NAME_A_TO_Z), awaitItem())

            val beat = podcastItem("Beat Cast")
            homeFolder = listOf(apple, beat)
            folders.emit(listOf(folderEntity("New Folder")))

            assertEquals(TvYourPodcastsUiState.Loaded(listOf(apple, beat), PodcastsSortType.NAME_A_TO_Z), awaitItem())
        }
    }

    @Test
    fun `following a new podcast adds it to the grid`() = runTest {
        val viewModel = createViewModel()
        val apple = podcastItem("Apple Cast")
        homeFolder = listOf(apple)

        viewModel.uiState.test {
            assertEquals(TvYourPodcastsUiState.Loading, awaitItem())

            folders.emit(emptyList())
            subscribed.emit(listOf(Podcast(uuid = "apple")))
            assertEquals(TvYourPodcastsUiState.Loaded(listOf(apple), PodcastsSortType.NAME_A_TO_Z), awaitItem())

            val beat = podcastItem("Beat Cast")
            homeFolder = listOf(apple, beat)
            subscribed.emit(listOf(Podcast(uuid = "apple"), Podcast(uuid = "beat")))

            assertEquals(TvYourPodcastsUiState.Loaded(listOf(apple, beat), PodcastsSortType.NAME_A_TO_Z), awaitItem())
        }
    }

    @Test
    fun `folder items are enriched with their cover podcasts`() = runTest {
        val viewModel = createViewModel()
        val tech = folderItem("Tech")
        homeFolder = listOf(tech)
        folderPodcasts = mapOf("Tech" to listOf(Podcast(uuid = "p1"), Podcast(uuid = "p2")))

        viewModel.uiState.test {
            assertEquals(TvYourPodcastsUiState.Loading, awaitItem())

            folders.emit(emptyList())
            subscribed.emit(emptyList())

            val loaded = awaitItem() as TvYourPodcastsUiState.Loaded
            val folder = loaded.items.single() as FolderItem.Folder
            assertEquals(listOf("p1", "p2"), folder.podcasts.map(Podcast::uuid))
        }
    }

    @Test
    fun `the grid is re-queried when the sort type changes`() = runTest {
        val viewModel = createViewModel()
        val apple = podcastItem("Apple Cast")
        val beat = podcastItem("Beat Cast")
        homeFolder = listOf(apple, beat)

        viewModel.uiState.test {
            assertEquals(TvYourPodcastsUiState.Loading, awaitItem())

            folders.emit(emptyList())
            subscribed.emit(emptyList())
            assertEquals(TvYourPodcastsUiState.Loaded(listOf(apple, beat), PodcastsSortType.NAME_A_TO_Z), awaitItem())

            homeFolder = listOf(beat, apple)
            sortType.value = PodcastsSortType.DATE_ADDED_NEWEST_TO_OLDEST

            assertEquals(
                TvYourPodcastsUiState.Loaded(listOf(beat, apple), PodcastsSortType.DATE_ADDED_NEWEST_TO_OLDEST),
                awaitItem(),
            )
        }
    }

    @Test
    fun `the grid is re-queried when a drag and drop reorder syncs`() = runTest {
        sortType.value = PodcastsSortType.DRAG_DROP
        val viewModel = createViewModel()
        val apple = podcastItem("Apple Cast")
        val beat = podcastItem("Beat Cast")
        homeFolder = listOf(apple, beat)

        viewModel.uiState.test {
            assertEquals(TvYourPodcastsUiState.Loading, awaitItem())

            folders.emit(emptyList())
            subscribed.emit(listOf(Podcast(uuid = "apple", sortPosition = 0), Podcast(uuid = "beat", sortPosition = 1)))
            assertEquals(TvYourPodcastsUiState.Loaded(listOf(apple, beat), PodcastsSortType.DRAG_DROP), awaitItem())

            homeFolder = listOf(beat, apple)
            subscribed.emit(listOf(Podcast(uuid = "apple", sortPosition = 1), Podcast(uuid = "beat", sortPosition = 0)))

            assertEquals(TvYourPodcastsUiState.Loaded(listOf(beat, apple), PodcastsSortType.DRAG_DROP), awaitItem())
        }
    }

    @Test
    fun `the grid is re-queried when playback reorders recently played podcasts`() = runTest {
        sortType.value = PodcastsSortType.RECENTLY_PLAYED
        val viewModel = createViewModel()
        val apple = podcastItem("Apple Cast")
        val beat = podcastItem("Beat Cast")
        homeFolder = listOf(apple, beat)

        viewModel.uiState.test {
            assertEquals(TvYourPodcastsUiState.Loading, awaitItem())

            folders.emit(emptyList())
            recentlyPlayed.emit(listOf(Podcast(uuid = "apple"), Podcast(uuid = "beat")))
            assertEquals(
                TvYourPodcastsUiState.Loaded(listOf(apple, beat), PodcastsSortType.RECENTLY_PLAYED),
                awaitItem(),
            )

            homeFolder = listOf(beat, apple)
            recentlyPlayed.emit(listOf(Podcast(uuid = "beat"), Podcast(uuid = "apple")))

            assertEquals(
                TvYourPodcastsUiState.Loaded(listOf(beat, apple), PodcastsSortType.RECENTLY_PLAYED),
                awaitItem(),
            )
        }
    }

    @Test
    fun `changing the sort type saves the setting and tracks it`() = runTest {
        createViewModel().changeSortType(PodcastsSortType.RECENTLY_PLAYED)

        verify(sortTypeSetting).set(PodcastsSortType.RECENTLY_PLAYED, updateModifiedAt = true)
        verify(eventHorizon).track(
            PodcastsListSortOrderChangedEvent(sortBy = PodcastListSortType.EpisodeRecentlyPlayed),
        )
    }

    @Test
    fun `selecting the current sort type does nothing`() = runTest {
        createViewModel().changeSortType(PodcastsSortType.NAME_A_TO_Z)

        verify(sortTypeSetting, never()).set(any(), any(), any(), any())
    }

    @Test
    fun `changing a folder sort type updates the folder and tracks it`() = runTest {
        createViewModel().changeFolderSortType("folder", PodcastsSortType.DRAG_DROP)

        verify(folderManager).updateSortType("folder", PodcastsSortType.DRAG_DROP)
        verify(eventHorizon).track(FolderSortByChangedEvent(sortOrder = PodcastListSortType.DragAndDrop))
    }

    @Test
    fun `tracks the podcasts list shown with counts`() = runTest {
        val items = listOf(podcastItem("a"), podcastItem("b"), folderItem("f"))

        createViewModel().trackPodcastsListShown(items)

        verify(eventHorizon).track(
            PodcastsListShownEvent(
                numberOfPodcasts = 2,
                numberOfFolders = 1,
                badgeType = PodcastListBadgeType.Off,
                layout = PodcastListLayoutType.LargeArtwork,
                sortOrder = PodcastListSortType.Name,
            ),
        )
    }

    @Test
    fun `tracks podcast and folder taps and the discover button`() = runTest {
        val viewModel = createViewModel()

        viewModel.trackPodcastTapped()
        viewModel.trackFolderTapped()
        viewModel.trackDiscoverButtonTapped()

        verify(eventHorizon).track(PodcastsListPodcastTappedEvent)
        verify(eventHorizon).track(PodcastsListFolderTappedEvent)
        verify(eventHorizon).track(PodcastsListDiscoverButtonTappedEvent)
    }

    @Test
    fun `tracks the folder shown with the folder sort order`() = runTest {
        createViewModel().trackFolderShown(numberOfPodcasts = 4, sortType = PodcastsSortType.EPISODE_DATE_NEWEST_TO_OLDEST)

        verify(eventHorizon).track(
            FolderShownEvent(numberOfPodcasts = 4, sortOrder = PodcastListSortType.EpisodeReleaseDate),
        )
    }

    private fun createViewModel() = TvYourPodcastsViewModel(
        podcastManager = podcastManager,
        folderManager = folderManager,
        settings = settings,
        eventHorizon = eventHorizon,
        defaultDispatcher = coroutineRule.testDispatcher,
    )

    private fun podcastItem(title: String) = FolderItem.Podcast(Podcast(uuid = title, title = title))

    private fun folderItem(name: String) = FolderItem.Folder(
        folder = folderEntity(name),
        podcasts = emptyList(),
    )

    private fun folderEntity(name: String) = Folder(
        uuid = name,
        name = name,
        color = 0,
        addedDate = Date(0),
        sortPosition = 0,
        podcastsSortType = PodcastsSortType.NAME_A_TO_Z,
        deleted = false,
        syncModified = 0,
    )
}
