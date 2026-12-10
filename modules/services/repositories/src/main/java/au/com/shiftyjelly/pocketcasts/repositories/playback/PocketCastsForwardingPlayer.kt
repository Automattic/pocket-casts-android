package au.com.shiftyjelly.pocketcasts.repositories.playback

import android.net.Uri
import android.os.Looper
import androidx.annotation.MainThread
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.FlagSet
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.HeartRating
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import au.com.shiftyjelly.pocketcasts.models.entity.BaseEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.Podcast
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.UserEpisode
import au.com.shiftyjelly.pocketcasts.repositories.extensions.getArtworkUrl

/**
 * Bridges the app's playback layer to Media3's [Player] interface.
 *
 * Wraps an ExoPlayer (from [SimplePlayer.exoPlayer]) and enriches it with
 * episode metadata so that a Media3 MediaSession can read the current media item
 * directly from the player.
 *
 * This player must only be accessed on the main thread, consistent with
 * ExoPlayer's threading requirements.
 *
 * **Player swapping** (local ↔ cast): Call [swapPlayer] to create a new
 * [PocketCastsForwardingPlayer] wrapping a different player while preserving
 * metadata state. The caller then installs the new player on the MediaSession
 * via `MediaSession.setPlayer()`.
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
) : ForwardingPlayer(wrappedPlayer) {

    private val isEmptyState: Boolean
        get() = isAutomotive && super.getCurrentTimeline().isEmpty

    internal var currentMediaItem: MediaItem = MediaItem.EMPTY
    internal var previousMediaId: String? = null

    // The item a controller picked with setMediaItems, which the next play() starts instead of resuming
    private var pendingMediaId: String? = null

    /**
     * Indicates the player is in a transient loss state (e.g., audio focus lost temporarily).
     * Media3 has no built-in equivalent. The notification provider reads this to decide
     * whether to keep the foreground service alive.
     */
    var isTransientLoss: Boolean = false

    /**
     * Creates a new [PocketCastsForwardingPlayer] wrapping [newPlayer] while
     * preserving the current metadata and transient loss state.
     *
     * After calling this, install the returned player on the MediaSession:
     * ```
     * val newForwardingPlayer = forwardingPlayer.swapPlayer(castPlayer)
     * mediaSession.setPlayer(newForwardingPlayer)
     * ```
     */
    @MainThread
    fun swapPlayer(newPlayer: Player): PocketCastsForwardingPlayer {
        checkMainThread()
        return PocketCastsForwardingPlayer(newPlayer, onSkipForward, onSkipBack, onStop, onPlay, onPause, onSeekTo, onPlayMediaItem, playGuard, isAutomotive).also {
            it.currentMediaItem = this.currentMediaItem
            it.previousMediaId = this.previousMediaId
            it.pendingMediaId = this.pendingMediaId
            it.isTransientLoss = this.isTransientLoss
        }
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
        checkMainThread()
        val podcastTitle = episode.displaySubtitle(podcast)

        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(episode.title)
            .setArtist(podcastTitle)
            .setAlbumTitle(podcast?.author?.takeIf { it.isNotEmpty() })
            .setGenre("Podcast")
            .setArtworkUri(artworkUri)
            .setDurationMs(episode.durationMs.toLong())
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
            .setUserRating(if (showRating && episode is PodcastEpisode) buildRating(episode) else null)

        if (showArtwork && artworkData != null) {
            metadataBuilder.setArtworkData(artworkData, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        }

        val metadata = metadataBuilder.build()

        val episodeChanged = previousMediaId != episode.uuid
        previousMediaId = episode.uuid

        currentMediaItem = MediaItem.Builder()
            .setMediaId(episode.uuid)
            .setMediaMetadata(metadata)
            .build()

        listeners.forEach { listener ->
            listener.onMediaMetadataChanged(metadata)
            if (episodeChanged) {
                listener.onMediaItemTransition(
                    currentMediaItem,
                    Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED,
                )
            }
        }
        if (episodeChanged) {
            dispatchEvents(Player.EVENT_MEDIA_METADATA_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)
        } else {
            dispatchEvents(Player.EVENT_MEDIA_METADATA_CHANGED)
        }
    }

    /**
     * Clears metadata when nothing is playing, so the session doesn't show stale info.
     */
    @MainThread
    fun clearMetadata(title: String? = null) {
        checkMainThread()
        val metadata = MediaMetadata.Builder().setTitle(title).build()
        currentMediaItem = MediaItem.EMPTY.buildUpon().setMediaMetadata(metadata).build()
        previousMediaId = null
        pendingMediaId = null
        isTransientLoss = false
        listeners.forEach { listener ->
            listener.onMediaMetadataChanged(metadata)
        }
        dispatchEvents(Player.EVENT_MEDIA_METADATA_CHANGED)
    }

    override fun getCurrentMediaItem(): MediaItem? = if (isEmptyState) null else currentMediaItem

    override fun getMediaMetadata(): MediaMetadata = currentMediaItem.mediaMetadata

    override fun isCommandAvailable(command: Int): Boolean {
        val useOwnCommands = isEmptyState || command in SKIP_COMMANDS
        return if (useOwnCommands) availableCommands.contains(command) else super.isCommandAvailable(command)
    }

    override fun getAvailableCommands(): Player.Commands {
        if (isEmptyState) {
            return Player.Commands.Builder()
                .addAll(
                    Player.COMMAND_SET_MEDIA_ITEM,
                    Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_GET_METADATA,
                )
                .build()
        }
        return Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_SET_MEDIA_ITEM,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_BACK,
                Player.COMMAND_SEEK_FORWARD,
                Player.COMMAND_STOP,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_METADATA,
            )
            // Steering wheel buttons send next/previous; the slotted skip buttons already hide them on screen
            .addIf(Player.COMMAND_SEEK_TO_NEXT, isAutomotive)
            .addIf(Player.COMMAND_SEEK_TO_PREVIOUS, isAutomotive)
            .build()
    }

    override fun seekTo(positionMs: Long) {
        onSeekTo?.invoke(positionMs)
        super.seekTo(positionMs)
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        onSeekTo?.invoke(positionMs)
        super.seekTo(mediaItemIndex, positionMs)
    }

    override fun seekToNext() {
        onSkipForward?.invoke() ?: super.seekToNext()
    }

    override fun seekToPrevious() {
        onSkipBack?.invoke() ?: super.seekToPrevious()
    }

    override fun seekForward() {
        onSkipForward?.invoke() ?: super.seekForward()
    }

    override fun seekBack() {
        onSkipBack?.invoke() ?: super.seekBack()
    }

    override fun stop() {
        // Either delegate to the app's stop handler (which pauses via PlaybackManager)
        // or fall through to the wrapped player. Calling both would stop the ExoPlayer
        // (releasing decoders) before PlaybackManager can interact with it.
        onStop?.invoke() ?: super.stop()
    }

    override fun play() {
        if (!playGuard()) return
        val mediaId = pendingMediaId
        pendingMediaId = null
        if (onPlayMediaItem != null && mediaId != null) {
            onPlayMediaItem.invoke(mediaId)
            return
        }
        // Either delegate to the app's play handler (which plays via PlaybackManager)
        // or fall through to the wrapped player. Calling both would cause double-play
        // because PlaybackManager.playQueueSuspend() already drives the player.
        onPlay?.invoke() ?: super.play()
    }

    override fun pause() {
        // Same pattern as play() and stop() — the pause callback drives the player
        // through PlaybackManager, so calling both would cause double-pause.
        onPause?.invoke() ?: super.pause()
    }

    // ---- Media3 controller protocol interception ----
    // After onAddMediaItems resolves, Media3 calls setMediaItems → prepare → play.
    // We intercept setMediaItems/addMediaItems to update metadata from the resolved
    // MediaItem and remember it for play(), which starts it through PlaybackManager.
    // prepare() is a no-op because PlaybackManager prepares the player itself.

    override fun setMediaItems(mediaItems: MutableList<MediaItem>) {
        applyResolvedMediaItems(mediaItems)
    }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>, resetPosition: Boolean) {
        applyResolvedMediaItems(mediaItems)
    }

    override fun setMediaItems(
        mediaItems: MutableList<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ) {
        applyResolvedMediaItems(mediaItems)
    }

    override fun setMediaItem(mediaItem: MediaItem) {
        applyResolvedMediaItems(mutableListOf(mediaItem))
    }

    override fun setMediaItem(mediaItem: MediaItem, resetPosition: Boolean) {
        applyResolvedMediaItems(mutableListOf(mediaItem))
    }

    override fun setMediaItem(mediaItem: MediaItem, startPositionMs: Long) {
        applyResolvedMediaItems(mutableListOf(mediaItem))
    }

    override fun addMediaItems(mediaItems: MutableList<MediaItem>) {
        applyResolvedMediaItems(mediaItems)
    }

    override fun addMediaItems(index: Int, mediaItems: MutableList<MediaItem>) {
        applyResolvedMediaItems(mediaItems)
    }

    override fun addMediaItem(mediaItem: MediaItem) {
        applyResolvedMediaItems(mutableListOf(mediaItem))
    }

    override fun addMediaItem(index: Int, mediaItem: MediaItem) {
        applyResolvedMediaItems(mutableListOf(mediaItem))
    }

    override fun prepare() {
        // No-op — actual preparation is handled by PlaybackManager via playNowSuspend.
    }

    private fun applyResolvedMediaItems(mediaItems: List<MediaItem>) {
        val item = mediaItems.firstOrNull() ?: return
        // Media3 drops the play() after a pick unless PLAY_PAUSE is available, which an empty AAOS session lacks
        if (isEmptyState) (wrappedPlayer as? SeedStatePlayer)?.seed(positionMs = 0)
        val metadata = item.mediaMetadata
        val episodeChanged = previousMediaId != item.mediaId

        pendingMediaId = item.mediaId
        currentMediaItem = item
        previousMediaId = item.mediaId

        listeners.forEach { listener ->
            listener.onMediaMetadataChanged(metadata)
            if (episodeChanged) {
                listener.onMediaItemTransition(
                    currentMediaItem,
                    Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED,
                )
            }
        }
        if (episodeChanged) {
            dispatchEvents(Player.EVENT_MEDIA_METADATA_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)
        } else {
            dispatchEvents(Player.EVENT_MEDIA_METADATA_CHANGED)
        }
    }

    override fun getDuration(): Long {
        val playerDuration = super.getDuration()
        if (playerDuration != C.TIME_UNSET) {
            return playerDuration
        }
        return currentMediaItem.mediaMetadata.durationMs ?: C.TIME_UNSET
    }

    private val listeners = java.util.concurrent.CopyOnWriteArrayList<Player.Listener>()

    override fun addListener(listener: Player.Listener) {
        super.addListener(listener)
        if (!listeners.contains(listener)) {
            listeners.add(listener)
        }
    }

    override fun removeListener(listener: Player.Listener) {
        super.removeListener(listener)
        listeners.remove(listener)
    }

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

    private fun buildRating(episode: BaseEpisode): HeartRating {
        return HeartRating(episode.isStarred)
    }

    /**
     * Dispatches a batched [Player.Events] callback to all listeners.
     * Media3's notification system reacts to [Player.Listener.onEvents], not
     * individual callbacks, so this must be called after individual callbacks.
     */
    private fun dispatchEvents(vararg eventFlags: @Player.Event Int) {
        val events = Player.Events(FlagSet.Builder().addAll(*eventFlags).build())
        listeners.forEach { it.onEvents(this@PocketCastsForwardingPlayer, events) }
    }

    private fun checkMainThread() {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "PocketCastsForwardingPlayer must be accessed on the main thread"
        }
    }
}

private val SKIP_COMMANDS = setOf(
    Player.COMMAND_SEEK_BACK,
    Player.COMMAND_SEEK_FORWARD,
    Player.COMMAND_SEEK_TO_NEXT,
    Player.COMMAND_SEEK_TO_PREVIOUS,
)
