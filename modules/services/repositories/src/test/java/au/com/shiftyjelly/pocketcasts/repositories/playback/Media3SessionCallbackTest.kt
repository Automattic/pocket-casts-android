package au.com.shiftyjelly.pocketcasts.repositories.playback

import android.content.ContextWrapper
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.media3.common.HeartRating
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import au.com.shiftyjelly.pocketcasts.analytics.SourceView
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.UserEpisode
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.preferences.model.HeadphoneAction
import au.com.shiftyjelly.pocketcasts.repositories.bookmark.BookmarkHelper
import au.com.shiftyjelly.pocketcasts.repositories.podcast.EpisodeManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.PodcastManager
import java.util.Date
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doCallRealMethod
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.isNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import au.com.shiftyjelly.pocketcasts.localization.R as LR

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class Media3SessionCallbackTest {

    private lateinit var playbackManager: PlaybackManager
    private lateinit var episodeManager: EpisodeManager
    private lateinit var podcastManager: PodcastManager
    private lateinit var settings: Settings
    private lateinit var actions: MediaSessionActions
    private lateinit var bookmarkHelper: BookmarkHelper
    private lateinit var callback: Media3SessionCallback
    private lateinit var mockSession: MediaSession
    private lateinit var mockController: MediaSession.ControllerInfo
    private lateinit var testScope: TestScope

    @Before
    fun setUp() {
        playbackManager = mock()
        episodeManager = mock()
        podcastManager = mock()
        settings = mock()
        actions = mock()
        bookmarkHelper = mock()
        mockSession = mock()
        mockController = mock()
        testScope = TestScope(StandardTestDispatcher())

        callback = createCallback()
    }

    @Test
    fun `onConnect returns accepted connection result with custom session commands`() {
        val result = callback.onConnect(mockSession, mockController)

        assertTrue(result.isAccepted)

        val sessionCommands = result.availableSessionCommands
        assertTrue(sessionCommands.contains(SessionCommand(APP_ACTION_SKIP_BACK, Bundle.EMPTY)))
        assertTrue(sessionCommands.contains(SessionCommand(APP_ACTION_SKIP_FWD, Bundle.EMPTY)))
        assertTrue(sessionCommands.contains(SessionCommand(APP_ACTION_MARK_AS_PLAYED, Bundle.EMPTY)))
        assertTrue(sessionCommands.contains(SessionCommand(APP_ACTION_STAR, Bundle.EMPTY)))
        assertTrue(sessionCommands.contains(SessionCommand(APP_ACTION_UNSTAR, Bundle.EMPTY)))
        assertTrue(sessionCommands.contains(SessionCommand(APP_ACTION_CHANGE_SPEED, Bundle.EMPTY)))
        assertTrue(sessionCommands.contains(SessionCommand(APP_ACTION_ARCHIVE, Bundle.EMPTY)))
        assertTrue(sessionCommands.contains(SessionCommand(APP_ACTION_PLAY_NEXT, Bundle.EMPTY)))
        assertTrue(sessionCommands.contains(SessionCommand(APP_ACTION_UP_NEXT_PLAY_NEXT, Bundle.EMPTY)))
        assertTrue(sessionCommands.contains(SessionCommand(APP_ACTION_UP_NEXT_PLAY_LAST, Bundle.EMPTY)))
        assertTrue(sessionCommands.contains(SessionCommand(APP_ACTION_UP_NEXT_REMOVE, Bundle.EMPTY)))
    }

    @Test
    fun `onConnect returns accepted connection result with player commands`() {
        val result = callback.onConnect(mockSession, mockController)

        val playerCommands = result.availablePlayerCommands
        assertTrue(playerCommands.contains(Player.COMMAND_PLAY_PAUSE))
        assertTrue(playerCommands.contains(Player.COMMAND_SET_MEDIA_ITEM))
        assertTrue(playerCommands.contains(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))
        assertTrue(playerCommands.contains(Player.COMMAND_SEEK_FORWARD))
        assertTrue(playerCommands.contains(Player.COMMAND_SEEK_BACK))
        assertFalse(playerCommands.contains(Player.COMMAND_SEEK_TO_NEXT))
        assertFalse(playerCommands.contains(Player.COMMAND_SEEK_TO_PREVIOUS))
        assertTrue(playerCommands.contains(Player.COMMAND_STOP))
        assertTrue(playerCommands.contains(Player.COMMAND_GET_CURRENT_MEDIA_ITEM))
        assertTrue(playerCommands.contains(Player.COMMAND_GET_METADATA))
        assertTrue(playerCommands.contains(Player.COMMAND_GET_TIMELINE))
        assertTrue(playerCommands.contains(Player.COMMAND_SEEK_TO_MEDIA_ITEM))
    }

    @Test
    fun `onConnect grants next and previous on automotive`() {
        val result = createCallback(isAutomotive = true).onConnect(mockSession, mockController)

        assertTrue(result.availablePlayerCommands.contains(Player.COMMAND_SEEK_TO_NEXT))
        assertTrue(result.availablePlayerCommands.contains(Player.COMMAND_SEEK_TO_PREVIOUS))
    }

    @Test
    fun `onCustomCommand routes mark as played`() = runTest {
        callback.onCustomCommand(
            mockSession,
            mockController,
            SessionCommand(APP_ACTION_MARK_AS_PLAYED, Bundle.EMPTY),
            Bundle.EMPTY,
        )
        testScope.advanceUntilIdle()

        verify(actions).markAsPlayedSuspend()
    }

    @Test
    fun `onCustomCommand routes star`() = runTest {
        callback.onCustomCommand(
            mockSession,
            mockController,
            SessionCommand(APP_ACTION_STAR, Bundle.EMPTY),
            Bundle.EMPTY,
        )
        testScope.advanceUntilIdle()

        verify(actions).starEpisodeSuspend()
    }

    @Test
    fun `onCustomCommand routes unstar`() = runTest {
        callback.onCustomCommand(
            mockSession,
            mockController,
            SessionCommand(APP_ACTION_UNSTAR, Bundle.EMPTY),
            Bundle.EMPTY,
        )
        testScope.advanceUntilIdle()

        verify(actions).unstarEpisodeSuspend()
    }

    @Test
    fun `onCustomCommand routes change speed`() = runTest {
        callback.onCustomCommand(
            mockSession,
            mockController,
            SessionCommand(APP_ACTION_CHANGE_SPEED, Bundle.EMPTY),
            Bundle.EMPTY,
        )
        testScope.advanceUntilIdle()

        verify(actions).changePlaybackSpeedSuspend()
    }

    @Test
    fun `onCustomCommand routes archive`() = runTest {
        callback.onCustomCommand(
            mockSession,
            mockController,
            SessionCommand(APP_ACTION_ARCHIVE, Bundle.EMPTY),
            Bundle.EMPTY,
        )
        testScope.advanceUntilIdle()

        verify(actions).archiveSuspend()
    }

    @Test
    fun `onCustomCommand returns success after action completes`() = runTest {
        val result = callback.onCustomCommand(
            mockSession,
            mockController,
            SessionCommand(APP_ACTION_MARK_AS_PLAYED, Bundle.EMPTY),
            Bundle.EMPTY,
        )
        testScope.advanceUntilIdle()

        assertEquals(SessionResult.RESULT_SUCCESS, result.get().resultCode)
    }

    @Test
    fun `onCustomCommand returns error for unknown command`() {
        val result = callback.onCustomCommand(
            mockSession,
            mockController,
            SessionCommand("unknown_action", Bundle.EMPTY),
            Bundle.EMPTY,
        )

        assertEquals(SessionError.ERROR_NOT_SUPPORTED, result.get().resultCode)
    }

    @Test
    fun `Up Next play next browse action adds the episode to the top of Up Next`() = runTest {
        val episode = upNextEpisode()
        whenever(mockController.packageName).thenReturn(ANDROID_AUTO_PACKAGE_NAME)

        val result = callback.sendUpNextAction(APP_ACTION_UP_NEXT_PLAY_NEXT)

        verify(playbackManager).playNext(episode = episode, source = SourceView.ANDROID_AUTO)
        verify(playbackManager, never()).playLast(any(), any(), any())
        assertEquals(SessionResult.RESULT_SUCCESS, result.get().resultCode)
        val extras = result.get().extras
        assertEquals(UP_NEXT_MEDIA_ID, extras.getString(EXTRAS_KEY_CUSTOM_BROWSER_ACTION_RESULT_REFRESH_ITEM))
        assertEquals("Added to Up Next", extras.getString(EXTRAS_KEY_CUSTOM_BROWSER_ACTION_RESULT_MESSAGE))
    }

    @Test
    fun `Up Next remove browse action waits for the removal and refreshes the row`() = runTest {
        val episode = upNextEpisode()
        val removal = Job()
        whenever(playbackManager.removeEpisode(any(), any(), any(), any())).thenReturn(removal)

        val result = createCallback(isAutomotive = true).sendUpNextAction(APP_ACTION_UP_NEXT_REMOVE)

        verify(playbackManager).removeEpisode(episodeToRemove = episode, source = SourceView.AUTOMOTIVE)
        assertFalse(result.isDone)

        removal.complete()
        testScope.advanceUntilIdle()

        assertEquals(SessionResult.RESULT_SUCCESS, result.get().resultCode)
        val extras = result.get().extras
        assertEquals(UP_NEXT_MEDIA_ID, extras.getString(EXTRAS_KEY_CUSTOM_BROWSER_ACTION_RESULT_REFRESH_ITEM))
        assertEquals("Removed from Up Next", extras.getString(EXTRAS_KEY_CUSTOM_BROWSER_ACTION_RESULT_MESSAGE))
    }

    @Test
    fun `Up Next play last browse action adds the episode to the bottom of Up Next`() = runTest {
        val episode = upNextEpisode()

        val result = createCallback(isAutomotive = true).sendUpNextAction(APP_ACTION_UP_NEXT_PLAY_LAST)

        verify(playbackManager).playLast(episode = episode, source = SourceView.AUTOMOTIVE)
        verify(playbackManager, never()).playNext(any(), any(), any())
        assertEquals(SessionResult.RESULT_SUCCESS, result.get().resultCode)
    }

    @Test
    fun `Up Next browse action on the playing episode only refreshes its row`() = runTest {
        val episode = upNextEpisode()
        whenever(playbackManager.getCurrentEpisode()).thenReturn(episode)

        val result = callback.sendUpNextAction(APP_ACTION_UP_NEXT_REMOVE)

        verify(playbackManager, never()).removeEpisode(any(), any(), any(), any())
        assertEquals(SessionResult.RESULT_SUCCESS, result.get().resultCode)
        val extras = result.get().extras
        assertEquals(UP_NEXT_MEDIA_ID, extras.getString(EXTRAS_KEY_CUSTOM_BROWSER_ACTION_RESULT_REFRESH_ITEM))
        assertNull(extras.getString(EXTRAS_KEY_CUSTOM_BROWSER_ACTION_RESULT_MESSAGE))
    }

    @Test
    fun `Up Next browse action without a media id returns an error`() = runTest {
        val result = callback.sendUpNextAction(APP_ACTION_UP_NEXT_PLAY_NEXT, mediaId = null)

        assertEquals(SessionError.ERROR_BAD_VALUE, result.get().resultCode)
        verify(episodeManager, never()).findEpisodeByUuid(any())
    }

    @Test
    fun `Up Next browse action for an unknown episode returns an error`() = runTest {
        whenever(episodeManager.findEpisodeByUuid("unknown-uuid")).thenReturn(null)

        val result = callback.sendUpNextAction(APP_ACTION_UP_NEXT_PLAY_LAST, mediaId = "pod-uuid-1#unknown-uuid")

        assertEquals(SessionError.ERROR_UNKNOWN, result.get().resultCode)
        verify(playbackManager, never()).playLast(any(), any(), any())
    }

    private suspend fun upNextEpisode(): PodcastEpisode {
        val episode = PodcastEpisode(uuid = "ep-uuid-1", publishedDate = Date(), podcastUuid = "pod-uuid-1")
        whenever(episodeManager.findEpisodeByUuid("ep-uuid-1")).thenReturn(episode)
        return episode
    }

    private fun Media3SessionCallback.sendUpNextAction(action: String, mediaId: String? = UP_NEXT_MEDIA_ID) = onCustomCommand(
        mockSession,
        mockController,
        SessionCommand(action, Bundle.EMPTY),
        Bundle().apply { mediaId?.let { putString(MediaConstants.EXTRA_KEY_MEDIA_ID, it) } },
    ).also { testScope.advanceUntilIdle() }

    @Test
    fun `onSetRating stars episode when heart is true`() = runTest {
        callback.onSetRating(
            mockSession,
            mockController,
            HeartRating(true),
        )
        testScope.advanceUntilIdle()

        verify(actions).starEpisodeSuspend()
    }

    @Test
    fun `onSetRating unstars episode when heart is false`() = runTest {
        callback.onSetRating(
            mockSession,
            mockController,
            HeartRating(false),
        )
        testScope.advanceUntilIdle()

        verify(actions).unstarEpisodeSuspend()
    }

    @Test
    fun `onSetRating returns error for non-HeartRating`() {
        val thumbRating = androidx.media3.common.ThumbRating(true)
        val result = callback.onSetRating(mockSession, mockController, thumbRating)
        assertEquals(SessionResult.RESULT_ERROR_NOT_SUPPORTED, result.get().resultCode)
    }

    @Test
    fun `onAddMediaItems with search query calls performPlayFromSearchSuspend`() = runTest {
        val mediaItem = MediaItem.Builder()
            .setRequestMetadata(
                MediaItem.RequestMetadata.Builder()
                    .setSearchQuery("test podcast")
                    .build(),
            )
            .build()

        callback.onAddMediaItems(mockSession, mockController, listOf(mediaItem))
        testScope.advanceUntilIdle()

        verify(actions).performPlayFromSearchSuspend("test podcast")
    }

    @Test
    fun `onMediaButtonEvent returns false for non-media-button action`() {
        val intent = Intent("some.other.action")
        val result = callback.onMediaButtonEvent(mockSession, mockController, intent)
        assertFalse(result)
    }

    @Test
    fun `onMediaButtonEvent ignores ACTION_UP key events`() {
        val keyEvent = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY)
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
            putExtra(Intent.EXTRA_KEY_EVENT, keyEvent)
        }
        val result = callback.onMediaButtonEvent(mockSession, mockController, intent)
        assertTrue(result) // returns true to consume the event
    }

    @Test
    fun `onMediaButtonEvent handles KEYCODE_MEDIA_PLAY directly`() = runTest {
        val keyEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY)
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
            putExtra(Intent.EXTRA_KEY_EVENT, keyEvent)
        }
        val result = callback.onMediaButtonEvent(mockSession, mockController, intent)
        assertTrue(result)
    }

    @Test
    fun `onMediaButtonEvent handles KEYCODE_MEDIA_NEXT as double tap`() = runTest {
        val keyEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT)
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
            putExtra(Intent.EXTRA_KEY_EVENT, keyEvent)
        }
        val result = callback.onMediaButtonEvent(mockSession, mockController, intent)
        assertTrue(result)
    }

    @Test
    fun `onMediaButtonEvent handles KEYCODE_MEDIA_PREVIOUS as triple tap`() = runTest {
        val keyEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
            putExtra(Intent.EXTRA_KEY_EVENT, keyEvent)
        }
        val result = callback.onMediaButtonEvent(mockSession, mockController, intent)
        assertTrue(result)
    }

    @Test
    fun `onMediaButtonEvent handles KEYCODE_MEDIA_PAUSE directly`() = runTest {
        val keyEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE)
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
            putExtra(Intent.EXTRA_KEY_EVENT, keyEvent)
        }
        val result = callback.onMediaButtonEvent(mockSession, mockController, intent)
        assertTrue(result)
    }

    @Test
    fun `onMediaButtonEvent handles KEYCODE_MEDIA_PLAY_PAUSE as single tap`() = runTest {
        val keyEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
            putExtra(Intent.EXTRA_KEY_EVENT, keyEvent)
        }
        val result = callback.onMediaButtonEvent(mockSession, mockController, intent)
        assertTrue(result)
    }

    @Test
    fun `onMediaButtonEvent handles KEYCODE_HEADSETHOOK as single tap`() = runTest {
        val keyEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_HEADSETHOOK)
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
            putExtra(Intent.EXTRA_KEY_EVENT, keyEvent)
        }
        val result = callback.onMediaButtonEvent(mockSession, mockController, intent)
        assertTrue(result)
    }

    @Test
    fun `onMediaButtonEvent returns false for unrecognized keycode`() {
        val keyEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP)
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
            putExtra(Intent.EXTRA_KEY_EVENT, keyEvent)
        }
        val result = callback.onMediaButtonEvent(mockSession, mockController, intent)
        assertFalse(result)
    }

    // --- Headphone action handler tests ---

    @Test
    fun `KEYCODE_MEDIA_PLAY while paused starts playback before the multi-tap window expires`() = runTest {
        doCallRealMethod().whenever(playbackManager).playIfNotPlaying(any())
        whenever(playbackManager.isPlaying()).thenReturn(false)

        sendMediaButtonEvent(KeyEvent.KEYCODE_MEDIA_PLAY)

        // A dedicated play key must not wait 600 ms for tap disambiguation.
        verify(playbackManager).playQueue(
            sourceView = eq(SourceView.MEDIA_BUTTON_BROADCAST_ACTION),
            showedStreamWarning = any(),
        )
        verify(playbackManager, never()).playPause(sourceView = any())

        testScope.advanceUntilIdle()

        // A lone dedicated play key has already been handled, so the delayed
        // single-tap result must not toggle playback.
        verify(playbackManager, never()).playPause(sourceView = any())
    }

    @Test
    fun `KEYCODE_MEDIA_PLAY while paused resumes before the double-tap action`() = runTest {
        mockHeadphoneNextAction(HeadphoneAction.ADD_BOOKMARK)
        doCallRealMethod().whenever(playbackManager).playIfNotPlaying(any())
        whenever(playbackManager.isPlaying()).thenReturn(false)

        sendMediaButtonEvent(KeyEvent.KEYCODE_MEDIA_PLAY)
        verify(playbackManager).playQueue(
            sourceView = eq(SourceView.MEDIA_BUTTON_BROADCAST_ACTION),
            showedStreamWarning = any(),
        )

        sendMediaButtonEvent(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        testScope.advanceUntilIdle()
        shadowOf(android.os.Looper.getMainLooper()).idle()

        verify(bookmarkHelper).handleAddBookmarkAction(any(), any(), eq(false))
        verify(playbackManager, never()).playPause(sourceView = any())
    }

    @Test
    fun `KEYCODE_MEDIA_PLAY stays suppressed after KEYCODE_MEDIA_NEXT`() = runTest {
        mockHeadphoneNextAction(HeadphoneAction.SKIP_FORWARD)
        mockSkipSettings()
        whenever(playbackManager.isPlaying()).thenReturn(true)

        sendMediaButtonEvent(KeyEvent.KEYCODE_MEDIA_NEXT)
        sendMediaButtonEvent(KeyEvent.KEYCODE_MEDIA_PLAY)
        testScope.advanceUntilIdle()

        verify(playbackManager, never()).playIfNotPlaying(sourceView = any())
        verify(playbackManager).skipForwardSuspend(
            sourceView = any(),
            jumpAmountSeconds = eq(30),
        )
    }

    @Test
    fun `KEYCODE_MEDIA_PLAY while already playing does not toggle`() = runTest {
        doCallRealMethod().whenever(playbackManager).playIfNotPlaying(any())
        whenever(playbackManager.isPlaying()).thenReturn(true)

        sendMediaButtonEvent(KeyEvent.KEYCODE_MEDIA_PLAY)
        testScope.advanceUntilIdle()

        verify(playbackManager, never()).playQueue(any(), any())
        verify(playbackManager, never()).pause(any(), any())
        verify(playbackManager, never()).playPause(any())
    }

    @Test
    fun `KEYCODE_MEDIA_PAUSE calls pauseSuspend`() = runTest {
        sendMediaButtonEvent(KeyEvent.KEYCODE_MEDIA_PAUSE)
        testScope.advanceUntilIdle()

        verify(playbackManager).pauseSuspend(
            transientLoss = any(),
            sourceView = any(),
        )
    }

    @Test
    fun `KEYCODE_MEDIA_PLAY_PAUSE single tap calls playPause while playing`() {
        whenever(playbackManager.isPlaying()).thenReturn(true)

        sendMediaButtonEvent(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        testScope.advanceUntilIdle()

        verify(playbackManager).playPause(sourceView = any())
    }

    @Test
    fun `KEYCODE_MEDIA_PLAY_PAUSE resumes immediately while paused`() {
        whenever(playbackManager.isPlaying()).thenReturn(false)

        sendMediaButtonEvent(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        testScope.advanceUntilIdle()

        verify(playbackManager).playIfNotPlaying(sourceView = any())
        verify(playbackManager, never()).playPause(sourceView = any())
    }

    @Test
    fun `double tap with SKIP_FORWARD setting calls skipForwardSuspend`() = runTest {
        mockHeadphoneNextAction(HeadphoneAction.SKIP_FORWARD)
        mockSkipSettings()
        whenever(playbackManager.isPlaying()).thenReturn(true)

        sendMediaButtonEvent(KeyEvent.KEYCODE_MEDIA_NEXT)
        testScope.advanceUntilIdle()

        verify(playbackManager).skipForwardSuspend(
            sourceView = any(),
            jumpAmountSeconds = eq(30),
        )
    }

    @Test
    fun `triple tap with SKIP_BACK setting calls skipBackwardSuspend`() = runTest {
        mockHeadphonePreviousAction(HeadphoneAction.SKIP_BACK)
        mockSkipSettings()

        sendMediaButtonEvent(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        testScope.advanceUntilIdle()

        verify(playbackManager).skipBackwardSuspend(
            sourceView = any(),
            jumpAmountSeconds = eq(10),
        )
    }

    // --- PiP skip button tests ---

    @Test
    fun `KEYCODE_MEDIA_SKIP_FORWARD calls skipForwardSuspend directly`() = runTest {
        mockSkipSettings()

        sendMediaButtonEvent(KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD)
        testScope.advanceUntilIdle()

        verify(playbackManager).skipForwardSuspend(
            sourceView = any(),
            jumpAmountSeconds = eq(30),
        )
    }

    @Test
    fun `KEYCODE_MEDIA_SKIP_BACKWARD calls skipBackwardSuspend directly`() = runTest {
        mockSkipSettings()

        sendMediaButtonEvent(KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD)
        testScope.advanceUntilIdle()

        verify(playbackManager).skipBackwardSuspend(
            sourceView = any(),
            jumpAmountSeconds = eq(10),
        )
    }

    // --- onAddMediaItems resolved item tests ---

    @Test
    fun `onAddMediaItems with valid mediaId returns resolved MediaItem without playing`() = runTest {
        val episode = PodcastEpisode(
            uuid = "ep-uuid-1",
            title = "My Episode",
            duration = 3600.0,
            publishedDate = Date(),
            podcastUuid = "pod-uuid-1",
            imageUrl = "https://example.com/episode.jpg",
        )
        val podcast = au.com.shiftyjelly.pocketcasts.models.entity.Podcast(
            uuid = "pod-uuid-1",
            title = "My Podcast",
        )
        whenever(episodeManager.findEpisodeByUuid("ep-uuid-1")).thenReturn(episode)
        whenever(podcastManager.findPodcastByUuid("pod-uuid-1")).thenReturn(podcast)

        val mediaItem = MediaItem.Builder()
            .setMediaId("pod-uuid-1#ep-uuid-1")
            .build()

        val future = callback.onAddMediaItems(mockSession, mockController, listOf(mediaItem))
        testScope.advanceUntilIdle()

        val result = future.get()
        assertEquals(1, result.size)
        val resolved = result[0]
        assertEquals("pod-uuid-1#ep-uuid-1", resolved.mediaId)
        assertEquals("My Episode", resolved.mediaMetadata.title)
        assertEquals("My Podcast", resolved.mediaMetadata.artist)
        assertNotNull(resolved.mediaMetadata.artworkUri)
        assertTrue(resolved.mediaMetadata.isPlayable!!)

        verify(playbackManager, never()).playNowSync(
            episode = any(),
            forceStream = any(),
            showedStreamWarning = any(),
            sourceView = any(),
        )
        verify(playbackManager, never()).playQueueSuspend(sourceView = any(), showedStreamWarning = any())
    }

    @Test
    fun `onAddMediaItems with unknown episodeId returns empty list`() = runTest {
        whenever(episodeManager.findEpisodeByUuid("unknown-uuid")).thenReturn(null)

        val mediaItem = MediaItem.Builder()
            .setMediaId("pod#unknown-uuid")
            .build()

        val future = callback.onAddMediaItems(mockSession, mockController, listOf(mediaItem))
        testScope.advanceUntilIdle()

        val result = future.get()
        assertTrue(result.isEmpty())
    }

    @Test
    fun `playMediaId with current episode resumes queue instead of forcing player switch`() = runTest {
        val episode = PodcastEpisode(
            uuid = "ep-uuid-1",
            title = "My Episode",
            duration = 3600.0,
            publishedDate = Date(),
            podcastUuid = "pod-uuid-1",
        )
        whenever(episodeManager.findEpisodeByUuid("ep-uuid-1")).thenReturn(episode)
        whenever(playbackManager.getCurrentEpisode()).thenReturn(episode)

        callback.playMediaId("pod-uuid-1#ep-uuid-1", SourceView.UNKNOWN)
        testScope.advanceUntilIdle()

        verify(playbackManager).playQueueSuspend(
            sourceView = any(),
            showedStreamWarning = eq(false),
        )
        verify(playbackManager, never()).playNowSync(
            episode = any(),
            forceStream = any(),
            showedStreamWarning = any(),
            sourceView = any(),
        )
    }

    @Test
    fun `onAddMediaItems with UserEpisode returns item without podcast metadata`() = runTest {
        val episode = UserEpisode(
            uuid = "user-ep-1",
            title = "My Upload",
            publishedDate = Date(),
            artworkUrl = "https://example.com/user-art.jpg",
        )
        whenever(episodeManager.findEpisodeByUuid("user-ep-1")).thenReturn(episode)

        val mediaItem = MediaItem.Builder()
            .setMediaId("user#user-ep-1")
            .build()

        val future = callback.onAddMediaItems(mockSession, mockController, listOf(mediaItem))
        testScope.advanceUntilIdle()

        val result = future.get()
        assertEquals(1, result.size)
        val resolved = result[0]
        assertEquals("My Upload", resolved.mediaMetadata.title)
        assertTrue(resolved.mediaMetadata.isPlayable!!)
    }

    @Test
    fun `KEYCODE_MEDIA_FAST_FORWARD skips forward`() = runTest {
        mockSkipSettings()

        sendMediaButtonEvent(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)
        testScope.advanceUntilIdle()

        verify(playbackManager).skipForwardSuspend(
            sourceView = any(),
            jumpAmountSeconds = eq(30),
        )
    }

    @Test
    fun `KEYCODE_MEDIA_REWIND skips backward`() = runTest {
        mockSkipSettings()

        sendMediaButtonEvent(KeyEvent.KEYCODE_MEDIA_REWIND)
        testScope.advanceUntilIdle()

        verify(playbackManager).skipBackwardSuspend(
            sourceView = any(),
            jumpAmountSeconds = eq(10),
        )
    }

    @Test
    fun `KEYCODE_MEDIA_PAUSE from Android Auto reports Android Auto source`() = runTest {
        whenever(mockController.packageName).thenReturn(ANDROID_AUTO_PACKAGE_NAME)

        sendMediaButtonEvent(KeyEvent.KEYCODE_MEDIA_PAUSE)
        testScope.advanceUntilIdle()

        verify(playbackManager).pauseSuspend(
            transientLoss = any(),
            sourceView = eq(SourceView.ANDROID_AUTO),
        )
    }

    @Test
    fun `KEYCODE_MEDIA_PAUSE from another controller keeps media button source`() = runTest {
        whenever(mockController.packageName).thenReturn("com.example.controller")

        sendMediaButtonEvent(KeyEvent.KEYCODE_MEDIA_PAUSE)
        testScope.advanceUntilIdle()

        verify(playbackManager).pauseSuspend(
            transientLoss = any(),
            sourceView = eq(SourceView.MEDIA_BUTTON_BROADCAST_ACTION),
        )
    }

    @Test
    fun `KEYCODE_MEDIA_PLAY_PAUSE from Android Auto reports Android Auto source`() {
        whenever(mockController.packageName).thenReturn(ANDROID_AUTO_PACKAGE_NAME)
        whenever(playbackManager.isPlaying()).thenReturn(true)

        sendMediaButtonEvent(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        testScope.advanceUntilIdle()

        verify(playbackManager).playPause(SourceView.ANDROID_AUTO)
    }

    @Test
    fun `KEYCODE_MEDIA_PAUSE on Automotive reports Automotive source`() = runTest {
        callback = createCallback(isAutomotive = true)
        whenever(mockController.packageName).thenReturn("com.android.car.media")

        sendMediaButtonEvent(KeyEvent.KEYCODE_MEDIA_PAUSE)
        testScope.advanceUntilIdle()

        verify(playbackManager).pauseSuspend(
            transientLoss = any(),
            sourceView = eq(SourceView.AUTOMOTIVE),
        )
    }

    @Test
    fun `onCustomCommand skip forward from Android Auto reports Android Auto source`() = runTest {
        whenever(mockController.packageName).thenReturn(ANDROID_AUTO_PACKAGE_NAME)

        callback.onCustomCommand(
            mockSession,
            mockController,
            SessionCommand(APP_ACTION_SKIP_FWD, Bundle.EMPTY),
            Bundle.EMPTY,
        )
        testScope.advanceUntilIdle()

        verify(playbackManager).skipForwardSuspend(
            sourceView = eq(SourceView.ANDROID_AUTO),
            jumpAmountSeconds = isNull(),
        )
    }

    @Test
    fun `onCustomCommand skip back from another controller keeps unknown source`() = runTest {
        whenever(mockController.packageName).thenReturn("com.example.controller")

        callback.onCustomCommand(
            mockSession,
            mockController,
            SessionCommand(APP_ACTION_SKIP_BACK, Bundle.EMPTY),
            Bundle.EMPTY,
        )
        testScope.advanceUntilIdle()

        verify(playbackManager).skipBackwardSuspend(
            sourceView = eq(SourceView.UNKNOWN),
            jumpAmountSeconds = isNull(),
        )
    }

    @Test
    fun `onAddMediaItems search from Android Auto keeps search source`() = runTest {
        whenever(mockController.packageName).thenReturn(ANDROID_AUTO_PACKAGE_NAME)
        val mediaItem = MediaItem.Builder()
            .setRequestMetadata(
                MediaItem.RequestMetadata.Builder()
                    .setSearchQuery("test podcast")
                    .build(),
            )
            .build()

        callback.onAddMediaItems(mockSession, mockController, listOf(mediaItem))
        testScope.advanceUntilIdle()

        verify(actions).performPlayFromSearchSuspend("test podcast")
    }

    @Test
    fun `playMediaId with an unknown episode resumes the queue`() = runTest {
        whenever(episodeManager.findEpisodeByUuid("gone")).thenReturn(null)

        callback.playMediaId("pod#gone", SourceView.UNKNOWN)
        testScope.advanceUntilIdle()

        verify(playbackManager).playQueueSuspend(sourceView = eq(SourceView.UNKNOWN), showedStreamWarning = eq(false))
    }

    @Test
    fun `playMediaId with another episode plays it now with the given source`() = runTest {
        val episode = PodcastEpisode(uuid = "ep-uuid-1", publishedDate = Date(), podcastUuid = "pod-uuid-1")
        whenever(episodeManager.findEpisodeByUuid("ep-uuid-1")).thenReturn(episode)

        callback.playMediaId("pod-uuid-1#ep-uuid-1", SourceView.ANDROID_AUTO)
        testScope.advanceUntilIdle()

        verify(playbackManager).playNowSync(
            episode = eq(episode),
            forceStream = any(),
            showedStreamWarning = any(),
            sourceView = eq(SourceView.ANDROID_AUTO),
        )
    }

    // --- Helpers ---

    // This module's Robolectric resources lack the app strings, so the browse action messages are stubbed
    private val testContext by lazy {
        val application = RuntimeEnvironment.getApplication()
        val resources = spy(application.resources).also {
            doReturn("Added to Up Next").whenever(it).getString(LR.string.episode_added_to_up_next)
            doReturn("Removed from Up Next").whenever(it).getString(LR.string.episode_removed_from_up_next)
        }
        object : ContextWrapper(application) {
            override fun getResources() = resources
        }
    }

    private fun createCallback(isAutomotive: Boolean = false) = Media3SessionCallback(
        playbackManager = playbackManager,
        episodeManager = episodeManager,
        podcastManager = podcastManager,
        settings = settings,
        actions = actions,
        bookmarkHelper = bookmarkHelper,
        scopeProvider = { testScope },
        contextProvider = { testContext },
        isAutomotive = isAutomotive,
    )

    private fun sendMediaButtonEvent(keyCode: Int) {
        val keyEvent = KeyEvent(KeyEvent.ACTION_DOWN, keyCode)
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
            putExtra(Intent.EXTRA_KEY_EVENT, keyEvent)
        }
        callback.onMediaButtonEvent(mockSession, mockController, intent)
    }

    private fun mockHeadphoneNextAction(action: HeadphoneAction) {
        val setting = mock<au.com.shiftyjelly.pocketcasts.preferences.UserSetting<HeadphoneAction>>()
        whenever(setting.value).thenReturn(action)
        whenever(settings.headphoneControlsNextAction).thenReturn(setting)
    }

    private fun mockHeadphonePreviousAction(action: HeadphoneAction) {
        val setting = mock<au.com.shiftyjelly.pocketcasts.preferences.UserSetting<HeadphoneAction>>()
        whenever(setting.value).thenReturn(action)
        whenever(settings.headphoneControlsPreviousAction).thenReturn(setting)
    }

    private fun mockSkipSettings() {
        val skipForward = mock<au.com.shiftyjelly.pocketcasts.preferences.UserSetting<Int>>()
        whenever(skipForward.value).thenReturn(30)
        whenever(settings.skipForwardInSecs).thenReturn(skipForward)

        val skipBack = mock<au.com.shiftyjelly.pocketcasts.preferences.UserSetting<Int>>()
        whenever(skipBack.value).thenReturn(10)
        whenever(settings.skipBackInSecs).thenReturn(skipBack)
    }
}

private const val UP_NEXT_MEDIA_ID = "pod-uuid-1#ep-uuid-1"
