package au.com.shiftyjelly.pocketcasts.settings.viewmodel

import android.content.Context
import au.com.shiftyjelly.pocketcasts.analytics.testing.TestEventSink
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.preferences.UserSetting
import au.com.shiftyjelly.pocketcasts.repositories.file.FileStorage
import au.com.shiftyjelly.pocketcasts.repositories.file.FolderLocation
import au.com.shiftyjelly.pocketcasts.repositories.podcast.EpisodeManager
import au.com.shiftyjelly.pocketcasts.sharedtest.MainCoroutineRule
import au.com.shiftyjelly.pocketcasts.utils.FileUtilWrapper
import com.automattic.eventhorizon.EventHorizon
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertFalse
import junit.framework.TestCase.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.junit.MockitoJUnitRunner
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

private const val CUSTOM_FOLDER_LABEL = "CustomFolder"
private const val CUSTOM_FOLDER_NEW_PATH = "custom_folder_new_path"
private const val CUSTOM_FOLDER_NEW_LABEL = "CustomFolderNew"

@RunWith(MockitoJUnitRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class StorageSettingsViewModelTest {
    @get:Rule
    val coroutineRule = MainCoroutineRule()

    @Mock
    private lateinit var episodeManager: EpisodeManager

    @Mock
    private lateinit var fileStorage: FileStorage

    @Mock
    private lateinit var fileUtil: FileUtilWrapper

    @Mock
    private lateinit var settings: Settings

    @Mock
    @ApplicationContext
    private lateinit var context: Context
    private lateinit var viewModel: StorageSettingsViewModel

    @Rule
    @JvmField
    val temporaryFolder = TemporaryFolder()

    @Before
    fun setUp() {
        whenever(context.getString(any())).thenReturn("")
        whenever(context.getString(any(), any())).thenReturn("")
        whenever(settings.getStorageChoiceName()).thenReturn("")
        whenever(settings.backgroundRefreshPodcasts).thenReturn(UserSetting.Mock(true, mock()))
        whenever(settings.warnOnMeteredNetwork).thenReturn(UserSetting.Mock(true, mock()))
        whenever(episodeManager.findDownloadedEpisodesFlow()).thenReturn(emptyFlow())
        viewModel = StorageSettingsViewModel(
            episodeManager = episodeManager,
            fileStorage = fileStorage,
            fileUtil = fileUtil,
            settings = settings,
            eventHorizon = EventHorizon(TestEventSink()),
            context = context,
        )
    }

    @Test
    fun `given sdk version less than 29, when fragment resumed, then custom folder choice is added`() {
        startViewModelAndResumeFragment(folderLocations = emptyList(), sdkVersion = 28)

        val choices = viewModel.state.value.storageChoiceState.choices

        assertEquals(choices.last().filePath, Settings.STORAGE_ON_CUSTOM_FOLDER)
    }

    @Test
    fun `given sdk version at least 29, when fragment resumed, then custom folder choice is not added`() {
        startViewModelAndResumeFragment(folderLocations = emptyList(), sdkVersion = 29)

        val choices = viewModel.state.value.storageChoiceState.choices

        assertTrue(choices.isEmpty())
    }

    @Test
    fun `given sdk version less than 29, when storage choice is custom folder, then custom folder path is shown`() {
        val folderLocation = FolderLocation(Settings.STORAGE_ON_CUSTOM_FOLDER, CUSTOM_FOLDER_LABEL, "")
        startViewModelAndResumeFragment(folderLocations = listOf(folderLocation), sdkVersion = 28)
        val file = File(folderLocation.filePath)
        whenever(fileStorage.getOrCreateBaseStorageDir()).thenReturn(file)
        whenever(settings.usingCustomFolderStorage()).thenReturn(true)

        viewModel.state.value.storageChoiceState.onStateChange(folderLocation)

        verify(settings).setStorageCustomFolder(file.absolutePath)
        assertTrue(viewModel.state.value.storageFolderState.isVisible)
    }

    @Test
    fun `given sdk version less than 29, when storage choice is not custom folder, then custom folder path is not shown`() {
        val folderLocation = FolderLocation("/path", "Phone", "")
        startViewModelAndResumeFragment(folderLocations = listOf(folderLocation), sdkVersion = 28)
        whenever(settings.usingCustomFolderStorage()).thenReturn(false)
        whenever(settings.getStorageChoice()).thenReturn(folderLocation.filePath)

        viewModel.state.value.storageChoiceState.onStateChange(folderLocation)

        verify(settings).setStorageChoice(folderLocation.filePath, folderLocation.label)
        assertFalse(viewModel.state.value.storageFolderState.isVisible)
    }

    @Test
    fun `given storage choice saved in another language, when fragment resumed, then current label is shown`() {
        val folderLocation = FolderLocation("/path", "Phone", "")
        whenever(settings.getStorageChoice()).thenReturn(folderLocation.filePath)
        whenever(settings.usingCustomFolderStorage()).thenReturn(false)

        startViewModelAndResumeFragment(folderLocations = listOf(folderLocation), sdkVersion = 29)

        assertEquals("Phone", viewModel.state.value.storageChoiceState.summary)
    }

    @Test
    fun `given disk write permission granted, when custom folder is changed, then move podcast alert shown`() {
        val alertDialogResult = mutableListOf<StorageSettingsViewModel.AlertDialogState>()
        testCustomFolderChangeMovePodcastAlert(
            alertDialogResult,
            permissionGranted = true,
        ) {
            viewModel.state.value.storageFolderState.onStateChange(CUSTOM_FOLDER_NEW_PATH)

            assertEquals(alertDialogResult.size, 1)
        }
    }

    @Test
    fun `given disk write permission not granted, when custom folder is changed, then move podcast alert not shown`() {
        val alertDialogResult = mutableListOf<StorageSettingsViewModel.AlertDialogState>()
        testCustomFolderChangeMovePodcastAlert(
            alertDialogResult,
            permissionGranted = false,
        ) {
            viewModel.state.value.storageFolderState.onStateChange(CUSTOM_FOLDER_NEW_PATH)

            assertEquals(alertDialogResult.size, 0)
        }
    }

    private fun startViewModelAndResumeFragment(
        folderLocations: List<FolderLocation> = emptyList(),
        sdkVersion: Int,
        permissionGranted: Boolean = true,
    ) {
        viewModel.start(
            folderLocations = { folderLocations },
            permissionGranted = { permissionGranted },
            sdkVersion = sdkVersion,
        )
        viewModel.onFragmentResume()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun testCustomFolderChangeMovePodcastAlert(
        alertDialogResult: MutableList<StorageSettingsViewModel.AlertDialogState>,
        permissionGranted: Boolean,
        testBody: () -> Unit,
    ) = runTest {
        val folderLocation = FolderLocation(Settings.STORAGE_ON_CUSTOM_FOLDER, CUSTOM_FOLDER_LABEL, "")
        startViewModelAndResumeFragment(
            folderLocations = listOf(folderLocation),
            sdkVersion = 28,
            permissionGranted = permissionGranted,
        )
        val oldFile = File(folderLocation.filePath)
        whenever(fileStorage.getOrCreateBaseStorageDir()).thenReturn(oldFile)
        whenever(settings.usingCustomFolderStorage()).thenReturn(true)
        createNewTemporaryCustomFolder()
        val collectJob = launch(UnconfinedTestDispatcher()) {
            viewModel.alertDialog.toList(alertDialogResult)
        }

        testBody()

        collectJob.cancel()
        temporaryFolder.delete()
    }

    private fun createNewTemporaryCustomFolder() {
        File(temporaryFolder.newFolder(CUSTOM_FOLDER_NEW_PATH), CUSTOM_FOLDER_NEW_LABEL).createNewFile()
    }
}
