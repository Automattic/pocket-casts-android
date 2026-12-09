package au.com.shiftyjelly.pocketcasts.repositories.playback

import android.net.Uri
import android.os.Looper
import androidx.annotation.MainThread
import androidx.annotation.OptIn
import androidx.media3.common.AdPlaybackState
import androidx.media3.common.C
import androidx.media3.common.FlagSet
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.HeartRating
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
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
    private val onSkipToQueueItem: ((String) -> Unit)? = null,
    internal val playGuard: (() -> Boolean) = { true },
    private val isAutomotive: Boolean = false,
    private val queueTitle: CharSequence? = null,
) : ForwardingPlayer(wrappedPlayer) {

    private val queueMetadata = MediaMetadata.Builder().setTitle(queueTitle).build()

    private val isEmptyState: Boolean
        get() = isAutomotive && super.getCurrentTimeline().isEmpty

    internal var currentMediaItem: MediaItem = MediaItem.EMPTY
    internal var previousMediaId: String? = null

    // Up Next after the current episode, exposed as timeline windows 1..n so Media3 publishes them as the queue
    internal var upNextItems: List<MediaItem> = emptyList()
        private set

    // Drops the current episode while a stale queue still lists it, so period uids stay unique
    private val queuedItems: List<MediaItem>
        get() = upNextItems.filterNot { it.mediaId == currentMediaItem.mediaId }

    private val hasQueue: Boolean
        get() = !isEmptyState && queuedItems.isNotEmpty()

    /**
     * Indicates the player is in a transient loss state (e.g., audio focus lost temporarily).
     * Media3 has no built-in equivalent. The notification provider reads this to decide
     * whether to keep the foreground service alive.
     */
    var isTransientLoss: Boolean = false

    /**
     * Creates a new [PocketCastsForwardingPlayer] wrapping [newPlayer] while
     * preserving the current metadata, Up Next queue and transient loss state.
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
        return PocketCastsForwardingPlayer(
            newPlayer,
            onSkipForward,
            onSkipBack,
            onStop,
            onPlay,
            onPause,
            onSeekTo,
            onSkipToQueueItem,
            playGuard,
            isAutomotive,
            queueTitle,
        ).also { it.copyStateFrom(this) }
    }

    internal fun copyStateFrom(other: PocketCastsForwardingPlayer) {
        currentMediaItem = other.currentMediaItem
        upNextItems = other.upNextItems
        previousMediaId = other.previousMediaId
        isTransientLoss = other.isTransientLoss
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

        publishCurrentItem(
            MediaItem.Builder()
                .setMediaId(episode.uuid)
                .setMediaMetadata(metadataBuilder.build())
                .build(),
        )
    }

    private fun publishCurrentItem(item: MediaItem) {
        val episodeChanged = previousMediaId != item.mediaId
        val itemChanged = item != currentMediaItem
        val hadQueue = hasQueue
        previousMediaId = item.mediaId
        currentMediaItem = item

        // The queue's first window is the current item, and metadata callbacks don't republish the timeline
        if (itemChanged && (hadQueue || hasQueue)) notifyTimelineChanged()
        listeners.forEach { listener ->
            listener.onMediaMetadataChanged(item.mediaMetadata)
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

    /** Replaces the Up Next episodes shown after the current one in the session queue. */
    @MainThread
    fun updateQueue(items: List<MediaItem>) {
        checkMainThread()
        if (items == upNextItems) return
        upNextItems = items
        notifyTimelineChanged()
    }

    private fun notifyTimelineChanged() {
        val timeline = currentTimeline
        listeners.forEach { it.onTimelineChanged(timeline, Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) }
        dispatchEvents(Player.EVENT_TIMELINE_CHANGED)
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
        isTransientLoss = false
        listeners.forEach { listener ->
            listener.onMediaMetadataChanged(metadata)
        }
        dispatchEvents(Player.EVENT_MEDIA_METADATA_CHANGED)
    }

    override fun getCurrentMediaItem(): MediaItem? = if (isEmptyState) null else currentMediaItem

    override fun getMediaMetadata(): MediaMetadata = currentMediaItem.mediaMetadata

    override fun getCurrentTimeline(): Timeline {
        return if (hasQueue) QueueTimeline(listOf(currentMediaItem) + queuedItems) else super.getCurrentTimeline()
    }

    override fun getCurrentMediaItemIndex(): Int = if (hasQueue) 0 else super.getCurrentMediaItemIndex()

    override fun getCurrentPeriodIndex(): Int = if (hasQueue) 0 else super.getCurrentPeriodIndex()

    override fun getMediaItemCount(): Int = if (hasQueue) currentTimeline.windowCount else super.getMediaItemCount()

    override fun getMediaItemAt(index: Int): MediaItem {
        if (!hasQueue) return super.getMediaItemAt(index)
        return currentTimeline.getWindow(index, Timeline.Window()).mediaItem
    }

    override fun getPlaylistMetadata(): MediaMetadata = queueMetadata

    override fun isCommandAvailable(command: Int): Boolean {
        val useOwnCommands = isEmptyState || command in OWN_COMMANDS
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
        return transportPlayerCommands(isAutomotive)
    }

    override fun seekTo(positionMs: Long) {
        onSeekTo?.invoke(positionMs)
        super.seekTo(positionMs)
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        if (mediaItemIndex != currentMediaItemIndex) {
            skipToQueueItem(mediaItemIndex)
            return
        }
        onSeekTo?.invoke(positionMs)
        super.seekTo(mediaItemIndex, positionMs)
    }

    override fun seekToDefaultPosition(mediaItemIndex: Int) {
        // Legacy controllers such as AAOS select a queue item this way; the current item is already playing
        if (mediaItemIndex == currentMediaItemIndex) return
        skipToQueueItem(mediaItemIndex)
    }

    private fun skipToQueueItem(mediaItemIndex: Int) {
        val mediaId = queuedItems.getOrNull(mediaItemIndex - 1)?.mediaId ?: return
        onSkipToQueueItem?.invoke(mediaId)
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
        if (playGuard()) {
            // Either delegate to the app's play handler (which plays via PlaybackManager)
            // or fall through to the wrapped player. Calling both would cause double-play
            // because PlaybackManager.playQueueSuspend() already drives the player.
            onPlay?.invoke() ?: super.play()
        }
    }

    override fun pause() {
        // Same pattern as play() and stop() — the pause callback drives the player
        // through PlaybackManager, so calling both would cause double-pause.
        onPause?.invoke() ?: super.pause()
    }

    // ---- Media3 controller protocol interception ----
    // After onAddMediaItems resolves, Media3 calls setMediaItems → prepare → play.
    // We intercept setMediaItems/addMediaItems to update metadata from the resolved
    // MediaItem and intercept prepare() as a no-op, because actual playback preparation
    // is handled by PlaybackManager through the side-channel (playNowSuspend).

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
        publishCurrentItem(item)
    }

    override fun getDuration(): Long {
        val playerDuration = super.getDuration()
        if (playerDuration != C.TIME_UNSET) {
            return playerDuration
        }
        return currentMediaItem.mediaMetadata.durationMs ?: C.TIME_UNSET
    }

    private val listeners = java.util.concurrent.CopyOnWriteArrayList<Player.Listener>()

    // ForwardingPlayer tracks listeners by identity, so removeListener must pass the same wrapper instance
    private val wrappedListeners = java.util.concurrent.ConcurrentHashMap<Player.Listener, Player.Listener>()

    override fun addListener(listener: Player.Listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener)
        }
        // Media3 sessions read the queue and commands from callback arguments, so swap in ours for the wrapped player's
        super.addListener(wrappedListeners.getOrPut(listener) { QueueTimelineListener(listener, this) })
    }

    override fun removeListener(listener: Player.Listener) {
        super.removeListener(wrappedListeners.remove(listener) ?: listener)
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

// Answered from this player's own commands, since the wrapped player can't skip or knows nothing of the Up Next queue
private val OWN_COMMANDS = setOf(
    Player.COMMAND_SEEK_BACK,
    Player.COMMAND_SEEK_FORWARD,
    Player.COMMAND_SEEK_TO_NEXT,
    Player.COMMAND_SEEK_TO_PREVIOUS,
    Player.COMMAND_GET_TIMELINE,
    Player.COMMAND_SEEK_TO_MEDIA_ITEM,
)

/** A static timeline with one window and one period per item, used to publish the Up Next queue. */
@OptIn(UnstableApi::class)
internal class QueueTimeline(private val items: List<MediaItem>) : Timeline() {
    override fun getWindowCount(): Int = items.size

    override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window {
        val item = items[windowIndex]
        return window.set(
            /* uid= */
            item.mediaId,
            item,
            /* manifest= */
            null,
            /* presentationStartTimeMs= */
            C.TIME_UNSET,
            /* windowStartTimeMs= */
            C.TIME_UNSET,
            /* elapsedRealtimeEpochOffsetMs= */
            C.TIME_UNSET,
            /* isSeekable= */
            true,
            /* isDynamic= */
            false,
            /* liveConfiguration= */
            null,
            /* defaultPositionUs= */
            0,
            item.durationUs(),
            /* firstPeriodIndex= */
            windowIndex,
            /* lastPeriodIndex= */
            windowIndex,
            /* positionInFirstPeriodUs= */
            0,
        )
    }

    override fun getPeriodCount(): Int = items.size

    override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period {
        val item = items[periodIndex]
        return period.set(
            item.mediaId,
            item.mediaId,
            periodIndex,
            item.durationUs(),
            /* positionInWindowUs= */
            0,
            AdPlaybackState.NONE,
            /* isPlaceholder= */
            false,
        )
    }

    override fun getIndexOfPeriod(uid: Any): Int {
        return items.indexOfFirst { it.mediaId == uid }.takeIf { it >= 0 } ?: C.INDEX_UNSET
    }

    override fun getUidOfPeriod(periodIndex: Int): Any = items[periodIndex].mediaId

    private fun MediaItem.durationUs(): Long = mediaMetadata.durationMs?.takeIf { it > 0 }?.let(Util::msToUs) ?: C.TIME_UNSET
}
