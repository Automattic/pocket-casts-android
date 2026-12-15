package au.com.shiftyjelly.pocketcasts.repositories.playback

import android.content.SharedPreferences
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
import java.time.Clock
import java.util.Date
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
class UpNextQueueImplPlayNowTest {
    private lateinit var appDatabase: AppDatabase
    private lateinit var upNextQueue: UpNextQueueImpl

    private val lastAutoPlaySource = RecordingSetting<AutoPlaySource>(AutoPlaySource.Predefined.None)

    @Before
    fun setup() {
        val context = RuntimeEnvironment.getApplication()
        appDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addTypeConverters(ModelModule.provideRoomConverters(Moshi.Builder().build()))
            .allowMainThreadQueries()
            .build()
        val settings = mock<Settings> {
            on { autoDownloadUpNext } doReturn UserSetting.Mock(false, mock())
            on { lastAutoPlaySource } doReturn lastAutoPlaySource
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
    fun `playing with nothing in Up Next does not sync a replace`() = runBlocking {
        val episode = insertEpisode("episode")

        upNextQueue.playNow(episode, automaticUpNextSource = null, onAdd = null)

        assertEquals("episode", upNextQueue.currentEpisode?.uuid)
        assertEquals(emptyList<String>(), upNextQueue.queueEpisodes.map { it.uuid })
        assertEquals(
            listOf(Change(UpNextChange.ACTION_PLAY_NOW, "episode")),
            pendingChanges(),
        )
    }

    @Test
    fun `playing with only a current episode removes that episode instead of replacing the queue`() = runBlocking {
        val current = insertEpisode("current")
        val episode = insertEpisode("episode")
        upNextQueue.playNow(current, automaticUpNextSource = null, onAdd = null)

        upNextQueue.playNow(episode, automaticUpNextSource = null, onAdd = null)

        assertEquals("episode", upNextQueue.currentEpisode?.uuid)
        assertEquals(emptyList<String>(), upNextQueue.queueEpisodes.map { it.uuid })
        assertEquals(
            listOf(
                Change(UpNextChange.ACTION_REMOVE, "current"),
                Change(UpNextChange.ACTION_PLAY_NOW, "episode"),
            ),
            pendingChanges(),
        )
    }

    @Test
    fun `playing the current episode again syncs a single play now`() = runBlocking {
        val episode = insertEpisode("episode")
        upNextQueue.playNow(episode, automaticUpNextSource = null, onAdd = null)

        upNextQueue.playNow(episode, automaticUpNextSource = null, onAdd = null)

        assertEquals("episode", upNextQueue.currentEpisode?.uuid)
        assertEquals(emptyList<String>(), upNextQueue.queueEpisodes.map { it.uuid })
        assertEquals(
            listOf(Change(UpNextChange.ACTION_PLAY_NOW, "episode")),
            pendingChanges(),
        )
    }

    @Test
    fun `playing with queued episodes keeps them`() = runBlocking {
        val current = insertEpisode("current")
        val queued = insertEpisode("queued")
        val episode = insertEpisode("episode")
        upNextQueue.playLast(current, onAdd = null)
        upNextQueue.playLast(queued, onAdd = null)

        upNextQueue.playNow(episode, automaticUpNextSource = null, onAdd = null)

        assertEquals("episode", upNextQueue.currentEpisode?.uuid)
        assertEquals(listOf("current", "queued"), upNextQueue.queueEpisodes.map { it.uuid })
        assertEquals(
            listOf(
                Change(UpNextChange.ACTION_PLAY_LAST, "current"),
                Change(UpNextChange.ACTION_PLAY_LAST, "queued"),
                Change(UpNextChange.ACTION_PLAY_NOW, "episode"),
            ),
            pendingChanges(),
        )
    }

    @Test
    fun `playing with an empty queue saves the auto play source`() = runBlocking {
        val current = insertEpisode("current")
        val episode = insertEpisode("episode")
        val firstSource = AutoPlaySource.PodcastOrFilter("b643cb50-2c52-013b-ef7b-0acc26574db2")
        val secondSource = AutoPlaySource.Predefined.Starred

        upNextQueue.playNow(current, automaticUpNextSource = firstSource, onAdd = null)
        upNextQueue.playNow(episode, automaticUpNextSource = secondSource, onAdd = null)

        assertEquals(listOf(firstSource, secondSource), lastAutoPlaySource.values)
    }

    @Test
    fun `playing with queued episodes clears the auto play source`() = runBlocking {
        val current = insertEpisode("current")
        val queued = insertEpisode("queued")
        val episode = insertEpisode("episode")
        upNextQueue.playLast(current, onAdd = null)
        upNextQueue.playLast(queued, onAdd = null)
        lastAutoPlaySource.values.clear()

        upNextQueue.playNow(episode, automaticUpNextSource = AutoPlaySource.Predefined.Starred, onAdd = null)

        assertEquals(listOf<AutoPlaySource>(AutoPlaySource.Predefined.None), lastAutoPlaySource.values)
    }

    private fun insertEpisode(uuid: String): PodcastEpisode {
        val episode = PodcastEpisode(uuid = uuid, publishedDate = Date())
        appDatabase.episodeDao().insertBlocking(episode)
        return episode
    }

    private fun pendingChanges(): List<Change> {
        return appDatabase.upNextChangeDao().findAllBlocking()
            .sortedBy { it.id }
            .map { change ->
                assertNull("A replace change would overwrite the account's Up Next", change.uuids)
                Change(change.type, change.uuid)
            }
    }

    private data class Change(val type: Int, val uuid: String?)

    private class RecordingSetting<T>(
        private val initialValue: T,
    ) : UserSetting<T>(
        sharedPrefKey = "a_shared_pref_key",
        sharedPrefs = mock<SharedPreferences>(),
    ) {
        val values = mutableListOf<T>()

        override fun get(): T = values.lastOrNull() ?: initialValue

        override fun persist(value: T, commit: Boolean) = Unit

        override fun set(value: T, updateModifiedAt: Boolean, commit: Boolean, clock: Clock) {
            values += value
        }
    }
}
