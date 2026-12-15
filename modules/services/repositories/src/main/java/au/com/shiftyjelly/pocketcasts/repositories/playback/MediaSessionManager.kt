package au.com.shiftyjelly.pocketcasts.repositories.playback

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.RatingCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.view.KeyEvent
import androidx.annotation.DrawableRes
import androidx.annotation.MainThread
import androidx.annotation.OptIn
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import androidx.media.utils.MediaConstants.PLAYBACK_STATE_EXTRAS_KEY_MEDIA_ID
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import au.com.shiftyjelly.pocketcasts.analytics.SourceView
import au.com.shiftyjelly.pocketcasts.models.entity.BaseEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.Podcast
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.UserEpisode
import au.com.shiftyjelly.pocketcasts.models.to.RefreshState
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.preferences.Settings.MediaNotificationControls
import au.com.shiftyjelly.pocketcasts.preferences.model.HeadphoneAction
import au.com.shiftyjelly.pocketcasts.repositories.BuildConfig
import au.com.shiftyjelly.pocketcasts.repositories.bookmark.BookmarkHelper
import au.com.shiftyjelly.pocketcasts.repositories.bookmark.BookmarkManager
import au.com.shiftyjelly.pocketcasts.repositories.extensions.getArtworkUrl
import au.com.shiftyjelly.pocketcasts.repositories.playback.auto.AlbumArtCache
import au.com.shiftyjelly.pocketcasts.repositories.playback.auto.AutoConverter
import au.com.shiftyjelly.pocketcasts.repositories.playback.auto.PackageValidator
import au.com.shiftyjelly.pocketcasts.repositories.playback.auto.isNightMode
import au.com.shiftyjelly.pocketcasts.repositories.playlist.PlaylistManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.EpisodeManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.PodcastManager
import au.com.shiftyjelly.pocketcasts.utils.Optional
import au.com.shiftyjelly.pocketcasts.utils.Util
import au.com.shiftyjelly.pocketcasts.utils.extensions.getLaunchActivityPendingIntent
import au.com.shiftyjelly.pocketcasts.utils.extensions.roundedSpeed
import au.com.shiftyjelly.pocketcasts.utils.featureflag.Feature
import au.com.shiftyjelly.pocketcasts.utils.featureflag.FeatureFlag
import au.com.shiftyjelly.pocketcasts.utils.log.LogBuffer
import com.automattic.eventhorizon.EventHorizon
import com.automattic.eventhorizon.PlaybackServiceType
import com.jakewharton.rxrelay2.BehaviorRelay
import io.reactivex.Observable
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.disposables.CompositeDisposable
import io.reactivex.rxkotlin.Observables
import io.reactivex.rxkotlin.addTo
import io.reactivex.rxkotlin.subscribeBy
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.rx2.asFlow
import kotlinx.coroutines.rx2.asObservable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import au.com.shiftyjelly.pocketcasts.images.R as IR
import au.com.shiftyjelly.pocketcasts.localization.R as LR

enum class ForegroundStart {
    Started,
    Unconfirmed,
    Refused,
}

