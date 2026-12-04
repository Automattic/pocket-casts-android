package au.com.shiftyjelly.pocketcasts.files

import app.cash.turbine.test
import au.com.shiftyjelly.pocketcasts.analytics.SourceView
import au.com.shiftyjelly.pocketcasts.models.entity.UserEpisode
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.preferences.UserSetting
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.UserEpisodeManager
import au.com.shiftyjelly.pocketcasts.sharedtest.MainCoroutineRule
import com.automattic.eventhorizon.EventHorizon
import com.automattic.eventhorizon.UploadedFilesShownEvent
import com.automattic.eventhorizon.UploadedFilesSortByChangedEvent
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
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyBlocking

@OptIn(ExperimentalCoroutinesApi::class)
class TvFilesViewModelTest {

    @get:Rule
    val coroutineRule = MainCoroutineRule()

    private val sortOrderFlow = MutableStateFlow(Settings.CloudSortOrder.NEWEST_OLDEST)
    private val sortOrderSetting = mock<UserSetting<Settings.CloudSortOrder>> {
        on { flow } doReturn sortOrderFlow
        on { value } doAnswer { sortOrderFlow.value }
        on { set(any(), any(), any(), any()) } doAnswer {
            sortOrderFlow.value = it.getArgument(0)
            Unit
        }
    }
    private val settings = mock<Settings> {
        on { cloudSortOrder } doReturn sortOrderSetting
    }
    private val filesBySortOrder = Settings.CloudSortOrder.entries.associateWith {
        MutableSharedFlow<List<UserEpisode>>(replay = 1)
    }
    private val userEpisodeManager = mock<UserEpisodeManager> {
        on { userEpisodesSortedFlow(any()) } doAnswer { filesBySortOrder.getValue(it.getArgument(0)) }
    }
    private val playbackManager = mock<PlaybackManager>()
    private val eventHorizon = mock<EventHorizon>()

    @Test
    fun `state starts as loading`() = runTest {
        createViewModel().uiState.test {
            assertEquals(TvFilesUiState.Loading, awaitItem())
        }
    }

    @Test
    fun `files load with the current sort order`() = runTest {
        val viewModel = createViewModel()
        val files = listOf(file("first"), file("second"))

        viewModel.uiState.test {
            assertEquals(TvFilesUiState.Loading, awaitItem())

            filesBySortOrder.getValue(Settings.CloudSortOrder.NEWEST_OLDEST).emit(files)

            assertEquals(TvFilesUiState.Loaded(files, Settings.CloudSortOrder.NEWEST_OLDEST), awaitItem())
        }
    }

    @Test
    fun `an empty file list maps to the empty state`() = runTest {
        val viewModel = createViewModel()

        viewModel.uiState.test {
            assertEquals(TvFilesUiState.Loading, awaitItem())

            filesBySortOrder.getValue(Settings.CloudSortOrder.NEWEST_OLDEST).emit(emptyList())

            assertEquals(TvFilesUiState.Empty, awaitItem())
        }
    }

    @Test
    fun `changing the sort order reloads the files in the new order`() = runTest {
        val viewModel = createViewModel()
        val newest = listOf(file("new"), file("old"))
        val alphabetical = listOf(file("a"), file("b"))
        filesBySortOrder.getValue(Settings.CloudSortOrder.NEWEST_OLDEST).emit(newest)
        filesBySortOrder.getValue(Settings.CloudSortOrder.A_TO_Z).emit(alphabetical)

        viewModel.uiState.test {
            // Files are already available, so the first collected state may already be loaded.
            assertEquals(
                TvFilesUiState.Loaded(newest, Settings.CloudSortOrder.NEWEST_OLDEST),
                awaitItem().takeUnless { it == TvFilesUiState.Loading } ?: awaitItem(),
            )

            viewModel.changeSortOrder(Settings.CloudSortOrder.A_TO_Z)

            assertEquals(TvFilesUiState.Loaded(alphabetical, Settings.CloudSortOrder.A_TO_Z), awaitItem())
        }
        verify(sortOrderSetting).set(eq(Settings.CloudSortOrder.A_TO_Z), eq(true), any(), any())
        verify(eventHorizon).track(UploadedFilesSortByChangedEvent(sortBy = Settings.CloudSortOrder.A_TO_Z.analyticsValue))
    }

    @Test
    fun `selecting the current sort order does nothing`() = runTest {
        createViewModel().changeSortOrder(Settings.CloudSortOrder.NEWEST_OLDEST)

        verify(sortOrderSetting, never()).set(any(), any(), any(), any())
        verify(eventHorizon, never()).track(any())
    }

    @Test
    fun `play starts playback of the file from the files source`() = runTest {
        val file = file("file")

        createViewModel().play(file)

        verifyBlocking(playbackManager) { playNowSuspend(episode = file, sourceView = SourceView.FILES) }
    }

    @Test
    fun `showing the screen tracks the files shown event`() = runTest {
        createViewModel().trackFilesShown()

        verify(eventHorizon).track(UploadedFilesShownEvent)
    }

    @Test
    fun `showing the screen syncs files in the background`() = runTest {
        createViewModel().onShown()

        verify(userEpisodeManager).syncFilesInBackground(playbackManager)
    }

    private fun createViewModel() = TvFilesViewModel(
        userEpisodeManager = userEpisodeManager,
        playbackManager = playbackManager,
        settings = settings,
        eventHorizon = eventHorizon,
    )

    private fun file(uuid: String) = UserEpisode(uuid = uuid, publishedDate = Date(0))
}
