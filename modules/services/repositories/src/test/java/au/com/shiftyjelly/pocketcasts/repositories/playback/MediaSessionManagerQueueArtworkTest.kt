package au.com.shiftyjelly.pocketcasts.repositories.playback

import android.content.ContextWrapper
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import au.com.shiftyjelly.pocketcasts.models.entity.Podcast
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.models.to.RefreshState
import au.com.shiftyjelly.pocketcasts.models.type.Subscription
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.preferences.UserSetting
import au.com.shiftyjelly.pocketcasts.preferences.model.ArtworkConfiguration
import au.com.shiftyjelly.pocketcasts.repositories.bookmark.BookmarkManager
import au.com.shiftyjelly.pocketcasts.repositories.playback.auto.ALBUM_ART_PENDING_PARAM
import au.com.shiftyjelly.pocketcasts.repositories.playback.auto.AlbumArtCache
import au.com.shiftyjelly.pocketcasts.repositories.playlist.PlaylistManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.EpisodeManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.PodcastManager
import au.com.shiftyjelly.pocketcasts.sharedtest.InMemoryFeatureFlagRule
import au.com.shiftyjelly.pocketcasts.utils.featureflag.Feature
import au.com.shiftyjelly.pocketcasts.utils.featureflag.FeatureFlag
import com.automattic.eventhorizon.EventHorizon
import com.jakewharton.rxrelay2.BehaviorRelay
import java.util.Date
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.rx2.asObservable
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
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
class MediaSessionManagerQueueArtworkTest {

    @get:Rule
    val featureFlagRule = InMemoryFeatureFlagRule()

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val upNextChanges = MutableStateFlow<UpNextQueue.State>(UpNextQueue.State.Empty)
    private val lateArtworkDownloads = MutableSharedFlow<Unit>()
    private val episodeImageUrl = "https://example.com/next-1.jpg"

    // Read on the IO thread that builds the queue
    @Volatile
    private var isEpisodeImageDownloaded = false
    private lateinit var manager: MediaSessionManager
    private lateinit var service: MediaLibraryService

    @Before
    fun setUp() {
        FeatureFlag.setEnabled(Feature.MEDIA3_SESSION, true)
        val application = RuntimeEnvironment.getApplication()
        // The car app sets this flag in its manifest, and Util.isAutomotive reads it
        val packageInfo = shadowOf(application.packageManager).getInternalMutablePackageInfo(application.packageName)
        checkNotNull(packageInfo.applicationInfo).metaData = Bundle().apply {
            putBoolean("pocketcasts_automotive", true)
        }
        val resources = spy(application.resources).also {
            doReturn("Up Next").whenever(it).getString(LR.string.up_next)
        }
        val context = object : ContextWrapper(application) {
            override fun getResources() = resources
        }
        val upNextQueue = mock<UpNextQueue> {
            on { changesFlow } doReturn upNextChanges
            on { changesObservable } doReturn upNextChanges.asObservable()
        }
        val playbackManager = mock<PlaybackManager> {
            on { playbackStateRelay } doReturn BehaviorRelay.createDefault(PlaybackState())
            on { this.upNextQueue } doReturn upNextQueue
        }
        val podcastManager = mock<PodcastManager> {
            on { findPodcastByUuidBlocking("podcast") } doReturn Podcast(uuid = "podcast")
        }
        val artworkSetting = userSetting(ArtworkConfiguration(useEpisodeArtwork = true))
        val showArtworkSetting = userSetting(true)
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
            // Read by the car's playlist refresh, which would otherwise throw outside the test and fail a later one
            on { refreshStateFlow } doReturn MutableStateFlow(RefreshState.Never)
        }
        val albumArtCache = mock<AlbumArtCache> {
            on { lateDownloads } doReturn lateArtworkDownloads
            on { isDownloaded(any()) } doAnswer { isEpisodeImageDownloaded }
        }
        manager = MediaSessionManager(
            playbackManager = playbackManager,
            podcastManager = podcastManager,
            episodeManager = mock<EpisodeManager>(),
            playlistManager = mock<PlaylistManager>(),
            settings = settings,
            context = context,
            eventHorizon = mock<EventHorizon>(),
            errorReporter = mock<PlaybackServiceErrorReporter>(),
            bookmarkManager = mock<BookmarkManager>(),
            browseTreeProvider = mock(),
            albumArtCache = albumArtCache,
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
    fun `queued episode gets its new artwork link once a late image is downloaded`() {
        manager.startObserving()
        manager.createSession(service)
        upNextChanges.value = UpNextQueue.State.Loaded(
            episode = episode("current"),
            podcast = null,
            queue = listOf(episode("next-1", imageUrl = episodeImageUrl)),
        )
        val player = manager.getMedia3Session()?.player as PocketCastsForwardingPlayer
        awaitMainThread { player.upNextItems.isNotEmpty() }
        assertEquals("true", queuedArtworkUri(player)?.getQueryParameter(ALBUM_ART_PENDING_PARAM))

        isEpisodeImageDownloaded = true
        runBlocking { lateArtworkDownloads.emit(Unit) }

        awaitMainThread { queuedArtworkUri(player)?.getQueryParameter(ALBUM_ART_PENDING_PARAM) == null }
        val artworkUri = queuedArtworkUri(player)
        assertNull(artworkUri?.getQueryParameter(ALBUM_ART_PENDING_PARAM))
        assertEquals(episodeImageUrl, artworkUri?.lastPathSegment)
    }

    private fun queuedArtworkUri(player: PocketCastsForwardingPlayer): Uri? {
        return player.upNextItems.single().mediaMetadata.artworkUri
    }

    private fun awaitMainThread(attempts: Int = 200, condition: () -> Boolean) {
        repeat(attempts) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
    }

    private fun <T> userSetting(value: T): UserSetting<T> = UserSetting.Mock(value, mock())

    private fun episode(uuid: String, imageUrl: String? = null) = PodcastEpisode(
        uuid = uuid,
        title = uuid,
        publishedDate = Date(),
        podcastUuid = "podcast",
        imageUrl = imageUrl,
    )

    class TestLibraryService : MediaLibraryService() {
        override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = null
    }
}
