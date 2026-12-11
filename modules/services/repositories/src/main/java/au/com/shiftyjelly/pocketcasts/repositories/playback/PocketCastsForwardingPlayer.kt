package au.com.shiftyjelly.pocketcasts.repositories.playback

import android.net.Uri
import androidx.annotation.MainThread
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.HeartRating
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import au.com.shiftyjelly.pocketcasts.models.entity.BaseEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.Podcast
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.UserEpisode
import au.com.shiftyjelly.pocketcasts.repositories.extensions.getArtworkUrl
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Bridges the app's playback layer to Media3's [Player] interface.
 *
 * Wraps an ExoPlayer (from [SimplePlayer.exoPlayer]) and enriches it with
 * episode metadata so that a Media3 MediaSession can read the current media item
 * directly from the player. Media3 derives every listener event from the
 * [State] built in [getState], so changes only need to call [invalidateState].
 *
 * This player must only be accessed on the main thread, consistent with
 * ExoPlayer's threading requirements.
 *
 * **Player swapping** (local ↔ cast): Call [swapPlayer] to wrap a different
 * player in place. The session keeps this one instance for its whole life.
 */
@OptIn(UnstableApi::class)
class PocketCastsForwardingPlayer(
    wrappedPlayer: Player,
    private val onSkipForward: (() -> Unit)? = null,
    private val onSkipBack: (() -> Unit)? = null,
    private val onStop: (() -> Unit)? = null,
    private val onPlay: (() -> Unit)? = null,
    private val onPause: (() -> Unit)? = null,
    private val onSeekTo: ((Long) -> Unit)? = null,
    private val onPlayMediaItem: ((String) -> Unit)? = null,
    internal val playGuard: (() -> Boolean) = { true },
    private val isAutomotive: Boolean = false,
) : ForwardingSimpleBasePlayer(wrappedPlayer) {

    private val transportCommands = transportPlayerCommands(isAutomotive)

    // A player such as CastStatePlayer drives PlaybackManager itself, so play, pause, seek and stop go straight to it
    private var playerHandlesTransport = false

    internal val wrappedPlayer: Player
        get() = player

    private val isEmptyState: Boolean
        get() = isAutomotive && player.currentTimeline.isEmpty

    internal var currentMediaItem: MediaItem = MediaItem.EMPTY
        private set

    // The item a controller picked with setMediaItems, which the next play() starts instead of resuming
    private var pendingMediaId: String? = null

    /**
     * Indicates the player is in a transient loss state (e.g., audio focus lost temporarily).
     * Media3 has no built-in equivalent. The notification provider reads this to decide
     * whether to keep the foreground service alive.
     */
    var isTransientLoss: Boolean = false

    init {
        // Media3 builds its first state lazily, which would swallow the events of a change made before any read
        invalidateState()
    }

    /** Wraps [newPlayer] in place of the current one, keeping the metadata and transient loss state. */
    @MainThread
    fun swapPlayer(newPlayer: Player, playerHandlesTransport: Boolean = false) {
        this.playerHandlesTransport = playerHandlesTransport
        setPlayer(newPlayer)
    }

    /** Stops listening to the wrapped player, which outlives the session. */
    @MainThread
    fun detach() {
        setPlayer(SeedStatePlayer(player.applicationLooper))
    }

    /**
     * Updates the metadata exposed via [getCurrentMediaItem]. Call this when the
     * current episode changes or when metadata is refreshed (e.g., artwork loaded).
     *
     * @param showArtwork When false, artwork URI and data are omitted from the metadata.
     * @param useEpisodeArtwork When true, prefer episode-specific artwork; when false, use podcast artwork.
     * @param artworkData Pre-compressed artwork bytes (e.g. WebP). Compression should
     *   happen off the main thread before calling this method.
     */
    @MainThread
    fun updateMetadata(
        episode: BaseEpisode,
        podcast: Podcast?,
        showArtwork: Boolean = true,
        useEpisodeArtwork: Boolean = true,
        artworkData: ByteArray? = null,
        artworkUri: Uri? = if (showArtwork) resolveArtworkUri(episode, podcast, useEpisodeArtwork) else null,
        showRating: Boolean = true,
    ) {
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(episode.title)
            .setArtist(episode.displaySubtitle(podcast))
            .setAlbumTitle(podcast?.author?.takeIf { it.isNotEmpty() })
            .setGenre("Podcast")
            .setArtworkUri(artworkUri)
            .setDurationMs(episode.durationMs.toLong())
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
            .setUserRating(if (showRating && episode is PodcastEpisode) HeartRating(episode.isStarred) else null)

        if (showArtwork && artworkData != null) {
            metadataBuilder.setArtworkData(artworkData, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        }

        currentMediaItem = MediaItem.Builder()
            .setMediaId(episode.uuid)
            .setMediaMetadata(metadataBuilder.build())
            .build()
        invalidateState()
    }

    /**
     * Clears metadata when nothing is playing, so the session doesn't show stale info.
     */
    @MainThread
    fun clearMetadata(title: String? = null) {
        currentMediaItem = MediaItem.EMPTY.buildUpon()
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
            .build()
        pendingMediaId = null
        isTransientLoss = false
        invalidateState()
    }

    override fun getState(): State {
        val state = super.getState().buildUpon()
            .setAvailableCommands(if (isEmptyState) EMPTY_STATE_COMMANDS else transportCommands)
        if (isEmptyState || (currentMediaItem.mediaId.isEmpty() && player.currentTimeline.isEmpty)) {
            // Keeps a title such as "Nothing playing", which an empty playlist would otherwise drop
            return state.setPlaylist(Timeline.EMPTY, Tracks.EMPTY, currentMediaItem.mediaMetadata).build()
        }
        // The wrapped player's own item carries no metadata, so the playlist is the current item
        val item = MediaItemData.Builder(currentMediaItem.mediaId)
            .setMediaItem(currentMediaItem)
            .setMediaMetadata(currentMediaItem.mediaMetadata)
            .setDurationUs(durationUs())
            .setIsSeekable(true)
            .build()
        return state.setPlaylist(listOf(item)).setCurrentMediaItemIndex(0).build()
    }

    private fun durationUs(): Long {
        val durationMs = player.duration.takeIf { it != C.TIME_UNSET }
            ?: currentMediaItem.mediaMetadata.durationMs?.takeIf { it > 0 }
            ?: return C.TIME_UNSET
        return Util.msToUs(durationMs)
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (!playWhenReady) {
            transport(onPause)?.invoke() ?: player.pause()
        } else if (playGuard()) {
            val mediaId = pendingMediaId
            pendingMediaId = null
            if (onPlayMediaItem != null && mediaId != null) {
                onPlayMediaItem.invoke(mediaId)
            } else {
                // PlaybackManager drives the wrapped player, so calling both would play twice
                transport(onPlay)?.invoke() ?: player.play()
            }
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        // Stopping the wrapped player as well would release its decoders before PlaybackManager can pause it
        transport(onStop)?.invoke() ?: player.stop()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        seekCommand: @Player.Command Int,
    ): ListenableFuture<*> {
        when (seekCommand) {
            Player.COMMAND_SEEK_FORWARD, Player.COMMAND_SEEK_TO_NEXT -> {
                onSkipForward?.invoke() ?: return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
            }

            Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_TO_PREVIOUS -> {
                onSkipBack?.invoke() ?: return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
            }

            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM -> seekInCurrentItem(positionMs)

            else -> return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
        }
        return Futures.immediateVoidFuture()
    }

    private fun seekInCurrentItem(positionMs: Long) {
        transport(onSeekTo)?.invoke(positionMs)
        player.seekTo(positionMs)
    }

    // A controller picked an item: Media3 resolved it in onAddMediaItems and follows this with play()
    override fun handleSetMediaItems(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<*> {
        val item = mediaItems.firstOrNull() ?: return Futures.immediateVoidFuture()
        // Media3 drops the play() after a pick unless PLAY_PAUSE is available, which an empty AAOS session lacks
        if (isEmptyState) (player as? SeedStatePlayer)?.seed(positionMs = 0)
        currentMediaItem = item
        pendingMediaId = item.mediaId
        return Futures.immediateVoidFuture()
    }

    private fun <T> transport(callback: T?): T? = if (playerHandlesTransport) null else callback

    private fun resolveArtworkUri(episode: BaseEpisode, podcast: Podcast?, useEpisodeArtwork: Boolean): Uri? {
        return when (episode) {
            is PodcastEpisode -> {
                val url = if (useEpisodeArtwork) {
                    episode.imageUrl?.takeIf { it.isNotBlank() }
                        ?: podcast?.getArtworkUrl(480)?.takeIf { it.isNotBlank() }
                } else {
                    podcast?.getArtworkUrl(480)?.takeIf { it.isNotBlank() }
                }
                url?.let(Uri::parse)
            }

            is UserEpisode -> {
                episode.artworkUrl?.takeIf { it.isNotBlank() }?.let(Uri::parse)
            }
        }
    }

    private companion object {
        val EMPTY_STATE_COMMANDS: Player.Commands = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_SET_MEDIA_ITEM,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_METADATA,
            )
            .build()
    }
}
