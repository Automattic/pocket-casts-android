package au.com.shiftyjelly.pocketcasts.repositories.playback

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.core.content.IntentCompat
import androidx.media3.common.HeartRating
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Rating
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import au.com.shiftyjelly.pocketcasts.analytics.SourceView
import au.com.shiftyjelly.pocketcasts.models.entity.BaseEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.Podcast
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.UserEpisode
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.preferences.model.HeadphoneAction
import au.com.shiftyjelly.pocketcasts.repositories.bookmark.BookmarkHelper
import au.com.shiftyjelly.pocketcasts.repositories.extensions.getArtworkUrl
import au.com.shiftyjelly.pocketcasts.repositories.playback.auto.AutoMediaId
import au.com.shiftyjelly.pocketcasts.repositories.podcast.EpisodeManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.PodcastManager
import au.com.shiftyjelly.pocketcasts.utils.Util
import au.com.shiftyjelly.pocketcasts.utils.log.LogBuffer
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import au.com.shiftyjelly.pocketcasts.localization.R as LR

/**
 * Media3 [MediaSession.Callback] that mirrors the behaviour of the legacy
 * [MediaSessionManager.MediaSessionCallback].
 *
 * Play/pause/seek/stop are handled automatically by the [PocketCastsForwardingPlayer] —
 * this callback only needs to handle custom commands, media-button events,
 * `playFromMediaId` / `playFromSearch`, and rating changes.
 */