class MediaSessionManager(
    val playbackManager: PlaybackManager,
    val podcastManager: PodcastManager,
    val episodeManager: EpisodeManager,
    val playlistManager: PlaylistManager,
    val settings: Settings,
    val context: Context,
    val eventHorizon: EventHorizon,
    val errorReporter: PlaybackServiceErrorReporter,
    val bookmarkManager: BookmarkManager,
    val browseTreeProvider: BrowseTreeProvider,
    private val albumArtCache: AlbumArtCache,
    private val applicationScope: CoroutineScope,
) {
    companion object {
        const val EXTRA_TRANSIENT = "pocketcasts_transient_loss"
        const val ACTION_NOT_SUPPORTED = "action_not_supported"
        const val ACTION_START_PLAYBACK_FOREGROUND = "au.com.shiftyjelly.pocketcasts.action.START_PLAYBACK_FOREGROUND"

        // shortcut: Media3 loads artwork per queue item so the queue is capped, raise it for deeper queues in the car
        private const val MEDIA3_QUEUE_MAX_ITEMS = 100

        // These manufacturers have issues when the skip to next/previous track are missing from the media session.
        private val MANUFACTURERS_TO_HIDE_CUSTOM_SKIP_BUTTONS = listOf("mercedes-benz")

        fun calculateSearchQueryOptions(query: String): List<String> {
            val options = mutableListOf<String>()
            options.add(query)
            val parts = query.split(" ".toRegex()).dropLastWhile { it.isEmpty() }.toTypedArray()
            if (parts.size > 1) {
                for (i in parts.size - 1 downTo 1) {
                    val lessParts = arrayOfNulls<String>(i)
                    System.arraycopy(parts, 0, lessParts, 0, i)
                    options.add(lessParts.joinToString(separator = " "))
                }
            }
            return options
        }
    }

    // Evaluated lazily on first access — must not be read before FeatureFlag.initialize().
    // In practice the first access is in startObserving(), which runs after FeatureFlag init.
    // Toggling requires a process restart; swapping at runtime is not supported.
    private val useMedia3Session by lazy {
        FeatureFlag.isEnabled(Feature.MEDIA3_SESSION)
    }
    private val isAutomotive = Util.isAutomotive(context)
    private var isNightMode = context.resources.configuration.isNightMode
    private val isTv = Util.isTv(context)

    // Automotive always needs a MediaLibrarySession for the service contract (it's the
    // app entry point on AAOS), even when the Media3 flag is OFF. The internal behavior
    // is delegated to an AutomotiveSessionStrategy.
    private val needsMedia3Session by lazy {
        useMedia3Session || isAutomotive
    }

    // On non-automotive platforms with flag OFF, create a MediaSessionCompat.
    // On automotive (regardless of flag), the MediaLibrarySession handles everything.
    val mediaSession: MediaSessionCompat? by lazy {
        if (!useMedia3Session && !isAutomotive) {
            MediaSessionCompat(context, "PocketCastsMediaSession").also { session ->
                if (!isTv) {
                    session.setSessionActivity(context.getLaunchActivityPendingIntent())
                }
                session.setRatingType(RatingCompat.RATING_HEART)
                session.setExtras(
                    Bundle().apply {
                        putBoolean("com.google.android.gms.car.media.ALWAYS_RESERVE_SPACE_FOR.ACTION_QUEUE", true)
                    },
                )
            }
        } else {
            null
        }
    }

    val disposables = CompositeDisposable()

    // Recomputes the now playing and Up Next artwork links once a late image is downloaded, as they change then.
    private val lateArtworkRefreshes = BehaviorRelay.createDefault(Unit)

    private val source = SourceView.MEDIA_BUTTON_BROADCAST_ACTION

    @Volatile
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val commandMutex = Mutex()

    @Volatile
    private var hasStartedObserving = false

    // Kept so a session created after the queue was observed still shows it, since the observer only emits on change
    private var latestQueueItems: List<MediaItem> = emptyList()

    @OptIn(UnstableApi::class)
    internal val actions = MediaSessionActions(
        playbackManager = playbackManager,
        podcastManager = podcastManager,
        episodeManager = episodeManager,
        playlistManager = playlistManager,
        settings = settings,
        eventHorizon = eventHorizon,
        scopeProvider = { scope },
        source = source,
        onSearchFailed = { message ->
            if (needsMedia3Session) {
                sendSearchError(message)
            } else {
                errorPlaybackState(message)
            }
        },
    )

    @OptIn(UnstableApi::class)
    private fun sendSearchError(message: String) {
        media3Session?.sendError(SessionError(SessionError.ERROR_UNKNOWN, message))
    }

    private fun errorPlaybackState(message: String) {
        val stateBuilder = PlaybackStateCompat.Builder()
            .setState(PlaybackStateCompat.STATE_ERROR, 0, 0f)
            .setErrorMessage(PlaybackStateCompat.ERROR_CODE_UNKNOWN_ERROR, message)
            .setActions(getSupportedActions(PlaybackState()))
        mediaSession?.setPlaybackState(stateBuilder.build())
    }

    private var bookmarkHelper: BookmarkHelper

    @OptIn(UnstableApi::class)
    @Suppress("UnsafeOptInUsageError")
    private val automotiveStrategy: AutomotiveSessionStrategy? = if (isAutomotive) {
        Media3AutomotiveStrategy(::useCustomSkipButtons)
    } else {
        null
    }

    @Volatile
    private var media3Session: MediaLibraryService.MediaLibrarySession? = null

    private var lastAutomotiveButtons: List<CommandButton> = emptyList()

    @Volatile
    private var media3Service: MediaLibraryService? = null

    @Volatile
    private var forwardingPlayer: PocketCastsForwardingPlayer? = null

    private val _isServiceForeground = MutableStateFlow(false)
    val isServiceForeground: StateFlow<Boolean> = _isServiceForeground.asStateFlow()

    fun setServiceForeground(foreground: Boolean) {
        _isServiceForeground.value = foreground
    }

    @Volatile
    var isSwitchingPlayer: Boolean = false

    @Volatile
    internal var media3Callback: Media3SessionCallback? = null

    @Volatile
    private var media3LibraryCallback: Media3LibrarySessionCallback? = null

    @Volatile
    private var placeholderPlayer: androidx.media3.common.Player? = null

    @Volatile
    private var pendingPlayer: androidx.media3.common.Player? = null

    @Volatile
    private var castStatePlayer: CastStatePlayer? = null

    internal fun getMedia3Session(): MediaLibraryService.MediaLibrarySession? = media3Session

    private val commandQueue: MutableSharedFlow<QueuedCommand> = MutableSharedFlow(
        replay = 0,
        extraBufferCapacity = 10,
    )

    init {
        bookmarkHelper = BookmarkHelper(
            playbackManager,
            bookmarkManager,
            settings,
        )
    }

    fun startObserving() {
        if (!needsMedia3Session) {
            applicationScope.launch(Dispatchers.Main) {
                mediaSession!!.setCallback(
                    MediaSessionCallback(
                        playbackManager,
                        episodeManager,
                        enqueueCommand = { tag, command ->
                            val added = commandQueue.tryEmit(Pair(tag, command))
                            if (added) {
                                Timber.i("Added command to queue: $tag")
                            } else {
                                LogBuffer.e(LogBuffer.TAG_PLAYBACK, "Failed to add command to queue: $tag")
                            }
                        },
                        scopeProvider = { scope },
                    ),
                )
            }

            applicationScope.launch {
                commandQueue.collect { (tag, command) ->
                    LogBuffer.i(LogBuffer.TAG_PLAYBACK, "Executing queued command: $tag")
                    command()
                }
            }
        }

        if (needsMedia3Session) {
            hasStartedObserving = true
            observePlaylistRefresh()
            observeArtworkChanges()
            observeForMedia3Updates()
        } else {
            connect()
            observePlaybackState()
            observeCustomMediaActionsVisibility()
            observeMediaNotificationControls()

            val upNextQueueChanges = playbackManager.upNextQueue.getChangesFlowWithLiveCurrentEpisode(episodeManager, podcastManager)
                .distinctUntilChanged { stateOne, stateTwo ->
                    UpNextQueue.State.isEqualWithEpisodeCompare(stateOne, stateTwo) { episodeOne, episodeTwo ->
                        episodeOne.uuid == episodeTwo.uuid &&
                            episodeOne.duration == episodeTwo.duration &&
                            episodeOne.isStarred == episodeTwo.isStarred
                    }
                }

            combine(upNextQueueChanges, settings.artworkConfiguration.flow) { queueState, artworkConfiguration -> queueState to artworkConfiguration }
                .onEach { (queueState, artworkConfiguration) -> updateUpNext(queueState, artworkConfiguration.useEpisodeArtwork) }
                .catch { Timber.e(it) }
                .launchIn(this.scope)
        }
    }

    /**
     * Creates the [MediaLibraryService.MediaLibrarySession] with a [SeedStatePlayer] placeholder.
     * Called from [PlaybackService.onCreate] so that [onGetSession] can return a session
     * before playback starts. The placeholder is released on the first [installPlayer] call.
     */
    @OptIn(UnstableApi::class)
    @MainThread
    fun createSession(service: MediaLibraryService) {
        if (!needsMedia3Session) return
        media3Service = service
        // Day and night can switch while the service is stopped, when no configuration change arrives.
        isNightMode = service.resources.configuration.isNightMode
        // Recreate scope in case release() was called previously (service restart).
        val wasReleased = scope.coroutineContext[Job]?.isActive != true
        if (wasReleased) {
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            // startObserving() can subscribe after release(), so drop those before observing again
            disposables.clear()
        }
        val seedPlayer = SeedStatePlayer(Looper.getMainLooper())
        placeholderPlayer = seedPlayer
        val placeholder = seedPlayer

        forwardingPlayer = PocketCastsForwardingPlayer(
            wrappedPlayer = placeholder,
            onSkipForward = {
                val sourceView = media3RequestSource(default = SourceView.UNKNOWN)
                scope.launch { commandMutex.withLock { playbackManager.skipForwardSuspend(sourceView = sourceView) } }
            },
            onSkipBack = {
                val sourceView = media3RequestSource(default = SourceView.UNKNOWN)
                scope.launch { commandMutex.withLock { playbackManager.skipBackwardSuspend(sourceView = sourceView) } }
            },
            onStop = {
                if (playbackManager.player !is CastPlayer) {
                    val sourceView = media3RequestSource()
                    if (isAutomotive) {
                        // On Automotive a stop command must fully tear down playback, not just pause
                        LogBuffer.i(LogBuffer.TAG_PLAYBACK, "Media3: stop → stop (automotive)")
                        scope.launch { commandMutex.withLock { playbackManager.stopSuspend(sourceView = sourceView) } }
                    } else {
                        LogBuffer.i(LogBuffer.TAG_PLAYBACK, "Media3: stop → pause")
                        scope.launch { commandMutex.withLock { playbackManager.pauseSuspend(sourceView = sourceView) } }
                    }
                }
            },
            onPlay = {
                val sourceView = media3RequestSource()
                scope.launch { commandMutex.withLock { playbackManager.playQueueSuspend(sourceView = sourceView) } }
            },
            onPause = {
                val sourceView = media3RequestSource()
                scope.launch { commandMutex.withLock { playbackManager.pauseSuspend(sourceView = sourceView) } }
            },
            onPlayMediaItem = ::playMediaItem,
            onSeekTo = { positionMs ->
                val sourceView = media3RequestSource()
                scope.launch {
                    commandMutex.withLock {
                        playbackManager.seekToTimeMsSuspend(positionMs.toInt())
                        playbackManager.trackPlaybackSeek(positionMs.toInt(), sourceView)
                    }
                }
            },
            onSkipToQueueItem = ::playQueueItem,
            playGuard = {
                if (Util.isAutomotive(context) && !settings.automotiveConnectedToMediaSession()) {
                    LogBuffer.i(LogBuffer.TAG_PLAYBACK, "Auto start playback ignored just after automotive app restart.")
                    false
                } else {
                    true
                }
            },
            isAutomotive = isAutomotive,
            queueTitle = context.getString(LR.string.up_next),
        ).also { it.updateQueue(latestQueueItems) }

        media3Callback = Media3SessionCallback(
            playbackManager = playbackManager,
            episodeManager = episodeManager,
            podcastManager = podcastManager,
            settings = settings,
            actions = actions,
            bookmarkHelper = bookmarkHelper,
            scopeProvider = { scope },
            contextProvider = { context },
            isTv = isTv,
            isAutomotive = isAutomotive,
            commandMutex = commandMutex,
        )
        media3LibraryCallback = Media3LibrarySessionCallback(
            sessionCallback = media3Callback!!,
            browseTreeProvider = browseTreeProvider,
            playbackManager = playbackManager,
            podcastManager = podcastManager,
            settings = settings,
            packageValidator = if (!BuildConfig.DEBUG) {
                PackageValidator(context, LR.xml.allowed_media_browser_callers)
            } else {
                null
            },
            scopeProvider = { scope },
            contextProvider = { context },
        )

        media3Session = MediaLibraryService.MediaLibrarySession.Builder(service, forwardingPlayer!!, media3LibraryCallback!!)
            .setId("PocketCastsMedia3Session")
            .setExtras(
                Bundle().apply {
                    putBoolean("com.google.android.gms.car.media.ALWAYS_RESERVE_SPACE_FOR.ACTION_QUEUE", true)
                },
            )
            .apply {
                if (!isAutomotive && !isTv) {
                    setSessionActivity(context.getLaunchActivityPendingIntent())
                }
            }
            .build()
        Timber.i("Media3 session created")

        updateMedia3CustomLayout()
        pendingPlayer?.let { player ->
            if (player is CastStatePlayer) {
                installCastPlayerInternal(player)
            } else {
                installPlayer(player)
            }
        }

        // Synchronously seed the SeedStatePlayer so the timeline is non-empty and AAOS
        // shows a Now Playing screen immediately on cold start.
        val episode = playbackManager.getCurrentEpisode()
        if (episode != null) {
            forwardingPlayer?.let { seedPlaceholder(it, episode) }
        }

        // Asynchronously enrich metadata with podcast name + artwork.
        forwardingPlayer?.let { replayMetadataToPlayer(it) }

        // The Media3 observers live in scope and disposables, so release() stopped them
        if (wasReleased && hasStartedObserving) {
            observeForMedia3Updates()
        }
    }

    /**
     * Called from [PlaybackManager] when a [SimplePlayer] is created, providing the
     * underlying ExoPlayer reference so the Media3 session can wrap it.
     */
    @OptIn(UnstableApi::class)
    @MainThread
    fun installPlayer(exoPlayer: androidx.media3.common.Player) {
        if (!needsMedia3Session) return
        val currentPlayer = forwardingPlayer
        if (currentPlayer == null) {
            Timber.i("installPlayer: session not ready, deferring")
            pendingPlayer = exoPlayer
            return
        }
        // Avoid redundant swaps when called with the same player (e.g., multiple play() calls)
        if (currentPlayer.wrappedPlayer === exoPlayer) return
        pendingPlayer = null
        castStatePlayer = null
        currentPlayer.swapPlayer(exoPlayer)
        if (currentPlayer.currentMediaItem.mediaId == MediaItem.DEFAULT_MEDIA_ID) {
            currentPlayer.clearMetadata()
        }
        placeholderPlayer?.release()
        placeholderPlayer = null
        replayMetadataToPlayer(currentPlayer)
        Timber.i("Media3 session player swapped")
    }

    private fun playMediaItem(mediaId: String) {
        media3Callback?.playMediaId(mediaId, media3RequestSource())
    }

    private fun playQueueItem(episodeUuid: String) {
        val sourceView = media3RequestSource()
        scope.launch { commandMutex.withLock { playbackManager.playNowSuspend(episodeUuid, sourceView = sourceView) } }
    }

    // A non-empty timeline lets AAOS show Now Playing and the Up Next queue for a paused episode before playback starts
    @OptIn(UnstableApi::class)
    @MainThread
    private fun seedPlaceholder(player: PocketCastsForwardingPlayer, episode: BaseEpisode) {
        (player.wrappedPlayer as? SeedStatePlayer)?.seed(episode.playedUpToMs.toLong())
    }

    @OptIn(UnstableApi::class)
    @MainThread
    private fun resetToEmptyState() {
        val currentPlayer = forwardingPlayer ?: return
        if (currentPlayer.wrappedPlayer is SeedStatePlayer) return
        val seed = SeedStatePlayer(Looper.getMainLooper())
        currentPlayer.swapPlayer(seed)
        currentPlayer.clearMetadata(title = context.getString(LR.string.automotive_nothing_playing_title))
        placeholderPlayer?.release()
        placeholderPlayer = seed
    }

    /**
     * Resolves the analytics source of the Media3 controller that sent the command being handled.
     * Must be called synchronously from the player callback, before switching threads.
     */
    @OptIn(UnstableApi::class)
    private fun media3RequestSource(default: SourceView = source): SourceView {
        val packageName = runCatching { media3Session?.controllerForCurrentRequest?.packageName }.getOrNull()
        return resolveMediaSessionSource(packageName, isAutomotive, default)
    }

    /**
     * Creates a [CastStatePlayer] and installs it into the Media3 session so that
     * notifications and lock screen controls reflect cast playback state.
     */
    @OptIn(UnstableApi::class)
    @MainThread
    fun installCastPlayer() {
        if (!needsMedia3Session) return
        val player = CastStatePlayer(
            applicationLooper = android.os.Looper.getMainLooper(),
            onPlay = {
                val sourceView = media3RequestSource()
                scope.launch { commandMutex.withLock { playbackManager.playQueueSuspend(sourceView = sourceView) } }
            },
            onPause = {
                val sourceView = media3RequestSource()
                scope.launch { commandMutex.withLock { playbackManager.pauseSuspend(sourceView = sourceView) } }
            },
            onSeekTo = { ms ->
                val sourceView = media3RequestSource()
                scope.launch {
                    commandMutex.withLock {
                        playbackManager.seekToTimeMsSuspend(ms.toInt())
                        playbackManager.trackPlaybackSeek(ms.toInt(), sourceView)
                    }
                }
            },
            onStop = {
                LogBuffer.i(LogBuffer.TAG_PLAYBACK, "Media3: ignoring stop while casting")
            },
        )
        castStatePlayer = player
        installCastPlayerInternal(player)
    }

    /** Installs a [CastStatePlayer], which sends play, pause, seek and stop to PlaybackManager itself. */
    @OptIn(UnstableApi::class)
    @MainThread
    private fun installCastPlayerInternal(castPlayer: CastStatePlayer) {
        val currentPlayer = forwardingPlayer
        if (currentPlayer == null) {
            Timber.i("installCastPlayer: session not ready, deferring")
            pendingPlayer = castPlayer
            return
        }
        if (currentPlayer.wrappedPlayer === castPlayer) return
        pendingPlayer = null
        currentPlayer.swapPlayer(castPlayer, playerHandlesTransport = true)
        placeholderPlayer?.release()
        placeholderPlayer = null
        replayMetadataToPlayer(currentPlayer)
        Timber.i("Media3 session cast player installed")
    }

    /**
     * Asynchronously fetches the current episode metadata and artwork, then applies
     * it to the given [player]. Discarded if the session or the current episode changed during the async work.
     *
     * Called after every player swap ([installPlayer], [installCastPlayerInternal],
     * [createSession]) to ensure the Media3 notification has content. This is
     * necessary because [observeForMedia3Updates] may have dropped the playback
     * state event while [forwardingPlayer] was still null.
     */
    @OptIn(UnstableApi::class)
    private fun replayMetadataToPlayer(player: PocketCastsForwardingPlayer) {
        scope.launch(Dispatchers.IO) {
            try {
                val state = playbackManager.playbackStateRelay.blockingFirst()
                if (state.isEmpty) return@launch
                val episode = episodeManager.findEpisodeByUuid(state.episodeUuid) ?: return@launch
                val podcast = when (episode) {
                    is PodcastEpisode -> podcastManager.findPodcastByUuidBlocking(episode.podcastUuid)
                    else -> null
                }
                val showArtwork = settings.showArtworkOnLockScreen.value
                val useEpisodeArtwork = settings.artworkConfiguration.value.useEpisodeArtwork
                val artworkData = if (showArtwork && !Util.isWearOs(context) && !Util.isAutomotive(context)) {
                    AutoConverter.getPodcastArtworkBitmap(episode, context, useEpisodeArtwork)?.let { bitmap ->
                        java.io.ByteArrayOutputStream().use { stream ->
                            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                android.graphics.Bitmap.CompressFormat.WEBP_LOSSY
                            } else {
                                @Suppress("DEPRECATION")
                                android.graphics.Bitmap.CompressFormat.WEBP
                            }
                            bitmap.compress(format, 80, stream)
                            stream.toByteArray()
                        }
                    }
                } else {
                    null
                }
                val wrappedArtworkUri = if (showArtwork) {
                    resolveAndWrapArtworkUri(episode, podcast, useEpisodeArtwork)
                } else {
                    null
                }
                withContext(Dispatchers.Main) {
                    // The session keeps one player across swaps, so a replay for an episode that changed is stale
                    val currentState = playbackManager.playbackStateRelay.blockingFirst()
                    if (forwardingPlayer === player && currentState.episodeUuid == episode.uuid) {
                        player.updateMetadata(episode, podcast, showArtwork, useEpisodeArtwork, artworkData, artworkUri = wrappedArtworkUri, showRating = !isAutomotive)
                        player.isTransientLoss = currentState.transientLoss
                        updateMedia3CustomLayout()
                        media3Service?.triggerNotificationUpdate()
                    }
                }
            } catch (e: Exception) {
                Timber.e(e, "Failed to replay metadata after player install")
            }
        }
    }

    /**
     * Forwards cast playback state changes to the [CastStatePlayer] so that the
     * Media3 session reflects the correct play/pause/buffering state during cast.
     */
    @MainThread
    fun updateCastState(isPlaying: Boolean, isBuffering: Boolean, positionMs: Long) {
        if (!needsMedia3Session) return
        castStatePlayer?.updateCastState(isPlaying, isBuffering, positionMs)
    }

    fun startServiceIfNeeded(context: Context) {
        val component = resolveMediaBrowserServiceComponent(context)
        if (component == null) {
            Timber.e("No enabled media browser service found in manifest")
            return
        }
        if (needsMedia3Session && media3Session != null) return
        try {
            context.startService(Intent().setComponent(component))
        } catch (e: Exception) {
            LogBuffer.e(LogBuffer.TAG_PLAYBACK, "Failed to start ${component.className}: $e")
            trackServiceStartFailed(component, e)
        }
    }

    private fun trackServiceStartFailed(component: ComponentName, error: Throwable) {
        errorReporter.trackServiceStartFailed(
            service = if (component.className == LegacyPlaybackService::class.java.name) {
                PlaybackServiceType.Legacy
            } else {
                PlaybackServiceType.Media3
            },
            error = error,
            source = playbackManager.lastPlaybackSource,
        )
    }

    private fun startServiceForeground(context: Context, component: ComponentName): ForegroundStart {
        if (_isServiceForeground.value) return ForegroundStart.Started
        val intent = Intent(ACTION_START_PLAYBACK_FOREGROUND).setComponent(component)
        return try {
            ContextCompat.startForegroundService(context, intent)
            ForegroundStart.Unconfirmed
        } catch (e: Exception) {
            LogBuffer.e(LogBuffer.TAG_PLAYBACK, "Failed to start foreground service ${component.className}: $e")
            trackServiceStartFailed(component, e)
            setServiceForeground(false)
            ForegroundStart.Refused
        }
    }

    suspend fun ensureForegroundServiceStarted(context: Context, timeoutMs: Long = 2000L): ForegroundStart {
        if (_isServiceForeground.value) return ForegroundStart.Started
        val component = resolveMediaBrowserServiceComponent(context)
        if (component == null) {
            Timber.e("No enabled media browser service found for foreground start")
            return ForegroundStart.Unconfirmed
        }
        if (startServiceForeground(context, component) == ForegroundStart.Refused) return ForegroundStart.Refused
        if (_isServiceForeground.value) return ForegroundStart.Started
        return withTimeoutOrNull(timeoutMs) {
            isServiceForeground.first { it }
            ForegroundStart.Started
        } ?: ForegroundStart.Unconfirmed
    }

    // Uses applicationScope so it outlives release() and is only started once
    @OptIn(UnstableApi::class)
    private fun observePlaylistRefresh() {
        if (!isAutomotive) return
        settings.refreshStateFlow
            .filter { it is RefreshState.Success || it is RefreshState.Failed }
            .onEach {
                val session = media3Session ?: return@onEach
                try {
                    notifyPlaylistsChanged(session)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e(e, "Failed to notify playlist changes")
                }
            }
            .launchIn(applicationScope)
    }

    // Uses applicationScope so it outlives release() and is only started once
    @OptIn(UnstableApi::class)
    private fun observeArtworkChanges() {
        // Browse lists bake the artwork URI into each item, so reload what a car is showing when the choice changes.
        settings.artworkConfiguration.flow
            .map { it.useEpisodeArtwork }
            .distinctUntilChanged()
            .drop(1)
            .onEach {
                withContext(Dispatchers.Main) {
                    val session = media3Session ?: return@withContext
                    media3LibraryCallback?.notifySubscribedChildrenChanged(session)
                }
            }
            .catch { Timber.e(it, "Failed to refresh browse lists after artwork setting change") }
            .launchIn(applicationScope)

        // An episode's artwork link changes once its image is downloaded. When an image arrives after the car stopped
        // waiting for it, reload what the car shows, so it loads the image from the new link.
        albumArtCache.lateDownloads
            .onEach {
                withContext(Dispatchers.Main) {
                    val session = media3Session ?: return@withContext
                    media3LibraryCallback?.notifySubscribedChildrenChanged(session)
                }
                // Only the car's now playing and Up Next artwork use these links.
                if (isAutomotive) {
                    lateArtworkRefreshes.accept(Unit)
                }
            }
            .catch { Timber.e(it, "Failed to refresh car artwork after a late download") }
            .launchIn(applicationScope)
    }

    @OptIn(UnstableApi::class)
    private fun observeForMedia3Updates() {
        if (isAutomotive) {
            playbackManager.playbackStateRelay
                .map { it.isError }
                .distinctUntilChanged()
                // Skip the BehaviorRelay's initial replay so we don't detach the session that
                // PlaybackService.onCreate just attached; only react to genuine transitions after startup.
                .skip(1)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribeBy(
                    onNext = { hasError -> setMedia3SessionAttached(!hasError) },
                    onError = { Timber.e(it, "Error observing automotive active state") },
                )
                .addTo(disposables)
        }

        val episodeAndState = playbackManager.playbackStateRelay
            .distinctUntilChanged { old, new ->
                old.episodeUuid == new.episodeUuid &&
                    old.state == new.state &&
                    old.isPlaying == new.isPlaying &&
                    old.transientLoss == new.transientLoss &&
                    old.isBuffering == new.isBuffering
            }
            .observeOn(Schedulers.io())
            .switchMap { state ->
                if (state.isEmpty) {
                    Observable.just(Optional.empty<BaseEpisode>() to state)
                } else {
                    episodeManager.findEpisodeByUuidRxFlowable(state.episodeUuid)
                        .distinctUntilChanged(BaseEpisode.isMediaSessionEqual)
                        .map { Optional.of(it) to state }
                        .onErrorReturn { Optional.empty<BaseEpisode>() to state }
                        .toObservable()
                }
            }

        val artworkConfig = settings.artworkConfiguration.flow.asObservable()
        val showArtworkOnLockScreen = settings.showArtworkOnLockScreen.flow.asObservable()

        Observables.combineLatest(
            episodeAndState,
            artworkConfig,
            showArtworkOnLockScreen,
            lateArtworkRefreshes,
        ) { episodeState, config, showArtwork, _ ->
            Triple(episodeState, config.useEpisodeArtwork, showArtwork)
        }
            .observeOn(Schedulers.io())
            .map<Optional<MediaUpdateData>> { (episodeState, useEpisodeArtwork, showArtwork) ->
                val (episodeOpt, state) = episodeState
                if (!episodeOpt.isPresent()) {
                    return@map Optional.empty()
                }
                val episode = episodeOpt.get()!!
                val podcast = when (episode) {
                    is PodcastEpisode -> podcastManager.findPodcastByUuidBlocking(episode.podcastUuid)
                    else -> null
                }
                val artworkData = if (showArtwork && !Util.isWearOs(context) && !Util.isAutomotive(context)) {
                    AutoConverter.getPodcastArtworkBitmap(
                        episode,
                        context,
                        useEpisodeArtwork,
                    )?.let { bitmap ->
                        java.io.ByteArrayOutputStream().use { stream ->
                            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                android.graphics.Bitmap.CompressFormat.WEBP_LOSSY
                            } else {
                                @Suppress("DEPRECATION")
                                android.graphics.Bitmap.CompressFormat.WEBP
                            }
                            bitmap.compress(format, 80, stream)
                            stream.toByteArray()
                        }
                    }
                } else {
                    null
                }
                // Resolved off the main thread, because the car's artwork lookup checks for files on disk.
                val artworkUri = if (showArtwork) {
                    resolveAndWrapArtworkUri(episode, podcast, useEpisodeArtwork)
                } else {
                    null
                }
                Optional.of(
                    MediaUpdateData(episode, podcast, state, showArtwork, useEpisodeArtwork, artworkData, artworkUri),
                )
            }
            .observeOn(AndroidSchedulers.mainThread())
            .subscribeBy(
                onNext = { dataOpt ->
                    val player = forwardingPlayer ?: return@subscribeBy
                    val data = dataOpt.get()
                    if (data == null) {
                        if (isAutomotive) {
                            resetToEmptyState()
                            updateMedia3CustomLayout()
                        } else {
                            player.clearMetadata()
                        }
                        return@subscribeBy
                    }
                    // An episode can arrive after the session was created empty, e.g. Up Next syncing in after sign-in
                    if (isAutomotive) {
                        seedPlaceholder(player, data.episode)
                    }
                    player.updateMetadata(
                        data.episode,
                        data.podcast,
                        data.showArtwork,
                        data.useEpisodeArtwork,
                        data.artworkData,
                        artworkUri = data.artworkUri,
                        showRating = !isAutomotive,
                    )
                    val transientLossChanged = player.isTransientLoss != data.state.transientLoss
                    player.isTransientLoss = data.state.transientLoss
                    updateMedia3CustomLayout()
                    // The notification reads this flag but the player only sends events when its own state changes
                    if (transientLossChanged) media3Service?.triggerNotificationUpdate()
                },
                onError = { Timber.e(it, "Error observing Media3 updates") },
            )
            .addTo(disposables)

        playbackManager.playbackStateRelay
            .map { it.playbackSpeed }
            .distinctUntilChanged()
            .observeOn(AndroidSchedulers.mainThread())
            .subscribeBy(
                onNext = { updateMedia3CustomLayout() },
                onError = { Timber.e(it, "Error observing speed changes") },
            )
            .addTo(disposables)

        combine(
            settings.customMediaActionsVisibility.flow,
            settings.mediaControlItems.flow,
            settings.cachedSubscription.flow,
            FeatureFlag.isEnabledFlow(Feature.MEDIA_ACTION_BOOKMARK),
        ) { visibility, items, subscription, bookmarkEnabled -> listOf(visibility, items, subscription != null, bookmarkEnabled) }
            .distinctUntilChanged()
            .onEach { withContext(Dispatchers.Main) { updateMedia3CustomLayout() } }
            .catch { Timber.e(it) }
            .launchIn(scope)

        playbackManager.upNextQueue.changesObservable
            .observeOn(Schedulers.io())
            .subscribeBy(
                onNext = {
                    media3Session?.notifyChildrenChanged(UP_NEXT_ROOT, Int.MAX_VALUE, null)
                },
                onError = { Timber.e(it, "Error observing Up Next changes") },
            )
            .addTo(disposables)

        val queueEpisodes = playbackManager.upNextQueue.changesFlow
            .map { state -> (state as? UpNextQueue.State.Loaded)?.queue?.take(MEDIA3_QUEUE_MAX_ITEMS).orEmpty() }
            .distinctUntilChanged()
        val useEpisodeArtwork = settings.artworkConfiguration.flow.map { it.useEpisodeArtwork }.distinctUntilChanged()
        val showArtwork = settings.showArtworkOnLockScreen.flow
        combine(
            queueEpisodes,
            useEpisodeArtwork,
            showArtwork,
            // Rebuilt once a late image is downloaded, as the car's artwork links change then
            lateArtworkRefreshes.asFlow(),
        ) { episodes, useEpisodeArtwork, showArtwork, _ ->
            // Caught here rather than downstream so one failed build doesn't end queue updates for the session
            try {
                buildQueueMediaItems(episodes, useEpisodeArtwork, showArtwork)
            } catch (e: Exception) {
                Timber.e(e, "Failed to build the Up Next queue for the Media3 session")
                null
            }
        }
            .filterNotNull()
            .flowOn(Dispatchers.IO)
            .onEach { items ->
                withContext(Dispatchers.Main) {
                    latestQueueItems = items
                    forwardingPlayer?.updateQueue(items)
                }
            }
            .catch { Timber.e(it, "Error observing Up Next queue for the Media3 session") }
            .launchIn(scope)
    }

    private fun buildQueueMediaItems(
        episodes: List<BaseEpisode>,
        useEpisodeArtwork: Boolean,
        showArtwork: Boolean,
    ): List<MediaItem> {
        val podcastsByUuid = mutableMapOf<String, Podcast?>()
        return episodes.map { episode ->
            val podcast = (episode as? PodcastEpisode)?.podcastUuid?.let { podcastUuid ->
                podcastsByUuid.getOrPut(podcastUuid) { podcastManager.findPodcastByUuidBlocking(podcastUuid) }
            }
            val artworkUri = if (showArtwork) resolveAndWrapArtworkUri(episode, podcast, useEpisodeArtwork) else null
            buildEpisodeMediaItem(episode, podcast, artworkUri = artworkUri)
        }
    }

    // Automotive folder artwork follows the car's day and night mode, so the folder tiles reload when it switches.
    @OptIn(UnstableApi::class)
    fun onConfigurationChanged(newConfig: Configuration) {
        val nightMode = newConfig.isNightMode
        if (!isAutomotive || nightMode == isNightMode) return
        isNightMode = nightMode
        media3Session?.notifyChildrenChanged(PODCASTS_ROOT, Int.MAX_VALUE, null)
    }

    @OptIn(UnstableApi::class)
    @VisibleForTesting
    internal suspend fun notifyPlaylistsChanged(session: MediaLibraryService.MediaLibrarySession) {
        session.notifyChildrenChanged(FILTERS_ROOT, Int.MAX_VALUE, null)
        playlistManager.playlistPreviewsFlow().first().forEach { playlist ->
            session.notifyChildrenChanged(playlist.uuid, Int.MAX_VALUE, null)
        }
    }

    @OptIn(UnstableApi::class)
    private fun setMedia3SessionAttached(attached: Boolean) {
        val session = media3Session ?: return
        val service = media3Service ?: return
        try {
            if (attached) {
                if (!service.sessions.contains(session)) {
                    service.addSession(session)
                }
            } else {
                if (service.sessions.contains(session)) {
                    service.removeSession(session)
                }
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to ${if (attached) "add" else "remove"} Media3 session")
        }
    }

    @OptIn(UnstableApi::class)
    private fun updateMedia3CustomLayout() {
        val session = media3Session ?: return
        if (Util.isWearOs(context)) return

        val buttons = mutableListOf<CommandButton>()
        val currentEpisode = playbackManager.getCurrentEpisode()

        if (isAutomotive) {
            val layout = automotiveStrategy!!.buildLayout(
                playbackManager,
                settings,
                context,
                ::buildAutomotiveCustomActionButton,
            )
            val allButtons = layout.primaryButtons + layout.overflowButtons
            if (allButtons != lastAutomotiveButtons) {
                lastAutomotiveButtons = allButtons
                // Media button preferences, unlike a custom layout, let the slotted skip buttons hide next/previous
                session.setMediaButtonPreferences(allButtons)
            }
            return
        } else {
            // Mobile/other: existing behavior unchanged
            if (useCustomSkipButtons()) {
                buttons.add(
                    CommandButton.Builder(CommandButton.ICON_SKIP_BACK)
                        .setSessionCommand(SessionCommand(APP_ACTION_SKIP_BACK, Bundle.EMPTY))
                        .setDisplayName(context.getString(LR.string.skip_back))
                        .setCustomIconResId(IR.drawable.media_skipback)
                        .build(),
                )
                buttons.add(
                    CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD)
                        .setSessionCommand(SessionCommand(APP_ACTION_SKIP_FWD, Bundle.EMPTY))
                        .setDisplayName(context.getString(LR.string.skip_forward))
                        .setCustomIconResId(IR.drawable.media_skipforward)
                        .build(),
                )
            }

            settings.visibleMediaControls().forEach { mediaControl ->
                buildCustomActionButton(mediaControl, currentEpisode)?.let(buttons::add)
            }
        }

        session.setCustomLayout(buttons)
        session.setMediaButtonPreferences(buttons)
    }

    private fun buildCustomActionButton(mediaControl: MediaNotificationControls, currentEpisode: BaseEpisode?): CommandButton? {
        return customActionButtonBuilder(mediaControl, currentEpisode)?.build()
    }

    // Pinned to overflow so a button like Play next (ICON_NEXT) can't claim the forward slot
    @OptIn(UnstableApi::class)
    private fun buildAutomotiveCustomActionButton(
        mediaControl: MediaNotificationControls,
        currentEpisode: BaseEpisode?,
    ): CommandButton? {
        return customActionButtonBuilder(mediaControl, currentEpisode)?.setSlots(CommandButton.SLOT_OVERFLOW)?.build()
    }

    private fun customActionButtonBuilder(
        mediaControl: MediaNotificationControls,
        currentEpisode: BaseEpisode?,
    ): CommandButton.Builder? {
        return when (mediaControl) {
            MediaNotificationControls.Archive ->
                CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                    .setSessionCommand(SessionCommand(APP_ACTION_ARCHIVE, Bundle.EMPTY))
                    .setDisplayName(context.getString(LR.string.archive))
                    .setCustomIconResId(IR.drawable.ic_archive)

            MediaNotificationControls.MarkAsPlayed ->
                CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                    .setSessionCommand(SessionCommand(APP_ACTION_MARK_AS_PLAYED, Bundle.EMPTY))
                    .setDisplayName(context.getString(LR.string.mark_as_played))
                    .setCustomIconResId(IR.drawable.auto_markasplayed)

            MediaNotificationControls.PlayNext ->
                CommandButton.Builder(CommandButton.ICON_NEXT)
                    .setSessionCommand(SessionCommand(APP_ACTION_PLAY_NEXT, Bundle.EMPTY))
                    .setDisplayName(context.getString(LR.string.play_next))
                    .setCustomIconResId(com.google.android.gms.cast.framework.R.drawable.cast_ic_mini_controller_skip_next)

            MediaNotificationControls.PlaybackSpeed -> {
                if (playbackManager.isAudioEffectsAvailable()) {
                    CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                        .setSessionCommand(SessionCommand(APP_ACTION_CHANGE_SPEED, Bundle.EMPTY))
                        .setDisplayName(context.getString(LR.string.playback_speed))
                        .setCustomIconResId(speedToDrawable(playbackManager.getPlaybackSpeed()))
                } else {
                    null
                }
            }

            MediaNotificationControls.Star -> {
                if (currentEpisode is PodcastEpisode) {
                    if (currentEpisode.isStarred) {
                        CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                            .setSessionCommand(SessionCommand(APP_ACTION_UNSTAR, Bundle.EMPTY))
                            .setDisplayName(context.getString(LR.string.unstar))
                            .setCustomIconResId(IR.drawable.auto_starred)
                    } else {
                        CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                            .setSessionCommand(SessionCommand(APP_ACTION_STAR, Bundle.EMPTY))
                            .setDisplayName(context.getString(LR.string.star))
                            .setCustomIconResId(IR.drawable.auto_star)
                    }
                } else {
                    null
                }
            }

            MediaNotificationControls.Bookmark ->
                CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                    .setSessionCommand(SessionCommand(APP_ACTION_ADD_BOOKMARK, Bundle.EMPTY))
                    .setDisplayName(context.getString(LR.string.add_bookmark))
                    .setCustomIconResId(IR.drawable.ic_bookmark)
        }
    }

    /**
     * Resolves an artwork URI for the given episode. On automotive the URI goes through
     * [AlbumArtContentProvider][au.com.shiftyjelly.pocketcasts.repositories.playback.auto.AlbumArtContentProvider]
     * so that AAOS can load it via a content:// scheme, matching the artwork shown in the browse lists
     * (including embedded file artwork and the podcast artwork fallback).
     */
    private fun resolveAndWrapArtworkUri(
        episode: BaseEpisode,
        podcast: Podcast?,
        useEpisodeArtwork: Boolean = true,
    ): android.net.Uri? {
        if (isAutomotive) {
            return AutoConverter.getPodcastArtworkUri(
                podcast,
                episode,
                context,
                useEpisodeArtwork,
                albumArtCache::isDownloaded,
            )
        }
        val url = when (episode) {
            is PodcastEpisode -> {
                if (useEpisodeArtwork) {
                    episode.imageUrl?.takeIf { it.isNotBlank() }
                        ?: podcast?.getArtworkUrl(480)?.takeIf { it.isNotBlank() }
                } else {
                    podcast?.getArtworkUrl(480)?.takeIf { it.isNotBlank() }
                }
            }

            is UserEpisode -> {
                episode.artworkUrl?.takeIf { it.isNotBlank() }
            }
        } ?: return null
        return url.toUri()
    }

    fun release() {
        disposables.clear()
        scope.cancel()
        if (needsMedia3Session) {
            lastAutomotiveButtons = emptyList()
            media3Session?.release()
            media3Session = null
            media3Service = null
            forwardingPlayer?.detach()
            forwardingPlayer = null
            placeholderPlayer?.release()
            placeholderPlayer = null
            castStatePlayer = null
            media3Callback = null
            media3LibraryCallback = null
            pendingPlayer = null
        } else {
            mediaSession?.release()
        }
    }

    private fun observeCustomMediaActionsVisibility() {
        scope.launch {
            settings.customMediaActionsVisibility.flow.collect {
                withContext(Dispatchers.Main) {
                    val playbackStateCompat = getPlaybackStateCompat(playbackManager.playbackStateRelay.blockingFirst(), currentEpisode = playbackManager.getCurrentEpisode())
                    updatePlaybackState(playbackStateCompat)
                }
            }
        }
    }

    private fun observeMediaNotificationControls() {
        scope.launch {
            combine(
                settings.mediaControlItems.flow,
                settings.cachedSubscription.flow,
                FeatureFlag.isEnabledFlow(Feature.MEDIA_ACTION_BOOKMARK),
            ) { items, subscription, bookmarkEnabled -> Triple(items, subscription != null, bookmarkEnabled) }
                .distinctUntilChanged()
                .collect {
                    withContext(Dispatchers.Main) {
                        val playbackStateCompat = getPlaybackStateCompat(playbackManager.playbackStateRelay.blockingFirst(), currentEpisode = playbackManager.getCurrentEpisode())
                        updatePlaybackState(playbackStateCompat)
                    }
                }
        }
    }

    private fun connect() {
        // MediaBrowserCompat must be created on a thread with a Looper (main thread).
        // startObserving() may be called from a background dispatcher (e.g., AutomotiveApplication).
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            val component = resolveMediaBrowserServiceComponent(context) ?: run {
                Timber.e("No enabled media browser service found for connect()")
                return@post
            }
            val connectionCallback = object : MediaBrowserCompat.ConnectionCallback() {}
            val mediaBrowser = MediaBrowserCompat(context, component, connectionCallback, null)
            mediaBrowser.connect()
        }
    }

    /**
     * Resolves the currently-enabled media browser service from the manifest.
     * This avoids hardcoding service class names, which differ between app variants
     * (e.g., phone uses [PlaybackService]/[LegacyPlaybackService],
     * automotive uses AutoPlaybackService).
     */
    private fun resolveMediaBrowserServiceComponent(context: Context): ComponentName? {
        val intent = Intent("android.media.browse.MediaBrowserService").apply {
            setPackage(context.packageName)
        }
        val services = context.packageManager.queryIntentServices(intent, 0)
        return services.firstOrNull()?.serviceInfo?.let {
            ComponentName(it.packageName, it.name)
        }
    }

    private fun getPlaybackStateRx(playbackState: PlaybackState, currentEpisode: Optional<BaseEpisode>): io.reactivex.Single<PlaybackStateCompat> {
        return io.reactivex.Single.fromCallable {
            getPlaybackStateCompat(playbackState, currentEpisode.get())
        }
    }

    private fun updatePlaybackState(playbackState: PlaybackStateCompat) {
        Timber.i("MediaSession playback state. $playbackState")
        mediaSession?.setPlaybackState(playbackState)
    }

    private fun getPlaybackStateCompat(playbackState: PlaybackState, currentEpisode: BaseEpisode?): PlaybackStateCompat {
        if (playbackState.isError) {
            mediaSession?.isActive = false
            return PlaybackStateCompat.Builder()
                .setState(PlaybackStateCompat.STATE_ERROR, 0, 0f)
                .setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR, playbackState.lastErrorMessage)
                .build()
        }

        if (playbackState.isPlaying || playbackState.transientLoss) {
            mediaSession?.isActive = true
        }

        if (playbackState.isEmpty || currentEpisode == null) {
            val stateBuilder = PlaybackStateCompat.Builder().setState(PlaybackStateCompat.STATE_NONE, 0, 0f)
            return stateBuilder.build()
        }

        val state = if (playbackState.isPlaying) {
            if (playbackState.isBuffering) PlaybackStateCompat.STATE_BUFFERING else PlaybackStateCompat.STATE_PLAYING
        } else {
            if (playbackState.state == PlaybackState.State.STOPPED) PlaybackStateCompat.STATE_STOPPED else PlaybackStateCompat.STATE_PAUSED
        }

        val currentSpeed = playbackState.playbackSpeed
        val stateBuilder = PlaybackStateCompat.Builder()
            .setState(state, playbackState.positionMs.toLong(), currentSpeed.toFloat(), SystemClock.elapsedRealtime())
            .setActions(getSupportedActions(playbackState))
            .setExtras(
                Bundle().apply {
                    putString(PLAYBACK_STATE_EXTRAS_KEY_MEDIA_ID, currentEpisode.uuid)
                    putBoolean(EXTRA_TRANSIENT, playbackState.transientLoss)
                },
            )

        if (!Util.isWearOs(context)) {
            addCustomActions(stateBuilder, currentEpisode, playbackState)
        }

        return stateBuilder.build()
    }

    private fun getSupportedActions(playbackState: PlaybackState): Long {
        val prepareActions = PlaybackStateCompat.ACTION_PREPARE or
            PlaybackStateCompat.ACTION_PREPARE_FROM_MEDIA_ID or
            PlaybackStateCompat.ACTION_PREPARE_FROM_SEARCH

        if (playbackState.isEmpty) {
            return PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH or
                PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID or
                prepareActions
        } else {
            val actions = PlaybackStateCompat.ACTION_PLAY or
                PlaybackStateCompat.ACTION_PAUSE or
                PlaybackStateCompat.ACTION_SEEK_TO or
                PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH or
                PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID or
                PlaybackStateCompat.ACTION_PLAY_PAUSE or
                PlaybackStateCompat.ACTION_STOP or
                PlaybackStateCompat.ACTION_SKIP_TO_QUEUE_ITEM or
                PlaybackStateCompat.ACTION_FAST_FORWARD or
                PlaybackStateCompat.ACTION_REWIND or
                prepareActions

            return if (useCustomSkipButtons()) {
                actions
            } else {
                PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                    PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                    actions
            }
        }
    }

    private fun updateUpNext(upNext: UpNextQueue.State, useEpisodeArtwork: Boolean) {
        try {
            mediaSession?.setQueueTitle("Up Next")
            if (upNext is UpNextQueue.State.Loaded) {
                updateMetadata(upNext.episode, useEpisodeArtwork)

                val items = upNext.queue.map { episode ->
                    val podcastUuid = if (episode is PodcastEpisode) episode.podcastUuid else null
                    val podcast = podcastUuid?.let { podcastManager.findPodcastByUuidBlocking(it) }
                    val podcastTitle = episode.displaySubtitle(podcast)
                    val localUri = AutoConverter.getPodcastArtworkUri(
                        podcast,
                        episode,
                        context,
                        settings.artworkConfiguration.value.useEpisodeArtwork,
                        albumArtCache::isDownloaded,
                    )
                    val description = MediaDescriptionCompat.Builder()
                        .setDescription(episode.episodeDescription)
                        .setTitle(episode.title)
                        .setSubtitle(podcastTitle)
                        .setMediaId(episode.uuid)
                        .setIconUri(localUri)
                        .build()

                    return@map MediaSessionCompat.QueueItem(description, episode.adapterId)
                }
                mediaSession?.setQueue(items)
            } else {
                updateMetadata(null, useEpisodeArtwork)
                mediaSession?.setQueue(emptyList())

                val playbackStateCompat = getPlaybackStateCompat(PlaybackState(state = PlaybackState.State.EMPTY), currentEpisode = null)
                updatePlaybackState(playbackStateCompat)
            }
        } catch (e: Exception) {
            Timber.e(e)
        }
    }

    private fun observePlaybackState() {
        val ignoreStates = listOf(
            PlaybackManager.LastChangeFrom.OnUpdateBufferPosition.value,
            PlaybackManager.LastChangeFrom.OnUpdateCurrentPosition.value,
            PlaybackManager.LastChangeFrom.OnUserSeeking.value,
        )

        var previousEpisode: BaseEpisode? = null

        playbackManager.playbackStateRelay
            .observeOn(Schedulers.io())
            .switchMap { state ->
                val episodeSource =
                    if (state.isEmpty) {
                        Observable.just(Optional.empty())
                    } else {
                        episodeManager.findEpisodeByUuidRxFlowable(state.episodeUuid)
                            .distinctUntilChanged(BaseEpisode.isMediaSessionEqual)
                            .map { Optional.of(it) }
                            .onErrorReturn { Optional.empty() }
                            .toObservable()
                    }
                Observables.combineLatest(Observable.just(state), episodeSource)
            }
            .filter {
                !ignoreStates.contains(it.first.lastChangeFrom) || !BaseEpisode.isMediaSessionEqual(it.second.get(), previousEpisode)
            }
            .doOnNext {
                previousEpisode = it.second.get()
            }
            .switchMap { (state, episode) -> getPlaybackStateRx(state, episode).toObservable().onErrorResumeNext(Observable.empty()) }
            .switchMap {
                Observable.fromCallable { updatePlaybackState(it) }
                    .doOnError { LogBuffer.e(LogBuffer.TAG_PLAYBACK, "Error updating playback state in media session: ${it.message}") }.retry(3)
            }
            .ignoreElements()
            .observeOn(AndroidSchedulers.mainThread())
            .subscribeBy(
                onError = { throwable ->
                    LogBuffer.e(LogBuffer.TAG_PLAYBACK, "MEDIA SESSION ERROR: Error updating playback state: ${throwable.message}")
                },
            ).addTo(disposables)
    }

    private fun updateMetadata(episode: BaseEpisode?, useEpisodeArtwork: Boolean) {
        if (episode == null) {
            Timber.i("MediaSession metadata. Nothing Playing.")
            mediaSession?.setMetadata(NOTHING_PLAYING)
            return
        }

        val podcastUuid = if (episode is PodcastEpisode) episode.podcastUuid else null
        val podcast = podcastUuid?.let { podcastManager.findPodcastByUuidBlocking(it) }

        val podcastTitle = episode.displaySubtitle(podcast)
        val safeCharacterPodcastTitle = podcastTitle.replace("%", "pct")
        var nowPlayingBuilder = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, episode.uuid)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, safeCharacterPodcastTitle)
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, episode.durationMs.toLong())
            .putString(MediaMetadataCompat.METADATA_KEY_GENRE, "Podcast")
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, episode.title)

        if (episode is PodcastEpisode) {
            nowPlayingBuilder.putRating(MediaMetadataCompat.METADATA_KEY_RATING, RatingCompat.newHeartRating(episode.isStarred))
        }

        if (podcast != null && podcast.author.isNotEmpty()) {
            nowPlayingBuilder.putString(MediaMetadataCompat.METADATA_KEY_ALBUM, podcast.author)
        }

        Timber.i("MediaSession metadata. Episode: ${episode.uuid} ${episode.title} Duration: ${episode.durationMs.toLong()}")

        if (settings.showArtworkOnLockScreen.value) {
            val bitmapUri = AutoConverter.getPodcastArtworkUri(
                podcast,
                episode,
                context,
                useEpisodeArtwork,
                albumArtCache::isDownloaded,
            )?.toString()
            nowPlayingBuilder = nowPlayingBuilder.putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI, bitmapUri)
            if (Util.isAutomotive(context)) nowPlayingBuilder = nowPlayingBuilder.putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON_URI, bitmapUri)

            if (!Util.isWearOs(context) && !Util.isAutomotive(context)) {
                AutoConverter.getPodcastArtworkBitmap(episode, context, useEpisodeArtwork)?.let { bitmap ->
                    nowPlayingBuilder = nowPlayingBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, bitmap)
                }
            }
            Timber.i("MediaSession metadata. With artwork.")
        }

        val nowPlaying = nowPlayingBuilder.build()
        mediaSession?.setMetadata(nowPlaying)
    }

    private fun addCustomActions(stateBuilder: PlaybackStateCompat.Builder, currentEpisode: BaseEpisode, playbackState: PlaybackState) {
        if (useCustomSkipButtons()) {
            addCustomAction(stateBuilder, APP_ACTION_SKIP_BACK, "Skip back", IR.drawable.media_skipback)
            addCustomAction(stateBuilder, APP_ACTION_SKIP_FWD, "Skip forward", IR.drawable.media_skipforward)
        }

        settings.visibleMediaControls().forEach { mediaControl ->
            when (mediaControl) {
                MediaNotificationControls.Archive -> addCustomAction(stateBuilder, APP_ACTION_ARCHIVE, "Archive", IR.drawable.ic_archive)

                MediaNotificationControls.MarkAsPlayed -> addCustomAction(stateBuilder, APP_ACTION_MARK_AS_PLAYED, "Mark as played", IR.drawable.auto_markasplayed)

                MediaNotificationControls.PlayNext -> addCustomAction(stateBuilder, APP_ACTION_PLAY_NEXT, "Play next", com.google.android.gms.cast.framework.R.drawable.cast_ic_mini_controller_skip_next)

                MediaNotificationControls.PlaybackSpeed -> {
                    if (playbackManager.isAudioEffectsAvailable()) {
                        stateBuilder.addCustomAction(APP_ACTION_CHANGE_SPEED, "Change speed", speedToDrawable(playbackState.playbackSpeed))
                    }
                }

                MediaNotificationControls.Star -> {
                    if (currentEpisode is PodcastEpisode) {
                        if (currentEpisode.isStarred) {
                            addCustomAction(stateBuilder, APP_ACTION_UNSTAR, "Unstar", IR.drawable.auto_starred)
                        } else {
                            addCustomAction(stateBuilder, APP_ACTION_STAR, "Star", IR.drawable.auto_star)
                        }
                    }
                }

                MediaNotificationControls.Bookmark -> addCustomAction(stateBuilder, APP_ACTION_ADD_BOOKMARK, context.getString(LR.string.add_bookmark), IR.drawable.ic_bookmark)
            }
        }
    }

    private fun addCustomAction(stateBuilder: PlaybackStateCompat.Builder, action: String, name: CharSequence, @DrawableRes icon: Int) {
        val addToWearExtras = Bundle().apply {
            putBoolean("android.support.wearable.media.extra.CUSTOM_ACTION_SHOW_ON_WEAR", true)
        }

        val skipBackBuilder = PlaybackStateCompat.CustomAction.Builder(action, name, icon).apply {
            setExtras(addToWearExtras)
        }
        stateBuilder.addCustomAction(skipBackBuilder.build())
    }

    internal inner class MediaSessionCallback(
        val playbackManager: PlaybackManager,
        val episodeManager: EpisodeManager,
        val enqueueCommand: (String, suspend () -> Unit) -> Unit,
        scopeProvider: () -> CoroutineScope,
    ) : MediaSessionCompat.Callback() {

        // Multi-tap media button actions run after the callback returns, so the
        // source of the controller that sent the last button press is kept here.
        @Volatile
        private var mediaButtonSource: SourceView = source

        private val mediaButtonEventHandler = MediaButtonEventHandler(
            scopeProvider = scopeProvider,
            onImmediatePlay = {
                playbackManager.playIfNotPlaying(sourceView = mediaButtonSource)
            },
            onMediaEvent = { event ->
                LogBuffer.i(LogBuffer.TAG_PLAYBACK, "Media button output event: $event")
                when (event) {
                    MediaEvent.SingleTap -> handleMediaButtonSingleTap()
                    MediaEvent.DoubleTap -> handleMediaButtonDoubleTap()
                    MediaEvent.TripleTap -> handleMediaButtonTripleTap()
                }
            },
            isPlaying = { playbackManager.isPlaying() },
            togglesImmediately = isTv,
        )

        override fun onMediaButtonEvent(mediaButtonEvent: Intent): Boolean {
            if (Intent.ACTION_MEDIA_BUTTON != mediaButtonEvent.action) {
                logEvent("onMediaButtonEvent(${mediaButtonEvent.action ?: "unknown action"})")
                return super.onMediaButtonEvent(mediaButtonEvent)
            }

            val keyEvent = IntentCompat.getParcelableExtra(
                mediaButtonEvent,
                Intent.EXTRA_KEY_EVENT,
                KeyEvent::class.java,
            ) ?: return false
            logEvent(keyEvent.toString())
            if (keyEvent.action == KeyEvent.ACTION_DOWN) {
                LogBuffer.i(LogBuffer.TAG_PLAYBACK, "Media button Android event: keyCode=${keyEvent.keyCode}")
                mediaButtonSource = currentSource()
            }

            return if (mediaButtonEventHandler.handle(keyEvent)) {
                true
            } else {
                super.onMediaButtonEvent(mediaButtonEvent)
            }
        }

        private fun onAddBookmark(fromMediaAction: Boolean) {
            logEvent("add bookmark")
            scope.launch(Dispatchers.Main) {
                try {
                    val isAndroidAuto = Util.isAndroidAutoConnectedFlow(context).first()
                    // Serialized so a double tap finds the first bookmark instead of adding a duplicate.
                    commandMutex.withLock { bookmarkHelper.handleAddBookmarkAction(context, isAndroidAuto, fromMediaAction) }
                } catch (e: Exception) {
                    Timber.e(e, "Add bookmark failed")
                }
            }
        }

        private fun logEvent(action: String) {
            val userInfo = runCatching {
                val info = mediaSession!!.currentControllerInfo
                "Controller: ${info.packageName} pid: ${info.pid} uid: ${info.uid}"
            }.getOrNull()
            LogBuffer.i(LogBuffer.TAG_PLAYBACK, "Event from Media Session to $action. ${userInfo.orEmpty()}")
        }

        /**
         * Resolves the analytics source of the controller that sent the current command.
         * Only valid while a callback is running, so it must be read before launching a coroutine.
         */
        private fun currentSource(default: SourceView = source): SourceView {
            val packageName = runCatching { mediaSession?.currentControllerInfo?.packageName }.getOrNull()
            return resolveMediaSessionSource(packageName, isAutomotive, default)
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

        private fun handleMediaButtonAction(action: HeadphoneAction) {
            when (action) {
                HeadphoneAction.ADD_BOOKMARK -> onAddBookmark(fromMediaAction = false)

                HeadphoneAction.SKIP_FORWARD -> {
                    val sourceView = mediaButtonSource
                    skipForward(sourceView)
                    if (!playbackManager.isPlaying()) {
                        enqueueCommand("play") { playbackManager.playQueueSuspend(sourceView) }
                    }
                }

                HeadphoneAction.SKIP_BACK -> {
                    skipBackward(mediaButtonSource)
                }

                HeadphoneAction.NEXT_CHAPTER,
                HeadphoneAction.PREVIOUS_CHAPTER,
                -> Timber.e(ACTION_NOT_SUPPORTED)
            }
        }

        override fun onPrepareFromSearch(query: String?, extras: Bundle?) {
            super.onPrepareFromSearch(query, extras)
            onPlayFromSearch(query, extras)
        }

        override fun onPrepareFromMediaId(mediaId: String?, extras: Bundle?) {
            super.onPrepareFromMediaId(mediaId, extras)
            onPlayFromMediaId(mediaId, extras)
        }

        override fun onPlay() {
            if (Util.isAutomotive(context) && !settings.automotiveConnectedToMediaSession()) {
                LogBuffer.i(LogBuffer.TAG_PLAYBACK, "Auto start playback ignored just after automotive app restart.")
                return
            }

            logEvent("play")
            val sourceView = currentSource()
            enqueueCommand("play") { playbackManager.playQueueSuspend(sourceView = sourceView) }
        }

        override fun onPause() {
            logEvent("pause")
            val sourceView = currentSource()
            enqueueCommand("pause") { playbackManager.pauseSuspend(sourceView = sourceView) }
        }

        override fun onPlayFromSearch(query: String?, extras: Bundle?) {
            logEvent("play from search")
            actions.performPlayFromSearch(query)
        }

        override fun onStop() {
            if (playbackManager.player !is CastPlayer) {
                logEvent("stop")
                val sourceView = currentSource()
                enqueueCommand("stop") { playbackManager.pauseSuspend(sourceView = sourceView) }
            }
        }

        override fun onSkipToPrevious() {
            onRewind()
        }

        override fun onSkipToNext() {
            onFastForward()
        }

        override fun onRewind() {
            skipBackward(currentSource())
        }

        override fun onFastForward() {
            skipForward(currentSource())
        }

        private fun skipBackward(sourceView: SourceView) {
            logEvent("skip backwards")
            enqueueCommand("skip backwards") { playbackManager.skipBackwardSuspend(sourceView = sourceView) }
        }

        private fun skipForward(sourceView: SourceView) {
            logEvent("skip forwards")
            enqueueCommand("skip forwards") { playbackManager.skipForwardSuspend(sourceView = sourceView) }
        }

        override fun onSetRating(rating: RatingCompat?) {
            super.onSetRating(rating)

            if (rating?.hasHeart() == true) {
                actions.starEpisode()
            } else {
                actions.unstarEpisode()
            }
        }

        override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
            mediaId ?: return
            val sourceView = currentSource()
            scope.launch {
                logEvent("play from media id")

                val autoMediaId = au.com.shiftyjelly.pocketcasts.repositories.playback.auto.AutoMediaId.fromMediaId(mediaId)
                val episodeId = autoMediaId.episodeId
                episodeManager.findEpisodeByUuid(episodeId)?.let { episode ->
                    enqueueCommand("play from media id") {
                        playbackManager.playNowSuspend(episode = episode, sourceView = sourceView)
                    }
                }
            }
        }

        override fun onCustomAction(action: String?, extras: Bundle?) {
            action ?: return

            // Skip custom actions were never given a source, so other controllers keep reporting UNKNOWN.
            val skipSource = currentSource(default = SourceView.UNKNOWN)
            when (action) {
                APP_ACTION_SKIP_BACK -> enqueueCommand("custom action: skip back") {
                    playbackManager.skipBackwardSuspend(sourceView = skipSource)
                }

                APP_ACTION_SKIP_FWD -> enqueueCommand("custom action: skip forward") {
                    playbackManager.skipForwardSuspend(sourceView = skipSource)
                }

                APP_ACTION_MARK_AS_PLAYED -> actions.markAsPlayed()

                APP_ACTION_STAR -> actions.starEpisode()

                APP_ACTION_UNSTAR -> actions.unstarEpisode()

                APP_ACTION_CHANGE_SPEED -> actions.changePlaybackSpeed()

                APP_ACTION_ARCHIVE -> actions.archive()

                APP_ACTION_PLAY_NEXT -> enqueueCommand("custom action: play next") {
                    playbackManager.playNextInQueue()
                }

                APP_ACTION_ADD_BOOKMARK -> onAddBookmark(fromMediaAction = true)
            }
        }

        override fun onSkipToQueueItem(id: Long) {
            val state = playbackManager.upNextQueue.changesObservable.blockingFirst()
            if (state is UpNextQueue.State.Loaded) {
                state.queue.find { it.adapterId == id }?.let { episode ->
                    logEvent("play from skip to queue item")
                    val sourceView = currentSource()
                    enqueueCommand("skip to queue item") {
                        playbackManager.playNowSuspend(episode = episode, sourceView = sourceView)
                    }
                }
            }
        }

        override fun onSeekTo(pos: Long) {
            logEvent("seek to $pos")
            val sourceView = currentSource()
            enqueueCommand("seek to $pos") {
                playbackManager.seekToTimeMsSuspend(pos.toInt())
                playbackManager.trackPlaybackSeek(pos.toInt(), sourceView)
            }
        }
    }

    fun playFromSearchExternal(query: String) {
        actions.performPlayFromSearch(query)
    }

    @DrawableRes
    private fun speedToDrawable(speed: Double): Int {
        return when (speed.roundedSpeed()) {
            in 0.0..<0.55 -> IR.drawable.auto_0_5
            in 0.55..<0.65 -> IR.drawable.auto_0_6
            in 0.65..<0.75 -> IR.drawable.auto_0_7
            in 0.75..<0.85 -> IR.drawable.auto_0_8
            in 0.85..<0.95 -> IR.drawable.auto_0_9
            in 0.95..<1.05 -> IR.drawable.auto_1
            in 1.05..<1.15 -> IR.drawable.auto_1_1
            in 1.15..<1.25 -> IR.drawable.auto_1_2
            in 1.25..<1.35 -> IR.drawable.auto_1_3
            in 1.35..<1.45 -> IR.drawable.auto_1_4
            in 1.45..<1.55 -> IR.drawable.auto_1_5
            in 1.55..<1.65 -> IR.drawable.auto_1_6
            in 1.65..<1.75 -> IR.drawable.auto_1_7
            in 1.75..<1.85 -> IR.drawable.auto_1_8
            in 1.85..<1.95 -> IR.drawable.auto_1_9
            in 1.95..<2.05 -> IR.drawable.auto_2
            in 2.05..<2.15 -> IR.drawable.auto_2_1
            in 2.15..<2.25 -> IR.drawable.auto_2_2
            in 2.25..<2.35 -> IR.drawable.auto_2_3
            in 2.35..<2.45 -> IR.drawable.auto_2_4
            in 2.45..<2.55 -> IR.drawable.auto_2_5
            in 2.55..<2.65 -> IR.drawable.auto_2_6
            in 2.65..<2.75 -> IR.drawable.auto_2_7
            in 2.75..<2.85 -> IR.drawable.auto_2_8
            in 2.85..<2.95 -> IR.drawable.auto_2_9
            in 2.95..<3.05 -> IR.drawable.auto_3
            in 3.05..<3.15 -> IR.drawable.auto_3_1
            in 3.15..<3.25 -> IR.drawable.auto_3_2
            in 3.25..<3.35 -> IR.drawable.auto_3_3
            in 3.35..<3.45 -> IR.drawable.auto_3_4
            in 3.45..<3.55 -> IR.drawable.auto_3_5
            in 3.55..<3.65 -> IR.drawable.auto_3_6
            in 3.65..<3.75 -> IR.drawable.auto_3_7
            in 3.75..<3.85 -> IR.drawable.auto_3_8
            in 3.85..<3.95 -> IR.drawable.auto_3_9
            in 3.95..<4.05 -> IR.drawable.auto_4
            in 4.05..<4.15 -> IR.drawable.auto_4_1
            in 4.15..<4.25 -> IR.drawable.auto_4_2
            in 4.25..<4.35 -> IR.drawable.auto_4_3
            in 4.35..<4.45 -> IR.drawable.auto_4_4
            in 4.45..<4.55 -> IR.drawable.auto_4_5
            in 4.55..<4.65 -> IR.drawable.auto_4_6
            in 4.65..<4.75 -> IR.drawable.auto_4_7
            in 4.75..<4.85 -> IR.drawable.auto_4_8
            in 4.85..<4.95 -> IR.drawable.auto_4_9
            in 4.95..<5.05 -> IR.drawable.auto_5
            else -> IR.drawable.auto_1
        }
    }

    private fun useCustomSkipButtons(): Boolean {
        return !MANUFACTURERS_TO_HIDE_CUSTOM_SKIP_BUTTONS.contains(Build.MANUFACTURER.lowercase()) &&
            !settings.nextPreviousTrackSkipButtons.value
    }
}

