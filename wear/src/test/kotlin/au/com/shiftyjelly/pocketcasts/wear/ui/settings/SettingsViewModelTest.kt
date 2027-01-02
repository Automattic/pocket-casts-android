package au.com.shiftyjelly.pocketcasts.wear.ui.settings

import au.com.shiftyjelly.pocketcasts.models.to.RefreshState
import au.com.shiftyjelly.pocketcasts.models.type.SignInState
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.preferences.UserSetting
import au.com.shiftyjelly.pocketcasts.repositories.file.FileStorage
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackManager
import au.com.shiftyjelly.pocketcasts.repositories.playback.UpNextQueue
import au.com.shiftyjelly.pocketcasts.repositories.podcast.EpisodeManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.FolderManager
import au.com.shiftyjelly.pocketcasts.repositories.searchhistory.SearchHistoryManager
import au.com.shiftyjelly.pocketcasts.repositories.user.UserManager
import au.com.shiftyjelly.pocketcasts.sharedtest.MainCoroutineRule
import io.reactivex.Flowable
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    @get:Rule
    val coroutineRule = MainCoroutineRule()

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val playbackManager = mock<PlaybackManager>()
    private val upNextQueue = mock<UpNextQueue>()
    private val folderManager = mock<FolderManager>()
    private val searchHistoryManager = mock<SearchHistoryManager>()
    private val userManager = mock<UserManager> {
        on { getSignInState() } doReturn Flowable.just(SignInState.SignedOut)
    }
    private val episodeManager = mock<EpisodeManager>()
    private val fileStorage = mock<FileStorage>()
    private val enabledSetting = mock<UserSetting<Boolean>> {
        on { value } doReturn true
        on { flow } doReturn MutableStateFlow(true)
    }
    private val settings = mock<Settings> {
        on { warnOnMeteredNetwork } doReturn enabledSetting
        on { backgroundRefreshPodcasts } doReturn enabledSetting
        on { refreshStateFlow } doReturn MutableStateFlow<RefreshState>(RefreshState.Never)
    }

    @Test
    fun `signing out finishes before the data and downloaded files are deleted`() = runTest {
        val episodesDir = temporaryFolder.newFolder("podcasts")
        val downloadedFile = File(episodesDir, "episode.mp3").apply { writeText("audio") }
        whenever(fileStorage.getOrCreateEpisodesDir()).thenReturn(episodesDir)

        val signOutJob = Job()
        whenever(userManager.signOut(playbackManager, wasInitiatedByUser = true)).thenReturn(signOutJob)

        createViewModel().signOutAndClearData()
        advanceUntilIdle()
        verify(userManager, never()).signOutAndClearData(any(), any(), any(), any(), any(), any())

        signOutJob.complete()
        advanceUntilIdle()

        inOrder(userManager, settings, fileStorage) {
            verify(userManager).signOutAndClearData(
                playbackManager = playbackManager,
                upNextQueue = upNextQueue,
                folderManager = folderManager,
                searchHistoryManager = searchHistoryManager,
                episodeManager = episodeManager,
                wasInitiatedByUser = false,
            )
            verify(settings).setUpNextServerModified(0)
            verify(fileStorage).getOrCreateEpisodesDir()
        }
        assertFalse(downloadedFile.exists())
    }

    private fun createViewModel() = SettingsViewModel(
        playbackManager = playbackManager,
        podcastManager = mock(),
        userManager = userManager,
        settings = settings,
        upNextQueue = upNextQueue,
        folderManager = folderManager,
        searchHistoryManager = searchHistoryManager,
        episodeManager = episodeManager,
        fileStorage = fileStorage,
        applicationScope = CoroutineScope(coroutineRule.testDispatcher),
        ioDispatcher = coroutineRule.testDispatcher,
    )
}
