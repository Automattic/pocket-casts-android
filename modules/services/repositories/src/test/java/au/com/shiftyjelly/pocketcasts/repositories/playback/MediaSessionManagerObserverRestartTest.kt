package au.com.shiftyjelly.pocketcasts.repositories.playback

import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.os.Looper
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import au.com.shiftyjelly.pocketcasts.models.entity.BaseEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.models.type.Subscription
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.preferences.UserSetting
import au.com.shiftyjelly.pocketcasts.preferences.model.ArtworkConfiguration
import au.com.shiftyjelly.pocketcasts.repositories.bookmark.BookmarkManager
import au.com.shiftyjelly.pocketcasts.repositories.playback.auto.AlbumArtCache
import au.com.shiftyjelly.pocketcasts.repositories.playlist.PlaylistManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.EpisodeManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.PodcastManager
import au.com.shiftyjelly.pocketcasts.sharedtest.InMemoryFeatureFlagRule
import au.com.shiftyjelly.pocketcasts.utils.featureflag.Feature
import au.com.shiftyjelly.pocketcasts.utils.featureflag.FeatureFlag
import com.automattic.eventhorizon.EventHorizon
import com.jakewharton.rxrelay2.BehaviorRelay
import io.reactivex.Flowable
import java.util.Date
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.rx2.asObservable
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.whenever
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import au.com.shiftyjelly.pocketcasts.localization.R as LR

@RunWith(RobolectricTestRunner::class)
class MediaSessionManagerObserverRestartTest {

    @get:Rule
    val featureFlagRule = InMemoryFeatureFlagRule()

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val playbackState = BehaviorRelay.createDefault(PlaybackState())
    private val lateArtworkDownloads = MutableSharedFlow<Unit>()
    private val upNextChanges = MutableStateFlow<UpNextQueue.State>(UpNextQueue.State.Empty)
    private lateinit var manager: MediaSessionManager
    private lateinit var service: MediaLibraryService

    @Before
    fun setUp() {
        FeatureFlag.setEnabled(Feature.MEDIA3_SESSION, true)
        // The phone session's tap target is the app's launch activity
        val application = RuntimeEnvironment.getApplication()
        val resources = spy(application.resources).also { doReturn("Up Next").whenever(it).getString(LR.string.up_next) }
        val context = object : ContextWrapper(application) {
            override fun getResources() = resources
        }
        val launcher = ComponentName(context, "Launcher")
        shadowOf(context.packageManager).apply {
            addActivityIfNotPresent(launcher)
            addIntentFilterForActivity(launcher, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        }
        val upNextQueue = mock<UpNextQueue> {
            on { changesFlow } doReturn upNextChanges
            on { changesObservable } doReturn upNextChanges.asObservable()
        }
        val playbackManager = mock<PlaybackManager> {
            on { playbackStateRelay } doReturn playbackState
            on { this.upNextQueue } doReturn upNextQueue
        }
        val episodeManager = mock<EpisodeManager> {
            on { findEpisodeByUuidRxFlowable("ep-1") } doReturn Flowable.just<BaseEpisode>(episode("ep-1"))
        }
        val artworkSetting = userSetting(ArtworkConfiguration(useEpisodeArtwork = false))
        val showArtworkSetting = userSetting(false)
        val customActionsSetting = userSetting(false)
        val mediaControlsSetting = userSetting(emptyList<Settings.MediaNotificationControls>())
        // Skips the custom skip buttons, whose labels need string resources this module's tests can't load
        val skipButtonsSetting = userSetting(true)
        val settings = mock<Settings> {
            on { artworkConfiguration } doReturn artworkSetting
            on { showArtworkOnLockScreen } doReturn showArtworkSetting
            on { customMediaActionsVisibility } doReturn customActionsSetting
            on { mediaControlItems } doReturn mediaControlsSetting
            on { nextPreviousTrackSkipButtons } doReturn skipButtonsSetting
            on { cachedSubscription } doReturn userSetting<Subscription?>(null)
        }
        manager = MediaSessionManager(
            playbackManager = playbackManager,
            podcastManager = mock<PodcastManager>(),
            episodeManager = episodeManager,
            playlistManager = mock<PlaylistManager>(),
            settings = settings,
            context = context,
            eventHorizon = mock<EventHorizon>(),
            errorReporter = mock<PlaybackServiceErrorReporter>(),
            bookmarkManager = mock<BookmarkManager>(),
            browseTreeProvider = mock(),
            albumArtCache = mock<AlbumArtCache> {
                on { lateDownloads } doReturn lateArtworkDownloads
            },
            applicationScope = applicationScope,
        )
        service = Robolectric.buildService(TestLibraryService::class.java).create().get()
    }

    @After
    fun tearDown() {
        manager.release()
        applicationScope.cancel()
    }

    @Test
    fun `episode changes reach the session after it is released and created again`() {
        manager.startObserving()
        manager.createSession(service)
        manager.release()
        manager.createSession(service)

        playbackState.accept(PlaybackState(state = PlaybackState.State.PAUSED, episodeUuid = "ep-1"))

        val player = manager.getMedia3Session()?.player as PocketCastsForwardingPlayer
        awaitMainThread { player.currentMediaItem.mediaId == "ep-1" }
        assertEquals("ep-1", player.currentMediaItem.mediaId)
    }

    @Test
    fun `late artwork downloads are observed once after the session is released and created again`() {
        manager.startObserving()
        manager.createSession(service)
        manager.release()
        manager.createSession(service)

        assertEquals(1, lateArtworkDownloads.subscriptionCount.value)
    }

    @Test
    fun `queue changes reach the session after it is released and created again`() {
        manager.startObserving()
        manager.createSession(service)
        manager.release()
        manager.createSession(service)

        upNextChanges.value = loadedQueue()

        val player = manager.getMedia3Session()?.player as PocketCastsForwardingPlayer
        awaitMainThread { player.upNextItems.size == 2 }
        assertEquals(listOf("next-1", "next-2"), player.upNextItems.map { it.mediaId })
    }

    @Test
    fun `queue observed before the session exists is shown once it is created`() {
        manager.startObserving()
        upNextChanges.value = loadedQueue()
        // Lets the observer handle the queue while there is no session to receive it
        awaitMainThread(attempts = 30) { false }

        manager.createSession(service)

        val player = manager.getMedia3Session()?.player as PocketCastsForwardingPlayer
        awaitMainThread { player.upNextItems.size == 2 }
        assertEquals(listOf("next-1", "next-2"), player.upNextItems.map { it.mediaId })
    }

    private fun loadedQueue() = UpNextQueue.State.Loaded(
        episode = episode("current"),
        podcast = null,
        queue = listOf(episode("next-1"), episode("next-2")),
    )

    private fun awaitMainThread(attempts: Int = 200, condition: () -> Boolean) {
        repeat(attempts) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
    }

    private fun <T> userSetting(value: T): UserSetting<T> = UserSetting.Mock(value, mock())

    private fun episode(uuid: String) = PodcastEpisode(uuid = uuid, title = uuid, publishedDate = Date(), podcastUuid = "podcast")

    class TestLibraryService : MediaLibraryService() {
        override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = null
    }
}