typealias QueuedCommand = Pair<String, suspend () -> Unit>

internal const val APP_ACTION_STAR = "star"
internal const val APP_ACTION_UNSTAR = "unstar"
internal const val APP_ACTION_SKIP_BACK = "jumpBack"
internal const val APP_ACTION_SKIP_FWD = "jumpFwd"
internal const val APP_ACTION_MARK_AS_PLAYED = "markAsPlayed"
internal const val APP_ACTION_CHANGE_SPEED = "changeSpeed"
internal const val APP_ACTION_ARCHIVE = "archive"
internal const val APP_ACTION_PLAY_NEXT = "playNext"
internal const val APP_ACTION_ADD_BOOKMARK = "addBookmark"

private val NOTHING_PLAYING: MediaMetadataCompat = MediaMetadataCompat.Builder()
    .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, "")
    .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, 0)
    .build()

private data class MediaUpdateData(
    val episode: BaseEpisode,
    val podcast: Podcast?,
    val state: PlaybackState,
    val showArtwork: Boolean,
    val useEpisodeArtwork: Boolean,
    val artworkData: ByteArray?,
    val artworkUri: android.net.Uri?,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MediaUpdateData) return false
        return episode == other.episode && podcast == other.podcast && state == other.state &&
            showArtwork == other.showArtwork && useEpisodeArtwork == other.useEpisodeArtwork &&
            artworkData.contentEquals(other.artworkData) && artworkUri == other.artworkUri
    }

    override fun hashCode(): Int {
        var result = episode.hashCode()
        result = 31 * result + (podcast?.hashCode() ?: 0)
        result = 31 * result + state.hashCode()
        result = 31 * result + showArtwork.hashCode()
        result = 31 * result + useEpisodeArtwork.hashCode()
        result = 31 * result + (artworkData?.contentHashCode() ?: 0)
        result = 31 * result + (artworkUri?.hashCode() ?: 0)
        return result
    }
}