@OptIn(UnstableApi::class)
internal class Media3SessionCallback(
    private val playbackManager: PlaybackManager,
    private val episodeManager: EpisodeManager,
    private val podcastManager: PodcastManager,
    private val settings: Settings,
    private val actions: MediaSessionActions,
    private val bookmarkHelper: BookmarkHelper,
    private val scopeProvider: () -> CoroutineScope,
    private val contextProvider: () -> Context,
    private val isTv: Boolean = false,
    private val isAutomotive: Boolean = false,
    private val source: SourceView = SourceView.MEDIA_BUTTON_BROADCAST_ACTION,
    internal val commandMutex: Mutex = Mutex(),
) : MediaSession.Callback {

    private val scope: CoroutineScope get() = scopeProvider()

    // Multi-tap media button actions run after the callback returns, so the
    // source of the controller that sent the last button press is kept here.
    @Volatile
    private var mediaButtonSource: SourceView = source

    private val mediaButtonEventHandler = MediaButtonEventHandler(
        scopeProvider = scopeProvider,
        onImmediatePlay = { playbackManager.playIfNotPlaying(sourceView = mediaButtonSource) },
        onMediaEvent = { event ->
            when (event) {
                MediaEvent.SingleTap -> handleMediaButtonSingleTap()
                MediaEvent.DoubleTap -> handleMediaButtonDoubleTap()
                MediaEvent.TripleTap -> handleMediaButtonTripleTap()
            }
        },
        isPlaying = { playbackManager.isPlaying() },
        togglesImmediately = isTv,
    )

    override fun onConnect(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): MediaSession.ConnectionResult {
        val sessionCommands = SessionCommands.Builder()
            // Library browsing commands required for AAOS / Android Auto browse tree
            .add(SessionCommand(SessionCommand.COMMAND_CODE_LIBRARY_GET_LIBRARY_ROOT))
            .add(SessionCommand(SessionCommand.COMMAND_CODE_LIBRARY_SUBSCRIBE))
            .add(SessionCommand(SessionCommand.COMMAND_CODE_LIBRARY_UNSUBSCRIBE))
            .add(SessionCommand(SessionCommand.COMMAND_CODE_LIBRARY_GET_CHILDREN))
            .add(SessionCommand(SessionCommand.COMMAND_CODE_LIBRARY_GET_ITEM))
            .add(SessionCommand(SessionCommand.COMMAND_CODE_LIBRARY_SEARCH))
            .add(SessionCommand(SessionCommand.COMMAND_CODE_LIBRARY_GET_SEARCH_RESULT))
            // Custom app commands
            .add(SessionCommand(APP_ACTION_SKIP_BACK, Bundle.EMPTY))
            .add(SessionCommand(APP_ACTION_SKIP_FWD, Bundle.EMPTY))
            .add(SessionCommand(APP_ACTION_MARK_AS_PLAYED, Bundle.EMPTY))
            .add(SessionCommand(APP_ACTION_STAR, Bundle.EMPTY))
            .add(SessionCommand(APP_ACTION_UNSTAR, Bundle.EMPTY))
            .add(SessionCommand(APP_ACTION_CHANGE_SPEED, Bundle.EMPTY))
            .add(SessionCommand(APP_ACTION_ARCHIVE, Bundle.EMPTY))
            .add(SessionCommand(APP_ACTION_PLAY_NEXT, Bundle.EMPTY))
            .add(SessionCommand(APP_ACTION_ADD_BOOKMARK, Bundle.EMPTY))
            .add(SessionCommand(APP_ACTION_UP_NEXT_PLAY_NEXT, Bundle.EMPTY))
            .add(SessionCommand(APP_ACTION_UP_NEXT_PLAY_LAST, Bundle.EMPTY))
            .add(SessionCommand(APP_ACTION_UP_NEXT_REMOVE, Bundle.EMPTY))
            .add(SessionCommand(SessionCommand.COMMAND_CODE_SESSION_SET_RATING))
            .build()

        return MediaSession.ConnectionResult.accept(sessionCommands, transportPlayerCommands(isAutomotive))
    }

    override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle,
    ): ListenableFuture<SessionResult> {
        // Skip custom actions were never given a source, so other controllers keep reporting UNKNOWN.
        val skipSource = controller.toSource(default = SourceView.UNKNOWN)
        return when (customCommand.customAction) {
            APP_ACTION_SKIP_BACK -> launchCommandFuture("Skip back") {
                playbackManager.skipBackwardSuspend(sourceView = skipSource)
            }

            APP_ACTION_SKIP_FWD -> launchCommandFuture("Skip forward") {
                playbackManager.skipForwardSuspend(sourceView = skipSource)
            }

            APP_ACTION_MARK_AS_PLAYED -> launchCommandFuture("Mark as played") { actions.markAsPlayedSuspend() }

            APP_ACTION_STAR -> launchCommandFuture("Star") { actions.starEpisodeSuspend() }

            APP_ACTION_UNSTAR -> launchCommandFuture("Unstar") { actions.unstarEpisodeSuspend() }

            APP_ACTION_CHANGE_SPEED -> launchCommandFuture("Change speed") { actions.changePlaybackSpeedSuspend() }

            APP_ACTION_ARCHIVE -> launchCommandFuture("Archive") { actions.archiveSuspend() }

            APP_ACTION_PLAY_NEXT -> launchCommandFuture("Play next") { playbackManager.playNextInQueue() }

            APP_ACTION_ADD_BOOKMARK -> launchCommandFuture("Bookmark") { addBookmark(fromMediaAction = true) }

            APP_ACTION_UP_NEXT_PLAY_NEXT, APP_ACTION_UP_NEXT_PLAY_LAST, APP_ACTION_UP_NEXT_REMOVE -> updateUpNext(
                action = customCommand.customAction,
                mediaId = args.getString(MediaConstants.EXTRA_KEY_MEDIA_ID),
                source = controller.toSource(),
            )

            else -> Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
        }
    }

    private fun updateUpNext(action: String, mediaId: String?, source: SourceView): ListenableFuture<SessionResult> {
        if (mediaId.isNullOrEmpty()) {
            return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
        }
        // Asks the car to reload the row, so it swaps to the actions that fit its new Up Next state
        val resultExtras = Bundle().apply { putString(EXTRAS_KEY_CUSTOM_BROWSER_ACTION_RESULT_REFRESH_ITEM, mediaId) }
        val episodeId = AutoMediaId.fromMediaId(mediaId).episodeId
        return launchCommandFuture("Update Up Next", resultExtras) {
            // Rows refresh only when acted on, so a stale row can still target the episode now playing
            if (playbackManager.getCurrentEpisode()?.uuid == episodeId) return@launchCommandFuture
            val episode = episodeManager.findEpisodeByUuid(episodeId) ?: error("Episode $episodeId not found")
            when (action) {
                APP_ACTION_UP_NEXT_PLAY_NEXT -> playbackManager.playNext(episode = episode, source = source)
                APP_ACTION_UP_NEXT_PLAY_LAST -> playbackManager.playLast(episode = episode, source = source)
                else -> playbackManager.removeEpisode(episodeToRemove = episode, source = source).join()
            }
            val message = if (action == APP_ACTION_UP_NEXT_REMOVE) LR.string.episode_removed_from_up_next else LR.string.episode_added_to_up_next
            resultExtras.putString(EXTRAS_KEY_CUSTOM_BROWSER_ACTION_RESULT_MESSAGE, contextProvider().getString(message))
        }
    }

    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: List<MediaItem>,
    ): ListenableFuture<List<MediaItem>> {
        val item = mediaItems.firstOrNull()
            ?: return Futures.immediateFuture(emptyList())

        val searchQuery = item.requestMetadata.searchQuery
        if (!searchQuery.isNullOrEmpty()) {
            launchCommand("Play from search") { actions.performPlayFromSearchSuspend(searchQuery) }
            return Futures.immediateFuture(emptyList())
        }

        val mediaId = item.mediaId
        if (mediaId.isEmpty()) {
            return Futures.immediateFuture(emptyList())
        }

        val future = SettableFuture.create<List<MediaItem>>()
        scope.launch {
            commandMutex.withLock {
                try {
                    val autoMediaId = AutoMediaId.fromMediaId(mediaId)
                    val episodeId = autoMediaId.episodeId
                    val episode = episodeManager.findEpisodeByUuid(episodeId)
                    if (episode == null) {
                        future.set(emptyList())
                        return@withLock
                    }

                    val podcast = (episode as? PodcastEpisode)?.let {
                        podcastManager.findPodcastByUuid(it.podcastUuid)
                    }

                    future.set(listOf(buildEpisodeMediaItem(episode, podcast, mediaId)))
                } catch (e: Exception) {
                    Timber.e(e, "Resolving media ID failed")
                    future.set(emptyList())
                }
            }
        }
        return future
    }

    // Media3 follows onAddMediaItems with play(), so playback starts here rather than in both places
    fun playMediaId(mediaId: String, sourceView: SourceView) {
        launchCommand("Play from media ID") {
            val episode = episodeManager.findEpisodeByUuid(AutoMediaId.fromMediaId(mediaId).episodeId)
            if (episode == null || playbackManager.getCurrentEpisode()?.uuid == episode.uuid) {
                playbackManager.playQueueSuspend(sourceView = sourceView)
            } else {
                playbackManager.playNowSync(episode = episode, sourceView = sourceView)
            }
        }
    }

    override fun onSetRating(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        rating: Rating,
    ): ListenableFuture<SessionResult> {
        if (rating is HeartRating) {
            return launchCommandFuture("Set rating") {
                if (rating.isHeart) {
                    actions.starEpisodeSuspend()
                } else {
                    actions.unstarEpisodeSuspend()
                }
            }
        }
        return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
    }

    override fun onMediaButtonEvent(
        session: MediaSession,
        controllerInfo: MediaSession.ControllerInfo,
        intent: Intent,
    ): Boolean {
        if (Intent.ACTION_MEDIA_BUTTON != intent.action) {
            return false
        }

        val keyEvent = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
            ?: return false

        if (keyEvent.action != KeyEvent.ACTION_DOWN) {
            return true
        }

        LogBuffer.i(
            LogBuffer.TAG_PLAYBACK,
            "Media3 media button event: keyCode=${keyEvent.keyCode} controller=${controllerInfo.packageName}",
        )
        val buttonSource = controllerInfo.toSource()
        mediaButtonSource = buttonSource

        // Dedicated pause key has explicit semantics — handle it directly.
        // KEYCODE_MEDIA_PLAY stays in the multi-tap system because some Bluetooth
        // headphones send it spuriously after multi-tap sequences. Its play-only
        // action runs as soon as the queue accepts the first tap, without waiting
        // for the multi-tap window to expire.
        when (keyEvent.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                scope.launch { playbackManager.pauseSuspend(sourceView = buttonSource) }
                return true
            }

            // PiP skip buttons and remote fast-forward/rewind keys always skip forward/back,
            // bypassing headphone control settings.
            KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
            -> {
                scope.launch {
                    try {
                        playbackManager.skipForwardSuspend(
                            sourceView = buttonSource,
                            jumpAmountSeconds = settings.skipForwardInSecs.value,
                        )
                    } catch (e: Exception) {
                        Timber.e(e, "Skip forward failed")
                    }
                }
                return true
            }

            KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD,
            KeyEvent.KEYCODE_MEDIA_REWIND,
            -> {
                scope.launch {
                    try {
                        playbackManager.skipBackwardSuspend(
                            sourceView = buttonSource,
                            jumpAmountSeconds = settings.skipBackInSecs.value,
                        )
                    } catch (e: Exception) {
                        Timber.e(e, "Skip backward failed")
                    }
                }
                return true
            }
        }

        return mediaButtonEventHandler.handle(keyEvent)
    }

    private fun handleMediaButtonSingleTap() {
        playbackManager.playPause(sourceView = mediaButtonSource)
    }

    private fun handleMediaButtonDoubleTap() {
        handleMediaButtonAction(settings.headphoneControlsNextAction.value)
    }

    private fun handleMediaButtonTripleTap() {
        handleMediaButtonAction(settings.headphoneControlsPreviousAction.value)
    }

    private fun MediaSession.ControllerInfo.toSource(default: SourceView = source): SourceView {
        return resolveMediaSessionSource(packageName, isAutomotive, default)
    }

    private fun launchCommand(tag: String, block: suspend () -> Unit) {
        scope.launch {
            commandMutex.withLock {
                try {
                    block()
                } catch (e: Exception) {
                    Timber.e(e, "$tag failed")
                }
            }
        }
    }

    /**
     * Like [launchCommand] but returns a [ListenableFuture] that resolves with the
     * actual outcome — [SessionResult.RESULT_SUCCESS] on completion or
     * [SessionError.ERROR_UNKNOWN] on failure.
     */
    private fun launchCommandFuture(tag: String, resultExtras: Bundle = Bundle.EMPTY, block: suspend () -> Unit): ListenableFuture<SessionResult> {
        val future = SettableFuture.create<SessionResult>()
        scope.launch {
            commandMutex.withLock {
                try {
                    block()
                    future.set(SessionResult(SessionResult.RESULT_SUCCESS, resultExtras))
                } catch (e: Exception) {
                    Timber.e(e, "$tag failed")
                    future.set(SessionResult(SessionError.ERROR_UNKNOWN))
                }
            }
        }
        return future
    }

    private suspend fun addBookmark(fromMediaAction: Boolean) = withContext(Dispatchers.Main) {
        val isAutoConnected = Util.isAndroidAutoConnectedFlow(contextProvider()).first()
        bookmarkHelper.handleAddBookmarkAction(contextProvider(), isAutoConnected, fromMediaAction)
    }

    private fun handleMediaButtonAction(action: HeadphoneAction) {
        when (action) {
            HeadphoneAction.ADD_BOOKMARK -> {
                scope.launch {
                    try {
                        addBookmark(fromMediaAction = false)
                    } catch (e: Exception) {
                        Timber.e(e, "Add bookmark failed")
                    }
                }
            }

            HeadphoneAction.SKIP_FORWARD -> {
                val buttonSource = mediaButtonSource
                scope.launch {
                    try {
                        playbackManager.skipForwardSuspend(
                            sourceView = buttonSource,
                            jumpAmountSeconds = settings.skipForwardInSecs.value,
                        )
                        if (!playbackManager.isPlaying()) {
                            playbackManager.playQueueSuspend(buttonSource)
                        }
                    } catch (e: Exception) {
                        Timber.e(e, "Skip forward failed")
                    }
                }
            }

            HeadphoneAction.SKIP_BACK -> {
                val buttonSource = mediaButtonSource
                scope.launch {
                    try {
                        playbackManager.skipBackwardSuspend(
                            sourceView = buttonSource,
                            jumpAmountSeconds = settings.skipBackInSecs.value,
                        )
                    } catch (e: Exception) {
                        Timber.e(e, "Skip back failed")
                    }
                }
            }

            HeadphoneAction.NEXT_CHAPTER,
            HeadphoneAction.PREVIOUS_CHAPTER,
            -> Timber.e(MediaSessionManager.ACTION_NOT_SUPPORTED)
        }
    }
}

