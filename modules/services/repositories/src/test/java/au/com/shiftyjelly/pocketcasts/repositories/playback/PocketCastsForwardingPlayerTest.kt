package au.com.shiftyjelly.pocketcasts.repositories.playback

import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.HeartRating
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import au.com.shiftyjelly.pocketcasts.models.entity.Podcast
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.UserEpisode
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class PocketCastsForwardingPlayerTest {

    private lateinit var wrappedPlayer: FakeWrappedPlayer
    private lateinit var forwardingPlayer: PocketCastsForwardingPlayer

    @Before
    fun setUp() {
        wrappedPlayer = FakeWrappedPlayer()
        forwardingPlayer = PocketCastsForwardingPlayer(wrappedPlayer)
    }

    @Test
    fun `returns empty media item by default`() {
        assertEquals(MediaItem.EMPTY, forwardingPlayer.currentMediaItem)
    }

    @Test
    fun `returns empty media metadata by default`() {
        assertEquals(MediaMetadata.EMPTY, forwardingPlayer.mediaMetadata)
    }

    @Test
    fun `updateMetadata sets current media item with podcast episode`() {
        val episode = createPodcastEpisode(
            uuid = "ep-123",
            title = "My Episode",
            durationMs = 3600_000,
            imageUrl = "https://example.com/episode.jpg",
        )
        val podcast = createPodcast(
            title = "My Podcast",
            author = "Author Name",
        )

        forwardingPlayer.updateMetadata(episode, podcast)

        val mediaItem = forwardingPlayer.currentMediaItem
        assertEquals("ep-123", mediaItem.mediaId)

        val metadata = forwardingPlayer.mediaMetadata
        assertEquals("My Episode", metadata.title)
        assertEquals("My Podcast", metadata.artist)
        assertEquals("Author Name", metadata.albumTitle)
        assertEquals("Podcast", metadata.genre)
        assertEquals(Uri.parse("https://example.com/episode.jpg"), metadata.artworkUri)
        assertEquals(3600_000L, metadata.durationMs)
        assertEquals(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE, metadata.mediaType)
        assertFalse(metadata.isBrowsable!!)
        assertTrue(metadata.isPlayable!!)
    }

    @Test
    fun `updateMetadata uses podcast artwork when episode has no image`() {
        val episode = createPodcastEpisode(uuid = "ep-456", title = "No Image Episode", imageUrl = null)

        forwardingPlayer.updateMetadata(episode, createPodcast(title = "Podcast"))

        assertTrue(forwardingPlayer.mediaMetadata.artworkUri.toString().contains("480"))
    }

    @Test
    fun `updateMetadata with user episode`() {
        val episode = createUserEpisode(uuid = "user-ep-1", title = "My Upload", artworkUrl = "https://example.com/user-art.jpg")

        forwardingPlayer.updateMetadata(episode, null)

        val metadata = forwardingPlayer.mediaMetadata
        assertEquals("My Upload", metadata.title)
        assertEquals(Uri.parse("https://example.com/user-art.jpg"), metadata.artworkUri)
    }

    @Test
    fun `updateMetadata with null podcast omits album title`() {
        forwardingPlayer.updateMetadata(createPodcastEpisode(uuid = "ep-1", title = "Test"), null)

        assertNull(forwardingPlayer.mediaMetadata.albumTitle)
    }

    @Test
    fun `updateMetadata sets starred rating`() {
        forwardingPlayer.updateMetadata(createPodcastEpisode(uuid = "ep-1", title = "Starred", isStarred = true), null)

        assertTrue((forwardingPlayer.mediaMetadata.userRating as HeartRating).isHeart)
    }

    @Test
    fun `updateMetadata sets unstarred rating`() {
        forwardingPlayer.updateMetadata(createPodcastEpisode(uuid = "ep-1", title = "Unstarred", isStarred = false), null)

        assertFalse((forwardingPlayer.mediaMetadata.userRating as HeartRating).isHeart)
    }

    @Test
    fun `updateMetadata notifies listeners of metadata change`() {
        val listener = mock<Player.Listener>()
        forwardingPlayer.addListener(listener)

        forwardingPlayer.updateMetadata(createPodcastEpisode(uuid = "ep-1", title = "Test"), null)

        verify(listener).onMediaMetadataChanged(forwardingPlayer.mediaMetadata)
        verify(listener).onMediaItemTransition(eq(forwardingPlayer.currentMediaItem), any())
    }

    @Test
    fun `updateMetadata does not fire onMediaItemTransition when episode UUID unchanged`() {
        val listener = mock<Player.Listener>()
        forwardingPlayer.addListener(listener)

        forwardingPlayer.updateMetadata(createPodcastEpisode(uuid = "ep-1", title = "First"), null)
        forwardingPlayer.updateMetadata(createPodcastEpisode(uuid = "ep-1", title = "Updated"), null)

        verify(listener, times(2)).onMediaMetadataChanged(any())
        verify(listener, times(1)).onMediaItemTransition(any(), any())
    }

    @Test
    fun `updateMetadata fires onMediaItemTransition when episode UUID changes`() {
        val listener = mock<Player.Listener>()
        forwardingPlayer.addListener(listener)

        forwardingPlayer.updateMetadata(createPodcastEpisode(uuid = "ep-1", title = "First"), null)
        forwardingPlayer.updateMetadata(createPodcastEpisode(uuid = "ep-2", title = "Second"), null)

        verify(listener, times(2)).onMediaItemTransition(any(), any())
    }

    @Test
    fun `updateMetadata hides artwork when showArtwork is false`() {
        val episode = createPodcastEpisode(uuid = "ep-1", title = "Test", imageUrl = "https://example.com/art.jpg")

        forwardingPlayer.updateMetadata(episode, createPodcast(title = "Podcast"), showArtwork = false)

        assertNull(forwardingPlayer.mediaMetadata.artworkUri)
        assertNull(forwardingPlayer.mediaMetadata.artworkData)
    }

    @Test
    fun `updateMetadata shows artwork when showArtwork is true`() {
        val episode = createPodcastEpisode(uuid = "ep-1", title = "Test", imageUrl = "https://example.com/art.jpg")

        forwardingPlayer.updateMetadata(episode, createPodcast(title = "Podcast"), showArtwork = true)

        assertEquals(Uri.parse("https://example.com/art.jpg"), forwardingPlayer.mediaMetadata.artworkUri)
    }

    @Test
    fun `updateMetadata uses podcast artwork when useEpisodeArtwork is false`() {
        val episode = createPodcastEpisode(uuid = "ep-1", title = "Test", imageUrl = "https://example.com/episode-art.jpg")

        forwardingPlayer.updateMetadata(episode, createPodcast(title = "Podcast"), useEpisodeArtwork = false)

        val artworkUri = forwardingPlayer.mediaMetadata.artworkUri
        assertNotNull(artworkUri)
        assertFalse(artworkUri.toString().contains("episode-art"))
    }

    @Test
    fun `updateMetadata uses episode artwork when useEpisodeArtwork is true`() {
        val episode = createPodcastEpisode(uuid = "ep-1", title = "Test", imageUrl = "https://example.com/art.jpg")

        forwardingPlayer.updateMetadata(episode, createPodcast(title = "Podcast"), useEpisodeArtwork = true)

        assertEquals(Uri.parse("https://example.com/art.jpg"), forwardingPlayer.mediaMetadata.artworkUri)
    }

    @Test
    fun `available commands expose core controls and the queue`() {
        val commands = forwardingPlayer.availableCommands

        assertTrue(commands.contains(Player.COMMAND_PLAY_PAUSE))
        assertTrue(commands.contains(Player.COMMAND_SET_MEDIA_ITEM))
        assertTrue(commands.contains(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))
        assertTrue(commands.contains(Player.COMMAND_SEEK_FORWARD))
        assertTrue(commands.contains(Player.COMMAND_SEEK_BACK))
        assertTrue(commands.contains(Player.COMMAND_STOP))
        assertTrue(commands.contains(Player.COMMAND_GET_CURRENT_MEDIA_ITEM))
        assertTrue(commands.contains(Player.COMMAND_GET_METADATA))
        assertTrue(commands.contains(Player.COMMAND_GET_TIMELINE))
        assertTrue(commands.contains(Player.COMMAND_SEEK_TO_MEDIA_ITEM))
        assertFalse(commands.contains(Player.COMMAND_SEEK_TO_NEXT))
        assertFalse(commands.contains(Player.COMMAND_SEEK_TO_PREVIOUS))
        assertFalse(commands.contains(Player.COMMAND_PREPARE))
    }

    @Test
    fun `automotive empty timeline drops transport commands but keeps SET_MEDIA_ITEM`() {
        val commands = PocketCastsForwardingPlayer(FakeWrappedPlayer(hasItem = false), isAutomotive = true).availableCommands

        assertFalse(commands.contains(Player.COMMAND_PLAY_PAUSE))
        assertFalse(commands.contains(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))
        assertFalse(commands.contains(Player.COMMAND_STOP))
        assertTrue(commands.contains(Player.COMMAND_SET_MEDIA_ITEM))
        assertTrue(commands.contains(Player.COMMAND_GET_CURRENT_MEDIA_ITEM))
        assertTrue(commands.contains(Player.COMMAND_GET_METADATA))
        assertFalse(commands.contains(Player.COMMAND_GET_TIMELINE))
        assertFalse(commands.contains(Player.COMMAND_SEEK_TO_MEDIA_ITEM))
    }

    @Test
    fun `automotive empty timeline reports command availability from its own commands`() {
        val forwarding = PocketCastsForwardingPlayer(FakeWrappedPlayer(hasItem = false), isAutomotive = true)

        assertTrue(forwarding.isCommandAvailable(Player.COMMAND_GET_METADATA))
        assertTrue(forwarding.isCommandAvailable(Player.COMMAND_GET_CURRENT_MEDIA_ITEM))
        assertFalse(forwarding.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))
    }

    @Test
    fun `automotive player with media offers next and previous`() {
        val forwarding = PocketCastsForwardingPlayer(wrappedPlayer, isAutomotive = true)

        assertTrue(forwarding.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
        assertTrue(forwarding.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS))
        assertTrue(forwarding.isCommandAvailable(Player.COMMAND_SEEK_FORWARD))
        assertTrue(forwarding.isCommandAvailable(Player.COMMAND_SEEK_BACK))
    }

    @Test
    fun `non-automotive player does not offer next and previous even when the wrapped player does`() {
        assertFalse(forwardingPlayer.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
        assertFalse(forwardingPlayer.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS))
    }

    @Test
    fun `automotive empty timeline reports null current media item`() {
        val forwarding: Player = PocketCastsForwardingPlayer(FakeWrappedPlayer(hasItem = false), isAutomotive = true)

        assertNull(forwarding.currentMediaItem)
    }

    @Test
    fun `non-automotive keeps full commands even with empty timeline`() {
        val commands = PocketCastsForwardingPlayer(FakeWrappedPlayer(hasItem = false)).availableCommands

        assertTrue(commands.contains(Player.COMMAND_PLAY_PAUSE))
    }

    @Test
    fun `clearMetadata resets to empty metadata`() {
        forwardingPlayer.updateMetadata(createPodcastEpisode(uuid = "ep-1", title = "Test"), null)

        forwardingPlayer.clearMetadata()

        assertEquals(MediaItem.EMPTY, forwardingPlayer.currentMediaItem)
        assertEquals(MediaMetadata.EMPTY, forwardingPlayer.mediaMetadata)
    }

    @Test
    fun `clearMetadata with title exposes only the title`() {
        val listener = mock<Player.Listener>()
        forwardingPlayer.addListener(listener)
        forwardingPlayer.updateMetadata(createPodcastEpisode(uuid = "ep-1", title = "Test"), null)

        forwardingPlayer.clearMetadata(title = "Choose an episode to play")

        val expected = MediaMetadata.Builder().setTitle("Choose an episode to play").build()
        assertEquals(expected, forwardingPlayer.mediaMetadata)
        assertEquals(MediaItem.DEFAULT_MEDIA_ID, forwardingPlayer.currentMediaItem.mediaId)
        verify(listener).onMediaMetadataChanged(expected)
    }

    @Test
    fun `clearMetadata title survives an empty automotive session`() {
        val forwarding = PocketCastsForwardingPlayer(FakeWrappedPlayer(hasItem = false), isAutomotive = true)

        forwarding.clearMetadata(title = "Nothing playing")

        assertEquals("Nothing playing", forwarding.mediaMetadata.title)
    }

    @Test
    fun `duration falls back to metadata when player reports unset`() {
        forwardingPlayer.updateMetadata(createPodcastEpisode(uuid = "ep-1", title = "Test", durationMs = 120_000), null)

        assertEquals(120_000L, forwardingPlayer.duration)
    }

    @Test
    fun `duration prefers player duration when available`() {
        val player = PocketCastsForwardingPlayer(FakeWrappedPlayer(durationMs = 90_000L))

        player.updateMetadata(createPodcastEpisode(uuid = "ep-1", title = "Test", durationMs = 120_000), null)

        assertEquals(90_000L, player.duration)
    }

    @Test
    fun `duration returns TIME_UNSET when nothing available`() {
        assertEquals(C.TIME_UNSET, forwardingPlayer.duration)
    }

    @Test
    fun `isTransientLoss defaults to false`() {
        assertFalse(forwardingPlayer.isTransientLoss)
    }

    @Test
    fun `swapPlayer keeps the metadata and transient loss state`() {
        forwardingPlayer.updateMetadata(createPodcastEpisode(uuid = "ep-1", title = "Preserved"), null)
        forwardingPlayer.isTransientLoss = true
        val newWrappedPlayer = FakeWrappedPlayer()

        forwardingPlayer.swapPlayer(newWrappedPlayer)

        assertSame(newWrappedPlayer, forwardingPlayer.wrappedPlayer)
        assertEquals("ep-1", forwardingPlayer.currentMediaItem.mediaId)
        assertEquals("Preserved", forwardingPlayer.mediaMetadata.title)
        assertTrue(forwardingPlayer.isTransientLoss)
    }

    @Test
    fun `swapPlayer to an empty automotive player shows the empty state`() {
        val player = PocketCastsForwardingPlayer(wrappedPlayer, isAutomotive = true)

        player.swapPlayer(FakeWrappedPlayer(hasItem = false))

        assertNull((player as Player).currentMediaItem)
        val commands = player.availableCommands
        assertFalse(commands.contains(Player.COMMAND_PLAY_PAUSE))
        assertFalse(commands.contains(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))
        assertFalse(commands.contains(Player.COMMAND_STOP))
        assertTrue(commands.contains(Player.COMMAND_SET_MEDIA_ITEM))
    }

    @Test
    fun `swapPlayer reads state from the new player`() {
        forwardingPlayer.swapPlayer(FakeWrappedPlayer(seekForwardIncrementMs = 45_000L))

        assertEquals(45_000L, forwardingPlayer.seekForwardIncrement)
    }

    @Test
    fun `swapPlayer keeps the callbacks`() {
        var stopCalled = false
        var seekPosition: Long? = null
        var skipForwardCalled = false
        val player = PocketCastsForwardingPlayer(
            wrappedPlayer = wrappedPlayer,
            onStop = { stopCalled = true },
            onSeekTo = { seekPosition = it },
            onSkipForward = { skipForwardCalled = true },
        )
        val newWrappedPlayer = FakeWrappedPlayer()

        player.swapPlayer(newWrappedPlayer)
        player.stop()
        player.seekTo(77_000L)
        player.seekForward()

        assertTrue(stopCalled)
        assertEquals(77_000L, seekPosition)
        assertTrue(skipForwardCalled)
        assertFalse("stop" in newWrappedPlayer.calls)
    }

    @Test
    fun `a player that handles transport receives play, pause, seek and stop directly`() {
        var callbackCount = 0
        val player = PocketCastsForwardingPlayer(
            wrappedPlayer = wrappedPlayer,
            onPlay = { callbackCount++ },
            onPause = { callbackCount++ },
            onStop = { callbackCount++ },
            onSeekTo = { callbackCount++ },
        )
        val castPlayer = FakeWrappedPlayer()

        player.swapPlayer(castPlayer, playerHandlesTransport = true)
        player.play()
        player.pause()
        player.seekTo(5_000L)
        player.stop()

        assertEquals(0, callbackCount)
        assertEquals(listOf("play", "pause", "seekTo:5000", "stop"), castPlayer.calls)
    }

    @Test
    fun `callbacks come back after swapping away from a player that handles transport`() {
        var playCount = 0
        val player = PocketCastsForwardingPlayer(wrappedPlayer = wrappedPlayer, onPlay = { playCount++ })
        player.swapPlayer(FakeWrappedPlayer(), playerHandlesTransport = true)
        val localPlayer = FakeWrappedPlayer()

        player.swapPlayer(localPlayer)
        player.play()

        assertEquals(1, playCount)
        assertTrue(localPlayer.calls.isEmpty())
    }

    @Test
    fun `seekToNext delegates to skip lambda when provided`() {
        var skipForwardCalled = false
        val player = PocketCastsForwardingPlayer(wrappedPlayer, onSkipForward = { skipForwardCalled = true }, isAutomotive = true)

        player.seekToNext()

        assertTrue(skipForwardCalled)
        assertTrue(wrappedPlayer.calls.isEmpty())
    }

    @Test
    fun `seekToPrevious delegates to skip lambda when provided`() {
        var skipBackCalled = false
        val player = PocketCastsForwardingPlayer(wrappedPlayer, onSkipBack = { skipBackCalled = true }, isAutomotive = true)

        player.seekToPrevious()

        assertTrue(skipBackCalled)
        assertTrue(wrappedPlayer.calls.isEmpty())
    }

    @Test
    fun `seekForward delegates to skip forward lambda when provided`() {
        var skipForwardCalled = false
        val player = PocketCastsForwardingPlayer(wrappedPlayer, onSkipForward = { skipForwardCalled = true })

        player.seekForward()

        assertTrue(skipForwardCalled)
        assertTrue(wrappedPlayer.calls.isEmpty())
    }

    @Test
    fun `seekBack delegates to skip back lambda when provided`() {
        var skipBackCalled = false
        val player = PocketCastsForwardingPlayer(wrappedPlayer, onSkipBack = { skipBackCalled = true })

        player.seekBack()

        assertTrue(skipBackCalled)
        assertTrue(wrappedPlayer.calls.isEmpty())
    }

    @Test
    fun `seek and skip commands fall back to the wrapped player without lambdas`() {
        val player = PocketCastsForwardingPlayer(wrappedPlayer, isAutomotive = true)

        player.seekForward()
        player.seekBack()
        player.seekToNext()
        player.seekToPrevious()

        assertEquals(listOf("seekForward", "seekBack", "seekToNext", "seekToPrevious"), wrappedPlayer.calls)
    }

    @Test
    fun `seekTo delegates to onSeekTo callback and the wrapped player`() {
        var seekPosition: Long? = null
        val player = PocketCastsForwardingPlayer(wrappedPlayer, onSeekTo = { seekPosition = it })

        player.seekTo(42_000L)

        assertEquals(42_000L, seekPosition)
        assertEquals(listOf("seekTo:42000"), wrappedPlayer.calls)
    }

    @Test
    fun `seekTo the current media item delegates to onSeekTo callback`() {
        var seekPosition: Long? = null
        val player = PocketCastsForwardingPlayer(wrappedPlayer, onSeekTo = { seekPosition = it })

        player.seekTo(0, 99_000L)

        assertEquals(99_000L, seekPosition)
        assertEquals(listOf("seekTo:99000"), wrappedPlayer.calls)
    }

    @Test
    fun `stop calls onStop callback instead of wrapped player when provided`() {
        var stopCalled = false
        val player = PocketCastsForwardingPlayer(wrappedPlayer, onStop = { stopCalled = true })

        player.stop()

        assertTrue(stopCalled)
        assertTrue(wrappedPlayer.calls.isEmpty())
    }

    @Test
    fun `stop delegates to wrapped player when onStop is null`() {
        forwardingPlayer.stop()

        assertEquals(listOf("stop"), wrappedPlayer.calls)
    }

    @Test
    fun `play blocked when playGuard returns false`() {
        var onPlayCalled = false
        val player = PocketCastsForwardingPlayer(wrappedPlayer, onPlay = { onPlayCalled = true }, playGuard = { false })

        player.play()

        assertFalse(onPlayCalled)
        assertTrue(wrappedPlayer.calls.isEmpty())
    }

    @Test
    fun `play delegates to wrapped player when playGuard true and no onPlay`() {
        forwardingPlayer.play()

        assertEquals(listOf("play"), wrappedPlayer.calls)
    }

    @Test
    fun `play calls onPlay callback instead of wrapped player`() {
        var onPlayCalled = false
        val player = PocketCastsForwardingPlayer(wrappedPlayer, onPlay = { onPlayCalled = true })

        player.play()

        assertTrue(onPlayCalled)
        assertTrue(wrappedPlayer.calls.isEmpty())
    }

    @Test
    fun `pause calls onPause callback instead of wrapped player`() {
        var onPauseCalled = false
        val player = PocketCastsForwardingPlayer(wrappedPlayer, onPause = { onPauseCalled = true })

        player.pause()

        assertTrue(onPauseCalled)
        assertTrue(wrappedPlayer.calls.isEmpty())
    }

    @Test
    fun `pause delegates to wrapped player when onPause is null`() {
        forwardingPlayer.pause()

        assertEquals(listOf("pause"), wrappedPlayer.calls)
    }

    @Test
    fun `play asks to play the item the controller picked`() {
        val playedMediaIds = mutableListOf<String>()
        var playCount = 0
        val player = PocketCastsForwardingPlayer(
            wrappedPlayer = wrappedPlayer,
            onPlay = { playCount++ },
            onPlayMediaItem = { playedMediaIds += it },
        )

        player.setMediaItems(mutableListOf(queueItem("podcast#episode")))
        player.play()

        assertEquals(listOf("podcast#episode"), playedMediaIds)
        assertEquals(0, playCount)
    }

    @Test
    fun `play with nothing picked falls back to onPlay`() {
        val playedMediaIds = mutableListOf<String>()
        var playCount = 0
        val player = PocketCastsForwardingPlayer(
            wrappedPlayer = wrappedPlayer,
            onPlay = { playCount++ },
            onPlayMediaItem = { playedMediaIds += it },
        )

        player.play()

        assertTrue(playedMediaIds.isEmpty())
        assertEquals(1, playCount)
    }

    @Test
    fun `play blocked by playGuard does not play the picked item`() {
        val playedMediaIds = mutableListOf<String>()
        val player = PocketCastsForwardingPlayer(
            wrappedPlayer = wrappedPlayer,
            onPlayMediaItem = { playedMediaIds += it },
            playGuard = { false },
        )

        player.setMediaItems(mutableListOf(queueItem("podcast#episode")))
        player.play()

        assertTrue(playedMediaIds.isEmpty())
        assertTrue(wrappedPlayer.calls.isEmpty())
    }

    @Test
    fun `a picked item is played once and later plays resume`() {
        val playedMediaIds = mutableListOf<String>()
        var playCount = 0
        val player = PocketCastsForwardingPlayer(
            wrappedPlayer = wrappedPlayer,
            onPlay = { playCount++ },
            onPlayMediaItem = { playedMediaIds += it },
        )

        player.setMediaItems(mutableListOf(queueItem("picked")))
        player.play()
        player.play()

        assertEquals(listOf("picked"), playedMediaIds)
        assertEquals(1, playCount)
    }

    @Test
    fun `a metadata refresh before play keeps the pick`() {
        val playedMediaIds = mutableListOf<String>()
        var playCount = 0
        val player = PocketCastsForwardingPlayer(
            wrappedPlayer = wrappedPlayer,
            onPlay = { playCount++ },
            onPlayMediaItem = { playedMediaIds += it },
        )

        player.setMediaItems(mutableListOf(queueItem("picked")))
        player.updateMetadata(createPodcastEpisode(uuid = "other"), podcast = null)
        player.play()

        assertEquals(listOf("picked"), playedMediaIds)
        assertEquals(0, playCount)
    }

    @Test
    fun `setMediaItems shows the picked item and fires listener events`() {
        val listener = mock<Player.Listener>()
        forwardingPlayer.addListener(listener)
        val metadata = MediaMetadata.Builder().setTitle("Resolved Episode").setArtist("Podcast Name").setIsPlayable(true).build()
        val mediaItem = MediaItem.Builder().setMediaId("ep-resolved").setMediaMetadata(metadata).build()

        forwardingPlayer.setMediaItems(mutableListOf(mediaItem))

        assertEquals("ep-resolved", forwardingPlayer.currentMediaItem.mediaId)
        assertEquals("Resolved Episode", forwardingPlayer.mediaMetadata.title)
        verify(listener).onMediaMetadataChanged(metadata)
        verify(listener).onMediaItemTransition(eq(forwardingPlayer.currentMediaItem), any())
    }

    @Test
    fun `setMediaItems and prepare do not reach the wrapped player`() {
        forwardingPlayer.setMediaItems(mutableListOf(queueItem("ep-1")))
        forwardingPlayer.prepare()

        assertTrue(wrappedPlayer.calls.isEmpty())
    }

    @Test
    fun `setMediaItems with the same item does not fire events again`() {
        val listener = mock<Player.Listener>()
        forwardingPlayer.addListener(listener)

        forwardingPlayer.setMediaItems(mutableListOf(queueItem("ep-same")))
        forwardingPlayer.setMediaItems(mutableListOf(queueItem("ep-same")))

        verify(listener, times(1)).onMediaMetadataChanged(any())
        verify(listener, times(1)).onMediaItemTransition(any(), any())
    }

    @Test
    fun `timeline is empty when nothing is shown and the wrapped player is empty`() {
        assertTrue(PocketCastsForwardingPlayer(FakeWrappedPlayer(hasItem = false)).currentTimeline.isEmpty)
    }

    @Test
    fun `updateQueue exposes the current episode followed by Up Next in the timeline`() {
        forwardingPlayer.updateMetadata(createPodcastEpisode(uuid = "current"), podcast = null)

        forwardingPlayer.updateQueue(listOf(queueItem("next-1"), queueItem("next-2")))

        assertEquals(listOf("current", "next-1", "next-2"), forwardingPlayer.currentTimeline.mediaIds())
        assertEquals(0, forwardingPlayer.currentMediaItemIndex)
        assertEquals(3, forwardingPlayer.mediaItemCount)
        assertEquals("next-2", forwardingPlayer.getMediaItemAt(2).mediaId)
    }

    @Test
    fun `timeline shows the current episode alone when Up Next is empty`() {
        forwardingPlayer.updateMetadata(createPodcastEpisode(uuid = "current"), podcast = null)

        assertEquals(listOf("current"), forwardingPlayer.currentTimeline.mediaIds())
    }

    @Test
    fun `queue title comes from the caller and survives a player swap`() {
        val player = PocketCastsForwardingPlayer(wrappedPlayer, queueTitle = "À suivre")

        assertEquals("À suivre", player.playlistMetadata.title)
        player.swapPlayer(FakeWrappedPlayer())
        assertEquals("À suivre", player.playlistMetadata.title)
    }

    @Test
    fun `updateQueue notifies listeners of the playlist change`() {
        forwardingPlayer.updateMetadata(createPodcastEpisode(uuid = "current"), podcast = null)
        val listener = mock<Player.Listener>()
        forwardingPlayer.addListener(listener)

        forwardingPlayer.updateQueue(listOf(queueItem("next-1")))

        verify(listener).onTimelineChanged(any(), eq(Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED))
    }

    @Test
    fun `updateQueue with an unchanged queue does not notify listeners`() {
        forwardingPlayer.updateMetadata(createPodcastEpisode(uuid = "current"), podcast = null)
        val listener = mock<Player.Listener>()
        forwardingPlayer.addListener(listener)

        forwardingPlayer.updateQueue(listOf(queueItem("next-1")))
        forwardingPlayer.updateQueue(listOf(queueItem("next-1")))

        verify(listener, times(1)).onTimelineChanged(any(), any())
    }

    @Test
    fun `a new current episode re-publishes the queue timeline`() {
        forwardingPlayer.updateMetadata(createPodcastEpisode(uuid = "previous"), podcast = null)
        forwardingPlayer.updateQueue(listOf(queueItem("next-1")))
        val listener = mock<Player.Listener>()
        forwardingPlayer.addListener(listener)

        forwardingPlayer.updateMetadata(createPodcastEpisode(uuid = "current"), podcast = null)

        val timelines = argumentCaptor<Timeline>()
        verify(listener).onTimelineChanged(timelines.capture(), eq(Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED))
        assertEquals(listOf("current", "next-1"), timelines.firstValue.mediaIds())
    }

    @Test
    fun `wrapped player state changes reach listeners with the queue kept`() {
        forwardingPlayer.updateMetadata(createPodcastEpisode(uuid = "current"), podcast = null)
        forwardingPlayer.updateQueue(listOf(queueItem("next-1")))
        val listener = mock<Player.Listener>()
        forwardingPlayer.addListener(listener)

        wrappedPlayer.startPlaying()
        // Wrapped player events reach the forwarding player through onEvents, which Media3 posts to the looper
        shadowOf(Looper.getMainLooper()).idle()

        verify(listener).onIsPlayingChanged(true)
        assertEquals(listOf("current", "next-1"), forwardingPlayer.currentTimeline.mediaIds())
    }

    @Test
    fun `selecting a queue item skips to that episode`() {
        val skippedTo = mutableListOf<String>()
        val player = PocketCastsForwardingPlayer(wrappedPlayer, onSkipToQueueItem = { skippedTo += it })
        player.updateMetadata(createPodcastEpisode(uuid = "current"), podcast = null)
        player.updateQueue(listOf(queueItem("next-1"), queueItem("next-2")))

        player.seekToDefaultPosition(2)
        player.seekTo(1, 5_000L)

        assertEquals(listOf("next-2", "next-1"), skippedTo)
        assertTrue(wrappedPlayer.calls.isEmpty())
    }

    @Test
    fun `selecting the current queue item does not skip or restart it`() {
        val skippedTo = mutableListOf<String>()
        val player = PocketCastsForwardingPlayer(wrappedPlayer, onSkipToQueueItem = { skippedTo += it })
        player.updateMetadata(createPodcastEpisode(uuid = "current"), podcast = null)
        player.updateQueue(listOf(queueItem("next-1")))

        player.seekToDefaultPosition(0)

        assertTrue(skippedTo.isEmpty())
        assertTrue(wrappedPlayer.calls.isEmpty())
    }

    @Test
    fun `selecting a queue item that is not shown does nothing`() {
        val skippedTo = mutableListOf<String>()
        val player = PocketCastsForwardingPlayer(wrappedPlayer, onSkipToQueueItem = { skippedTo += it })
        player.updateQueue(listOf(queueItem("next-1")))
        player.clearMetadata()

        player.seekToDefaultPosition(1)

        assertTrue(skippedTo.isEmpty())
    }

    @Test
    fun `swapPlayer keeps the queue and skip callback`() {
        val skippedTo = mutableListOf<String>()
        val player = PocketCastsForwardingPlayer(wrappedPlayer, onSkipToQueueItem = { skippedTo += it })
        player.updateMetadata(createPodcastEpisode(uuid = "current"), podcast = null)
        player.updateQueue(listOf(queueItem("next-1")))

        player.swapPlayer(FakeWrappedPlayer())
        player.seekToDefaultPosition(1)

        assertEquals(2, player.currentTimeline.windowCount)
        assertEquals(listOf("next-1"), skippedTo)
    }

    @Test
    fun `automotive empty state hides the queue`() {
        val forwarding = PocketCastsForwardingPlayer(FakeWrappedPlayer(hasItem = false), isAutomotive = true)

        forwarding.updateQueue(listOf(queueItem("next-1")))

        assertTrue(forwarding.currentTimeline.isEmpty)
    }

    @Test
    fun `automotive queue appears once the placeholder player is seeded`() {
        val seedPlayer = SeedStatePlayer(Looper.getMainLooper())
        val forwarding = PocketCastsForwardingPlayer(seedPlayer, isAutomotive = true)
        forwarding.updateQueue(listOf(queueItem("next-1")))
        assertTrue(forwarding.currentTimeline.isEmpty)

        seedPlayer.seed(positionMs = 0)
        forwarding.updateMetadata(createPodcastEpisode(uuid = "current"), podcast = null)

        assertEquals(listOf("current", "next-1"), forwarding.currentTimeline.mediaIds())
        assertTrue(forwarding.availableCommands.contains(Player.COMMAND_GET_TIMELINE))
    }

    @Test
    fun `a stale queue that still lists the new current episode does not duplicate it`() {
        val skippedTo = mutableListOf<String>()
        val player = PocketCastsForwardingPlayer(wrappedPlayer, onSkipToQueueItem = { skippedTo += it })
        player.updateQueue(listOf(queueItem("next-1"), queueItem("next-2")))

        player.updateMetadata(createPodcastEpisode(uuid = "next-1"), podcast = null)

        assertEquals(listOf("next-1", "next-2"), player.currentTimeline.mediaIds())
        assertEquals(2, player.mediaItemCount)
        assertEquals("next-2", player.getMediaItemAt(1).mediaId)
        player.seekToDefaultPosition(1)
        assertEquals(listOf("next-2"), skippedTo)
    }

    @Test
    fun `a picked browse item that is also in Up Next is not listed twice`() {
        forwardingPlayer.setMediaItems(mutableListOf(queueItem("upnext#next-1")))

        forwardingPlayer.updateQueue(listOf(queueItem("next-1"), queueItem("next-2")))

        assertEquals(listOf("upnext#next-1", "next-2"), forwardingPlayer.currentTimeline.mediaIds())
    }

    @Test
    fun `play after selecting a queue item does not replay the episode it replaces`() {
        val playedMediaIds = mutableListOf<String>()
        var playCount = 0
        val player = PocketCastsForwardingPlayer(
            wrappedPlayer = wrappedPlayer,
            onPlay = { playCount++ },
            onPlayMediaItem = { playedMediaIds += it },
            onSkipToQueueItem = {},
        )
        player.setMediaItems(mutableListOf(queueItem("current")))
        player.updateQueue(listOf(queueItem("next-1")))

        player.seekToDefaultPosition(1)
        player.play()

        assertTrue(playedMediaIds.isEmpty())
        assertEquals(1, playCount)
    }

    @Test
    fun `picking an item on an empty automotive session makes play available`() {
        val forwarding = PocketCastsForwardingPlayer(SeedStatePlayer(Looper.getMainLooper()), isAutomotive = true)
        assertFalse(forwarding.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))

        forwarding.setMediaItems(mutableListOf(queueItem("picked")))

        assertTrue(forwarding.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))
        assertEquals(listOf("picked"), forwarding.currentTimeline.mediaIds())
    }

    @Test
    fun `clearMetadata republishes the timeline without the old episode or queue`() {
        forwardingPlayer.updateMetadata(createPodcastEpisode(uuid = "current"), podcast = null)
        forwardingPlayer.updateQueue(listOf(queueItem("next-1")))
        val listener = mock<Player.Listener>()
        forwardingPlayer.addListener(listener)

        forwardingPlayer.clearMetadata()

        val timelines = argumentCaptor<Timeline>()
        verify(listener).onTimelineChanged(timelines.capture(), eq(Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED))
        assertEquals(listOf(MediaItem.DEFAULT_MEDIA_ID), timelines.firstValue.mediaIds())
    }

    private fun queueItem(uuid: String) = MediaItem.Builder()
        .setMediaId(uuid)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(uuid).setDurationMs(60_000L).build())
        .build()

    private fun Timeline.mediaIds(): List<String> {
        val window = Timeline.Window()
        return (0 until windowCount).map { getWindow(it, window).mediaItem.mediaId }
    }

    private fun createPodcastEpisode(
        uuid: String = "test-uuid",
        title: String = "Test Episode",
        durationMs: Int = 60_000,
        imageUrl: String? = null,
        isStarred: Boolean = false,
    ): PodcastEpisode {
        return PodcastEpisode(
            uuid = uuid,
            title = title,
            duration = durationMs.toDouble() / 1000.0,
            publishedDate = Date(),
            podcastUuid = "podcast-uuid",
            imageUrl = imageUrl,
            isStarred = isStarred,
        )
    }

    private fun createUserEpisode(
        uuid: String = "user-uuid",
        title: String = "User Episode",
        artworkUrl: String? = null,
    ): UserEpisode {
        return UserEpisode(
            uuid = uuid,
            title = title,
            artworkUrl = artworkUrl,
            publishedDate = Date(),
        )
    }

    private fun createPodcast(
        title: String = "Test Podcast",
        author: String = "",
    ): Podcast {
        return Podcast(
            uuid = "podcast-uuid",
            title = title,
            author = author,
        )
    }
}

