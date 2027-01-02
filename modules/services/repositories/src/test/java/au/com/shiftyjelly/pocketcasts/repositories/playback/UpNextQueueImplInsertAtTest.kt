package au.com.shiftyjelly.pocketcasts.repositories.playback

import androidx.room.Room
import au.com.shiftyjelly.pocketcasts.models.db.AppDatabase
import au.com.shiftyjelly.pocketcasts.models.di.ModelModule
import au.com.shiftyjelly.pocketcasts.models.di.addTypeConverters
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.UpNextChange
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.preferences.UserSetting
import au.com.shiftyjelly.pocketcasts.preferences.model.AutoPlaySource
import au.com.shiftyjelly.pocketcasts.repositories.sync.SyncManager
import com.squareup.moshi.Moshi
import java.util.Date
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@Config(manifest = Config.NONE)
@RunWith(RobolectricTestRunner::class)
class UpNextQueueImplInsertAtTest {
    private lateinit var appDatabase: AppDatabase
    private lateinit var upNextQueue: UpNextQueueImpl

    @Before
    fun setup() {
        val context = RuntimeEnvironment.getApplication()
        appDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addTypeConverters(ModelModule.provideRoomConverters(Moshi.Builder().build()))
            .allowMainThreadQueries()
            .build()
        val settings = mock<Settings> {
            on { autoDownloadUpNext } doReturn UserSetting.Mock(false, mock())
            on { lastAutoPlaySource } doReturn UserSetting.Mock(AutoPlaySource.Predefined.None, mock())
            on { trackingAutoPlaySource } doReturn UserSetting.Mock(AutoPlaySource.Predefined.None, mock())
        }
        val syncManager = mock<SyncManager> {
            on { isLoggedIn() } doReturn true
        }

        // setupBlocking() is not called: it only loads the saved queue, which is empty here, and starts the sync job.
        upNextQueue = UpNextQueueImpl(
            appDatabase = appDatabase,
            settings = settings,
            episodeManager = mock(),
            syncManager = syncManager,
            downloadQueue = mock(),
            application = context,
        )
    }

    @After
    fun tearDown() {
        appDatabase.close()
    }

    @Test
    fun `inserting in the middle keeps the order around it`() = runBlocking {
        queue("current", "a", "b", "c")
        val episode = insertEpisode("episode")

        upNextQueue.insertAt(episode, queueIndex = 1)

        assertEquals("current", upNextQueue.currentEpisode?.uuid)
        assertEquals(listOf("a", "episode", "b", "c"), upNextQueue.queueEpisodes.map { it.uuid })
    }

    @Test
    fun `inserting at the top of the queue keeps the current episode`() = runBlocking {
        queue("current", "a", "b")
        val episode = insertEpisode("episode")

        upNextQueue.insertAt(episode, queueIndex = 0)

        assertEquals("current", upNextQueue.currentEpisode?.uuid)
        assertEquals(listOf("episode", "a", "b"), upNextQueue.queueEpisodes.map { it.uuid })
    }

    @Test
    fun `inserting at the end adds it last`() = runBlocking {
        queue("current", "a", "b")
        val episode = insertEpisode("episode")

        upNextQueue.insertAt(episode, queueIndex = 2)

        assertEquals(listOf("a", "b", "episode"), upNextQueue.queueEpisodes.map { it.uuid })
    }

    @Test
    fun `inserting past the end adds it last`() = runBlocking {
        queue("current", "a")
        val episode = insertEpisode("episode")

        upNextQueue.insertAt(episode, queueIndex = 10)

        assertEquals(listOf("a", "episode"), upNextQueue.queueEpisodes.map { it.uuid })
    }

    @Test
    fun `inserting a queued episode moves it instead of adding it twice`() = runBlocking {
        val episodes = queue("current", "a", "b", "c")

        upNextQueue.insertAt(episodes.getValue("c"), queueIndex = 0)

        assertEquals(listOf("c", "a", "b"), upNextQueue.queueEpisodes.map { it.uuid })
    }

    @Test
    fun `inserting the current episode does nothing`() = runBlocking {
        val episodes = queue("current", "a")

        upNextQueue.insertAt(episodes.getValue("current"), queueIndex = 1)

        assertEquals("current", upNextQueue.currentEpisode?.uuid)
        assertEquals(listOf("a"), upNextQueue.queueEpisodes.map { it.uuid })
    }

    @Test
    fun `inserting into an empty Up Next makes it the current episode`() = runBlocking {
        val episode = insertEpisode("episode")

        upNextQueue.insertAt(episode, queueIndex = 3)

        assertEquals("episode", upNextQueue.currentEpisode?.uuid)
        assertEquals(emptyList<String>(), upNextQueue.queueEpisodes.map { it.uuid })
    }

    @Test
    fun `inserting syncs the whole order as a replace`() = runBlocking {
        queue("current", "a", "b")
        val episode = insertEpisode("episode")

        upNextQueue.insertAt(episode, queueIndex = 1)

        val changes = appDatabase.upNextChangeDao().findAllBlocking()
        assertEquals(1, changes.size)
        assertEquals(UpNextChange.ACTION_REPLACE, changes.single().type)
        assertEquals("current,a,episode,b", changes.single().uuids)
    }

    private suspend fun queue(vararg uuids: String): Map<String, PodcastEpisode> {
        return uuids.associateWith { uuid ->
            insertEpisode(uuid).also { episode -> upNextQueue.playLast(episode, onAdd = null) }
        }
    }

    private fun insertEpisode(uuid: String): PodcastEpisode {
        val episode = PodcastEpisode(uuid = uuid, publishedDate = Date())
        appDatabase.episodeDao().insertBlocking(episode)
        return episode
    }
}
