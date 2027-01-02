package au.com.shiftyjelly.pocketcasts.repositories.podcast

import au.com.shiftyjelly.pocketcasts.models.db.AppDatabase
import au.com.shiftyjelly.pocketcasts.models.db.dao.FolderDao
import au.com.shiftyjelly.pocketcasts.models.entity.Folder
import au.com.shiftyjelly.pocketcasts.models.entity.Podcast
import au.com.shiftyjelly.pocketcasts.models.to.FolderItem
import au.com.shiftyjelly.pocketcasts.models.type.PodcastsSortType
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.preferences.UserSetting
import java.util.Date
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

class FolderManagerImplTest {

    @Test
    fun `podcast in a folder that no longer exists is shown at the top level`() = runTest {
        val folder = Folder(
            uuid = "folder",
            name = "Folder",
            color = 0,
            addedDate = Date(),
            sortPosition = 0,
            podcastsSortType = PodcastsSortType.NAME_A_TO_Z,
            deleted = false,
            syncModified = 0,
        )
        val podcasts = listOf(
            Podcast(uuid = "loose", title = "A"),
            Podcast(uuid = "inFolder", title = "B").apply { folderUuid = "folder" },
            Podcast(uuid = "orphan", title = "C").apply { folderUuid = "deleted-folder" },
        )
        val folderDao = mock<FolderDao> { on { findFolders() } doReturn listOf(folder) }
        val appDatabase = mock<AppDatabase> { on { folderDao() } doReturn folderDao }
        val podcastManager = mock<PodcastManager> { on { findSubscribedNoOrder() } doReturn podcasts }
        val settings = mock<Settings> {
            on { podcastsSortType } doReturn UserSetting.Mock(PodcastsSortType.NAME_A_TO_Z, mock())
        }

        val items = FolderManagerImpl(appDatabase, podcastManager, settings).getHomeFolder()

        assertEquals(setOf("loose", "folder", "orphan"), items.map(FolderItem::uuid).toSet())
    }
}