// Stands in for ExoPlayer: one item, every command, and a record of the calls it receives
@OptIn(UnstableApi::class)
private class FakeWrappedPlayer(
    private val hasItem: Boolean = true,
    private val durationMs: Long = C.TIME_UNSET,
    private val seekForwardIncrementMs: Long = 30_000L,
) : SimpleBasePlayer(Looper.getMainLooper()) {

    val calls = mutableListOf<String>()
    private var playing = false

    fun startPlaying() {
        playing = true
        invalidateState()
    }

    override fun getState(): State {
        val state = State.Builder()
            .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .setSeekForwardIncrementMs(seekForwardIncrementMs)
        if (!hasItem) return state.setPlaybackState(STATE_IDLE).build()
        val durationUs = if (durationMs == C.TIME_UNSET) C.TIME_UNSET else Util.msToUs(durationMs)
        return state
            .setPlaylist(listOf(MediaItemData.Builder("wrapped").setMediaItem(MediaItem.EMPTY).setDurationUs(durationUs).build()))
            .setPlaybackState(STATE_READY)
            .setPlayWhenReady(playing, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> = record(if (playWhenReady) "play" else "pause")

    override fun handleStop(): ListenableFuture<*> = record("stop")

    override fun handlePrepare(): ListenableFuture<*> = record("prepare")

    override fun handleSetMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> = record("setMediaItems")

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: @Player.Command Int): ListenableFuture<*> {
        return record(
            when (seekCommand) {
                Player.COMMAND_SEEK_FORWARD -> "seekForward"
                Player.COMMAND_SEEK_BACK -> "seekBack"
                Player.COMMAND_SEEK_TO_NEXT -> "seekToNext"
                Player.COMMAND_SEEK_TO_PREVIOUS -> "seekToPrevious"
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM -> "seekTo:$positionMs"
                else -> "seek:$seekCommand:$mediaItemIndex:$positionMs"
            },
        )
    }

    private fun record(call: String): ListenableFuture<*> {
        calls += call
        return Futures.immediateVoidFuture()
    }
}