/** Player commands granted to all controllers; next/previous only on Automotive, for steering wheel buttons. */
@OptIn(UnstableApi::class)
@Suppress("UnsafeOptInUsageError")
internal fun transportPlayerCommands(isAutomotive: Boolean): Player.Commands = Player.Commands.Builder()
    .addAll(
        Player.COMMAND_PLAY_PAUSE,
        Player.COMMAND_SET_MEDIA_ITEM,
        Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
        Player.COMMAND_SEEK_BACK,
        Player.COMMAND_SEEK_FORWARD,
        Player.COMMAND_STOP,
        Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
        Player.COMMAND_GET_METADATA,
        Player.COMMAND_GET_TIMELINE,
        Player.COMMAND_SEEK_TO_MEDIA_ITEM,
    )
    // Steering wheel buttons send next/previous; the slotted skip buttons already hide them on screen
    .addIf(Player.COMMAND_SEEK_TO_NEXT, isAutomotive)
    .addIf(Player.COMMAND_SEEK_TO_PREVIOUS, isAutomotive)
    .build()

internal fun resolveArtworkUri(episode: BaseEpisode, podcast: Podcast?): Uri? {
    return when (episode) {
        is PodcastEpisode -> {
            val url = episode.imageUrl?.takeIf { it.isNotBlank() }
                ?: podcast?.getArtworkUrl(480)?.takeIf { it.isNotBlank() }
            url?.let(Uri::parse)
        }

        is UserEpisode -> {
            episode.artworkUrl?.takeIf { it.isNotBlank() }?.let(Uri::parse)
        }
    }
}

internal fun buildEpisodeMediaItem(
    episode: BaseEpisode,
    podcast: Podcast?,
    mediaId: String = episode.uuid,
    artworkUri: Uri? = resolveArtworkUri(episode, podcast),
): MediaItem {
    return MediaItem.Builder()
        .setMediaId(mediaId)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(episode.title)
                .setArtist(episode.displaySubtitle(podcast))
                .setArtworkUri(artworkUri)
                .setDurationMs(episode.durationMs.toLong())
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
                .build(),
        )
        .build()
}

// Browse action result keys from androidx.media 1.7.0 MediaConstants; we compile against 1.6.0, which lacks them
internal const val EXTRAS_KEY_CUSTOM_BROWSER_ACTION_RESULT_MESSAGE = "androidx.media.utils.extras.KEY_CUSTOM_BROWSER_ACTION_RESULT_MESSAGE"
internal const val EXTRAS_KEY_CUSTOM_BROWSER_ACTION_RESULT_REFRESH_ITEM = "androidx.media.utils.extras.KEY_CUSTOM_BROWSER_ACTION_RESULT_REFRESH_ITEM"
