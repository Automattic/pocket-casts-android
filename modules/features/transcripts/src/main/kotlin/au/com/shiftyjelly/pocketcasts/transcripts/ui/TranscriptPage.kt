package au.com.shiftyjelly.pocketcasts.transcripts.ui

import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import au.com.shiftyjelly.pocketcasts.analytics.SourceView
import au.com.shiftyjelly.pocketcasts.compose.KeepScreenOnEffect
import au.com.shiftyjelly.pocketcasts.compose.loading.LoadingView
import au.com.shiftyjelly.pocketcasts.deeplink.ChangeBookmarkTitleDeepLink
import au.com.shiftyjelly.pocketcasts.models.to.Transcript
import au.com.shiftyjelly.pocketcasts.models.to.TranscriptEntry
import au.com.shiftyjelly.pocketcasts.repositories.fingerprint.FingerprintTimingManager
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackManager
import au.com.shiftyjelly.pocketcasts.transcripts.TranscriptMessage
import au.com.shiftyjelly.pocketcasts.transcripts.TranscriptState
import au.com.shiftyjelly.pocketcasts.transcripts.TranscriptViewModel
import au.com.shiftyjelly.pocketcasts.transcripts.UiState
import au.com.shiftyjelly.pocketcasts.utils.featureflag.Feature
import au.com.shiftyjelly.pocketcasts.utils.featureflag.FeatureFlag
import au.com.shiftyjelly.pocketcasts.utils.search.SearchCoordinates
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import au.com.shiftyjelly.pocketcasts.localization.R as LR

@Composable
fun TranscriptPage(
    uiState: UiState,
    onClickClose: () -> Unit,
    onClickReload: () -> Unit,
    onUpdateSearchTerm: (String) -> Unit,
    onClearSearchTerm: () -> Unit,
    onSelectPreviousSearch: () -> Unit,
    onSelectNextSearch: () -> Unit,
    onShowSearchBar: () -> Unit,
    onHideSearchBar: () -> Unit,
    onClickSubscribe: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TranscriptViewModel? = null,
    fingerprintTimingManager: FingerprintTimingManager? = null,
    playbackManager: PlaybackManager? = null,
    toolbarPadding: PaddingValues = PaddingValues(0.dp),
    transcriptPadding: PaddingValues = PaddingValues(0.dp),
    paywallPadding: PaddingValues = PaddingValues(0.dp),
    isBackHandlerEnabled: Boolean = true,
    toolbarTrailingContent: (@Composable (ToolbarColors) -> Unit)? = null,
    onHighlightText: (() -> Unit)? = null,
) {
    val theme = rememberTranscriptTheme()
    val listState = rememberLazyListState()

    val syncableEpisodeUuid = uiState.transcriptEpisodeUuid.takeIf { uiState.isTextTranscriptLoaded }
    DisposableEffect(fingerprintTimingManager, syncableEpisodeUuid) {
        if (syncableEpisodeUuid != null) {
            fingerprintTimingManager?.onTranscriptShown(syncableEpisodeUuid)
        }
        onDispose {
            if (syncableEpisodeUuid != null) {
                fingerprintTimingManager?.onTranscriptDismissed(syncableEpisodeUuid)
            }
        }
    }

    // Generated transcripts can light each word as it's spoken, from a timeline of estimated word times.
    val isWordHighlightEnabled = FeatureFlag.isEnabled(Feature.TRANSCRIPT_WORD_HIGHLIGHT)
    val loadedTranscript = (uiState.transcriptState as? TranscriptState.Loaded)?.transcript as? Transcript.Text
    val wordTimeline = remember(loadedTranscript, isWordHighlightEnabled) {
        if (isWordHighlightEnabled && loadedTranscript != null && loadedTranscript.isGenerated) {
            TranscriptWordTimeline.build(loadedTranscript.entries).takeIf { it.size > 0 }
        } else {
            null
        }
    }

    var highlightState by remember { mutableStateOf(HighlightState()) }
    var currentWordLine by remember { mutableStateOf<CurrentWordLine?>(null) }
    var hasInitiallyScrolled by remember { mutableStateOf(false) }
    var isAutoScrollSuppressed by remember { mutableStateOf(false) }
    var pendingSeek by remember { mutableStateOf<PendingTapSeek?>(null) }
    var forceScrollIndex by remember { mutableStateOf<Int?>(null) }
    val playbackState by remember(playbackManager) {
        playbackManager?.playbackStateFlow ?: flowOf(null)
    }.collectAsState(initial = null)
    val isPlaying = playbackState?.isPlaying == true
    val isSearching = uiState.searchState.isSearchOpen

    Box(modifier = modifier.background(theme.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            Toolbar(
                searchState = uiState.searchState,
                hideSearchBar = uiState.isPaywallVisible || !uiState.isTextTranscriptLoaded,
                onClickClose = onClickClose,
                onUpdateSearchTerm = onUpdateSearchTerm,
                onClearSearchTerm = onClearSearchTerm,
                onSelectPreviousSearch = onSelectPreviousSearch,
                onSelectNextSearch = onSelectNextSearch,
                onShowSearchBar = onShowSearchBar,
                onHideSearchBar = onHideSearchBar,
                colors = theme.toolbarColors,
                trailingContent = toolbarTrailingContent,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(toolbarPadding),
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                val tapScope = rememberCoroutineScope()
                val tapToSeekHandler: ((TranscriptEntry, Int) -> Unit)? =
                    if (FeatureFlag.isEnabled(Feature.SYNCED_TRANSCRIPTS) && uiState.isTapToSeekAvailable && viewModel != null) {
                        { entry, index ->
                            val applySeek = { seekTarget: Int ->
                                // Hold the tapped row lit until fingerprinting catches up to the seek.
                                highlightState = wordTimeline?.highlightAtEntryStart(index) ?: HighlightState(entryIndex = index)
                                pendingSeek = PendingTapSeek(positionMs = seekTarget, entryIndex = index)
                                if (!isPlaying) {
                                    forceScrollIndex = index
                                }
                            }
                            when (val result = viewModel.seekToTranscriptEntry(entry)) {
                                is TranscriptViewModel.TapSeekResult.Seeked -> applySeek(result.positionMs)

                                TranscriptViewModel.TapSeekResult.Resolving -> {
                                    // Light the row as immediate feedback while the bounded resolve runs.
                                    // The null-target hold keeps the frame loop from overwriting it.
                                    val previousHighlight = highlightState
                                    highlightState = wordTimeline?.highlightAtEntryStart(index) ?: HighlightState(entryIndex = index)
                                    pendingSeek = PendingTapSeek(positionMs = null, entryIndex = index)
                                    tapScope.launch {
                                        var seekTarget: Int? = null
                                        try {
                                            seekTarget = viewModel.resolveAndSeekToEntry(entry)
                                        } finally {
                                            // Also restores the highlight when a user seek cancels the resolve.
                                            val target = seekTarget
                                            if (target != null) {
                                                applySeek(target)
                                            } else {
                                                pendingSeek = pendingSeek?.takeUnless { it.positionMs == null && it.entryIndex == index }
                                                if (highlightState.entryIndex == index) {
                                                    highlightState = previousHighlight
                                                }
                                            }
                                        }
                                    }
                                }

                                TranscriptViewModel.TapSeekResult.Unavailable -> Unit
                            }
                        }
                    } else {
                        null
                    }

                val onBookmarkText: ((String) -> Unit)? =
                    if (viewModel != null && uiState.isBookmarkFromSelectionAvailable && FeatureFlag.isEnabled(Feature.SMART_BOOKMARKS)) {
                        viewModel::createBookmarkFromSelection
                    } else {
                        null
                    }

                TranscriptContent(
                    uiState = uiState,
                    listState = listState,
                    theme = theme,
                    onClickReload = onClickReload,
                    highlightState = highlightState,
                    onCurrentWordLine = { currentWordLine = it },
                    onEntryClick = tapToSeekHandler,
                    onHighlightText = onHighlightText,
                    onBookmarkText = onBookmarkText,
                    modifier = Modifier
                        .padding(top = 16.dp)
                        .padding(transcriptPadding),
                )

                if (uiState.isPaywallVisible) {
                    TranscriptsPaywall(
                        isFreeTrialAvailable = uiState.isFreeTrialAvailable,
                        onClickSubscribe = onClickSubscribe,
                        theme = theme,
                        contentPadding = paywallPadding,
                    )
                }
            }
        }

        if (
            FeatureFlag.isEnabled(Feature.SYNCED_TRANSCRIPTS) &&
            FeatureFlag.isEnabled(Feature.SYNCED_TRANSCRIPT_DEBUG) &&
            fingerprintTimingManager != null &&
            playbackManager != null
        ) {
            val debugBottomPadding = transcriptPadding.calculateBottomPadding() + 16.dp
            SyncDebugTimeline(
                fingerprintTimingManager = fingerprintTimingManager,
                playbackManager = playbackManager,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 16.dp, end = 16.dp, bottom = debugBottomPadding),
            )
        }
    }

    BackHandler(enabled = isSearching && isBackHandlerEnabled) {
        onHideSearchBar()
    }

    ScrollToItemEffect(
        searchCoordinates = uiState.searchState.matches.selectedCoordinate,
        listState = listState,
    )

    if (wordTimeline != null) {
        WordHighlightEffect(
            timeline = wordTimeline,
            isSyncedActive = uiState.isSyncedActive,
            fingerprintTimingManager = fingerprintTimingManager,
            playbackManager = playbackManager,
            pendingSeek = pendingSeek,
            onConsumePendingSeek = { pendingSeek = null },
            onHighlightChange = { highlightState = it },
        )
        WordFollowScrollEffect(
            entryIndex = highlightState.entryIndex,
            currentWordLine = currentWordLine,
            resetKey = wordTimeline,
            listState = listState,
            isSearching = isSearching,
            isPlaying = isPlaying,
            isAutoScrollSuppressed = isAutoScrollSuppressed,
            animate = hasInitiallyScrolled,
            onScroll = { hasInitiallyScrolled = true },
        )
    } else {
        HighlightEffect(
            uiState = uiState,
            fingerprintTimingManager = fingerprintTimingManager,
            playbackManager = playbackManager,
            pendingSeek = pendingSeek,
            onConsumePendingSeek = { pendingSeek = null },
            onHighlightChange = { highlightState = it },
        )
    }

    AutoScrollEffect(
        // The word highlight follows the reading line itself. Taps while paused still scroll here.
        highlightIndex = highlightState.entryIndex.takeIf { wordTimeline == null },
        listState = listState,
        isSearching = isSearching,
        isPlaying = isPlaying,
        isAutoScrollSuppressed = isAutoScrollSuppressed,
        animate = hasInitiallyScrolled,
        forceScrollIndex = forceScrollIndex,
        onConsumeForceScroll = { forceScrollIndex = null },
        onScroll = { hasInitiallyScrolled = true },
    )

    UserScrollDetectionEffect(
        listState = listState,
        onSuppressScroll = { isAutoScrollSuppressed = true },
        onResumeScroll = { manualScrollDurationMs ->
            isAutoScrollSuppressed = false
            if (uiState.isSyncedActive) {
                viewModel?.trackAutoScrollResumed(manualScrollDurationMs)
            }
        },
    )

    KeepScreenOnEffect(keepOn = uiState.isSyncedActive)

    TranscriptMessageEffect(viewModel = viewModel)
}

@Composable
private fun TranscriptMessageEffect(viewModel: TranscriptViewModel?) {
    if (viewModel == null) return
    val context = LocalContext.current
    val tapToSeekUnavailableMessage = stringResource(LR.string.transcript_tap_to_seek_streaming_unavailable)
    val bookmarkFailedMessage = stringResource(LR.string.bookmark_create_failed)
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            when (message) {
                TranscriptMessage.TapToSeekStreamingUnavailable -> {
                    Toast.makeText(context, tapToSeekUnavailableMessage, Toast.LENGTH_SHORT).show()
                }

                TranscriptMessage.BookmarkFailed -> {
                    Toast.makeText(context, bookmarkFailedMessage, Toast.LENGTH_SHORT).show()
                }

                is TranscriptMessage.OpenBookmarkEditor -> {
                    context.startActivity(
                        ChangeBookmarkTitleDeepLink(
                            message.bookmarkUuid,
                            isNewBookmark = message.isNewBookmark,
                            fromEpisode = message.fromEpisode,
                            sourceView = SourceView.TRANSCRIPT.key,
                        ).toIntent(context),
                    )
                }
            }
        }
    }
}

@Composable
private fun TranscriptContent(
    uiState: UiState,
    listState: LazyListState,
    theme: TranscriptTheme,
    onClickReload: () -> Unit,
    onHighlightText: (() -> Unit)?,
    modifier: Modifier = Modifier,
    highlightState: HighlightState = HighlightState(),
    onCurrentWordLine: ((CurrentWordLine) -> Unit)? = null,
    onEntryClick: ((TranscriptEntry, Int) -> Unit)? = null,
    onBookmarkText: ((String) -> Unit)? = null,
) {
    when (val transcriptState = uiState.transcriptState) {
        is TranscriptState.Loading -> {
            LoadingView(
                color = theme.primaryText,
                modifier = modifier,
            )
        }

        is TranscriptState.Loaded -> when (val transcript = transcriptState.transcript) {
            is Transcript.Text -> {
                TranscriptLines(
                    transcript = transcript,
                    isContentObscured = uiState.isPaywallVisible,
                    searchState = uiState.searchState,
                    highlightState = highlightState,
                    onCurrentWordLine = onCurrentWordLine,
                    onEntryClick = onEntryClick,
                    state = listState,
                    theme = theme,
                    onHighlightText = onHighlightText,
                    onBookmarkText = onBookmarkText,
                    modifier = modifier,
                )
            }

            is Transcript.Web -> {
                TranscriptWebView(
                    transcript = transcript,
                    theme = theme,
                    modifier = modifier,
                )
            }
        }

        is TranscriptState.Failure -> {
            TranscriptFailureContent(
                description = stringResource(LR.string.error_transcript_failed_to_load),
                colors = theme.failureColors,
                buttonLabel = stringResource(LR.string.try_again),
                onClickButton = onClickReload,
                modifier = modifier.fillMaxSize(),
            )
        }

        is TranscriptState.NoContent -> {
            TranscriptFailureContent(
                description = stringResource(LR.string.transcript_empty),
                colors = theme.failureColors,
                modifier = modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun ScrollToItemEffect(
    searchCoordinates: SearchCoordinates?,
    listState: LazyListState,
) {
    val scrollOffset = LocalDensity.current.run { 64.dp.roundToPx() }
    if (searchCoordinates != null) {
        LaunchedEffect(searchCoordinates) {
            listState.animateScrollToItem(searchCoordinates.line, -scrollOffset)
        }
    }
}

@Composable
private fun HighlightEffect(
    uiState: UiState,
    fingerprintTimingManager: FingerprintTimingManager?,
    playbackManager: PlaybackManager?,
    pendingSeek: PendingTapSeek?,
    onConsumePendingSeek: () -> Unit,
    onHighlightChange: (HighlightState) -> Unit,
) {
    if (fingerprintTimingManager == null || playbackManager == null) return

    val transcript = (uiState.transcriptState as? TranscriptState.Loaded)?.transcript as? Transcript.Text ?: return
    val isSyncedActive = uiState.isSyncedActive
    val latestOnHighlightChanged by rememberUpdatedState(onHighlightChange)
    val latestPendingSeek by rememberUpdatedState(pendingSeek)
    val latestOnConsumePendingSeek by rememberUpdatedState(onConsumePendingSeek)

    val playbackState by remember(playbackManager) {
        playbackManager.playbackStateFlow
    }.collectAsState(initial = null)
    val isPlaying = playbackState?.isPlaying == true

    val cueIndexHolder = remember(transcript.entries) { intArrayOf(0) }

    // A new transcript makes any held tap stale; branch flaps below must not drop it.
    LaunchedEffect(transcript.entries) {
        latestOnConsumePendingSeek()
    }

    if (isPlaying && isSyncedActive) {
        LaunchedEffect(transcript.entries) {
            cueIndexHolder[0] = 0
            var wasHighlighting = false
            var settledForSeek: Int? = null
            if (latestPendingSeek == null) {
                latestOnHighlightChanged(HighlightState())
            }
            val episode = playbackManager.getCurrentEpisode()
            while (true) {
                withFrameNanos { }
                val posMs = if (episode != null) {
                    playbackManager.getCurrentTimeMs(episode)
                } else {
                    playbackState?.positionMs ?: continue
                }
                val outcome = resolveHighlight(transcript.entries, posMs, fingerprintTimingManager, cueIndexHolder[0])

                val pending = latestPendingSeek
                if (pending != null) {
                    // Hold the tapped row until the target is known, the seek settles, and
                    // resolution reaches it.
                    val targetMs = pending.positionMs
                    if (targetMs != null && settledForSeek != targetMs &&
                        TranscriptCueHelper.isSeekSettled(posMs, targetMs)
                    ) {
                        settledForSeek = targetMs
                    }
                    val settled = targetMs != null && settledForSeek == targetMs
                    val reachedRow = TranscriptCueHelper.hasReachedTappedRow(outcome, pending.entryIndex)
                    if (settled && reachedRow) {
                        latestOnConsumePendingSeek()
                        settledForSeek = null
                    } else {
                        wasHighlighting = true
                        continue
                    }
                }

                when (outcome) {
                    is HighlightOutcome.Show -> {
                        cueIndexHolder[0] = outcome.entryIndex
                        latestOnHighlightChanged(HighlightState(entryIndex = outcome.entryIndex, wordIndex = outcome.wordIndex))
                        wasHighlighting = true
                    }

                    HighlightOutcome.Clear -> {
                        if (wasHighlighting) {
                            latestOnHighlightChanged(HighlightState())
                            wasHighlighting = false
                        }
                    }

                    HighlightOutcome.Keep -> Unit
                }
            }
        }
    } else if (isSyncedActive) {
        // Paused but synced: no frame loop, so recompute once per position change. A held tap
        // stays lit while the position sits at its target; seeking elsewhere releases it.
        LaunchedEffect(transcript.entries, playbackState?.positionMs) {
            val posMs = playbackState?.positionMs ?: return@LaunchedEffect
            val pending = latestPendingSeek
            if (pending != null) {
                if (!TranscriptCueHelper.isHeldTapStale(posMs, pending.positionMs)) {
                    return@LaunchedEffect
                }
                latestOnConsumePendingSeek()
            }
            when (val outcome = resolveHighlight(transcript.entries, posMs, fingerprintTimingManager, cueIndexHolder[0])) {
                is HighlightOutcome.Show -> {
                    cueIndexHolder[0] = outcome.entryIndex
                    latestOnHighlightChanged(HighlightState(entryIndex = outcome.entryIndex, wordIndex = outcome.wordIndex))
                }

                HighlightOutcome.Clear -> latestOnHighlightChanged(HighlightState())

                HighlightOutcome.Keep -> Unit
            }
        }
    } else {
        LaunchedEffect(Unit) { latestOnHighlightChanged(HighlightState()) }
    }
}

/**
 * Maps the current playback position to a highlight outcome. Returns [HighlightOutcome.Clear]
 * when playback is off matched content (ads / unmatched / outside the mapped range), otherwise
 * delegates the cue decision to [TranscriptCueHelper.resolveHighlight].
 */
private fun resolveHighlight(
    entries: List<TranscriptEntry>,
    posMs: Int,
    fingerprintTimingManager: FingerprintTimingManager,
    cachedIndex: Int,
): HighlightOutcome {
    val refTime = fingerprintTimingManager.matchedReferenceTime(forPlaybackTimeMs = posMs)
        ?: return HighlightOutcome.Clear
    // Round, not truncate: truncating lands before a cue boundary and resolves to the prior cue.
    val refTimeMs = (refTime * 1000).roundToLong()
    return TranscriptCueHelper.resolveHighlight(entries, refTimeMs, cachedIndex)
}

/**
 * Lights the transcript word by word. Every frame it reads the player position, turns it into
 * transcript time with [TranscriptWordClock] and looks the word up in [timeline]. The state only
 * changes when the word does.
 */
@Composable
private fun WordHighlightEffect(
    timeline: TranscriptWordTimeline,
    isSyncedActive: Boolean,
    fingerprintTimingManager: FingerprintTimingManager?,
    playbackManager: PlaybackManager?,
    pendingSeek: PendingTapSeek?,
    onConsumePendingSeek: () -> Unit,
    onHighlightChange: (HighlightState) -> Unit,
) {
    if (fingerprintTimingManager == null || playbackManager == null) return

    val latestOnHighlightChange by rememberUpdatedState(onHighlightChange)
    val latestPendingSeek by rememberUpdatedState(pendingSeek)
    val latestOnConsumePendingSeek by rememberUpdatedState(onConsumePendingSeek)

    val playbackState by remember(playbackManager) {
        playbackManager.playbackStateFlow
    }.collectAsState(initial = null)
    val isPlaying = playbackState?.isPlaying == true

    // Kept across pauses, so the offset it has measured isn't lost.
    val clock = remember(timeline) { TranscriptWordClock() }

    // A new transcript makes any held tap stale.
    LaunchedEffect(timeline) {
        latestOnConsumePendingSeek()
    }

    if (!isSyncedActive) {
        LaunchedEffect(Unit) { latestOnHighlightChange(HighlightState()) }
        return
    }

    if (isPlaying) {
        LaunchedEffect(timeline) {
            val episode = playbackManager.getCurrentEpisode()
            var shownWord: Int? = null
            var settledForSeek: Int? = null
            while (true) {
                withFrameNanos { }
                val posMs = if (episode != null) {
                    playbackManager.getCurrentTimeMs(episode)
                } else {
                    playbackState?.positionMs ?: continue
                }
                val word = clock.currentWord(timeline, fingerprintTimingManager, posMs)

                val pending = latestPendingSeek
                if (pending != null) {
                    // Keep the tapped entry lit until the seek has landed and the words reach it.
                    val targetMs = pending.positionMs
                    if (targetMs != null && settledForSeek != targetMs && TranscriptCueHelper.isSeekSettled(posMs, targetMs)) {
                        settledForSeek = targetMs
                    }
                    val isSettled = targetMs != null && settledForSeek == targetMs
                    val hasReachedEntry = word >= 0 && timeline.entryIndex(word) >= pending.entryIndex
                    if (isSettled && hasReachedEntry) {
                        latestOnConsumePendingSeek()
                        settledForSeek = null
                    } else {
                        shownWord = null
                        continue
                    }
                }

                if (word != shownWord) {
                    shownWord = word
                    latestOnHighlightChange(timeline.highlightFor(word))
                }
            }
        }
    } else {
        // Paused: no frame loop, so update once for each position change, such as a seek, taking
        // the mapping as it is.
        LaunchedEffect(timeline, playbackState?.positionMs) {
            val posMs = playbackState?.positionMs ?: return@LaunchedEffect
            val pending = latestPendingSeek
            if (pending != null) {
                if (!TranscriptCueHelper.isHeldTapStale(posMs, pending.positionMs)) {
                    return@LaunchedEffect
                }
                latestOnConsumePendingSeek()
            }
            // The state's position only refreshes once a second, so read the player, as the frame
            // loop does. Otherwise a pause would look like a seek back.
            val livePosMs = playbackManager.getCurrentEpisode()?.let { playbackManager.getCurrentTimeMs(it) } ?: posMs
            val word = clock.currentWord(timeline, fingerprintTimingManager, livePosMs, isOneOff = true)
            latestOnHighlightChange(timeline.highlightFor(word))
        }
    }
}

private fun TranscriptWordClock.currentWord(
    timeline: TranscriptWordTimeline,
    fingerprintTimingManager: FingerprintTimingManager,
    posMs: Int,
    isOneOff: Boolean = false,
): Int {
    val measuredMs = fingerprintTimingManager.matchedReferenceTime(forPlaybackTimeMs = posMs)?.let { (it * 1000).roundToLong() }
    val nowMs = SystemClock.uptimeMillis()
    val timeMs = if (isOneOff) {
        sync(nowMs = nowMs, positionMs = posMs.toLong(), measuredMs = measuredMs)
    } else {
        update(nowMs = nowMs, positionMs = posMs.toLong(), measuredMs = measuredMs)
    }
    return timeMs?.let(timeline::wordAt) ?: -1
}

private fun TranscriptWordTimeline.highlightFor(word: Int): HighlightState {
    if (word < 0) return HighlightState()
    return HighlightState(entryIndex = entryIndex(word), litCharCount = charEnd(word))
}

private fun TranscriptWordTimeline.highlightAtEntryStart(entryIndex: Int): HighlightState? {
    val word = firstWordOf(entryIndex).takeIf { it >= 0 } ?: return null
    return highlightFor(word)
}

/**
 * Keeps the entry being read with its top [ENTRY_TOP_ANCHOR] of the way down the list. An entry
 * too tall for that scrolls line by line, so the line being read never sits lower than
 * [READING_LINE_LIMIT] of the way down.
 */
@Composable
private fun WordFollowScrollEffect(
    entryIndex: Int?,
    currentWordLine: CurrentWordLine?,
    resetKey: Any,
    listState: LazyListState,
    isSearching: Boolean,
    isPlaying: Boolean,
    isAutoScrollSuppressed: Boolean,
    animate: Boolean,
    onScroll: () -> Unit,
) {
    val latestEntryIndex by rememberUpdatedState(entryIndex)
    val latestCurrentWordLine by rememberUpdatedState(currentWordLine)
    val latestAnimate by rememberUpdatedState(animate)
    val latestOnScroll by rememberUpdatedState(onScroll)
    if (!isPlaying || isSearching || isAutoScrollSuppressed) return

    // Starts again after a search or a manual scroll, to bring the reading line back into place.
    LaunchedEffect(listState, resetKey) {
        snapshotFlow {
            val index = latestEntryIndex ?: return@snapshotFlow null
            val viewportHeight = listState.layoutInfo.viewportSize.height
            if (viewportHeight <= 0) return@snapshotFlow null
            val entryTop = viewportHeight * ENTRY_TOP_ANCHOR
            val lineBottom = latestCurrentWordLine?.takeIf { it.entryIndex == index }?.bottomPx
            val top = if (lineBottom != null) minOf(entryTop, viewportHeight * READING_LINE_LIMIT - lineBottom) else entryTop
            // The first item of the list is a header, so an entry's item is one further down.
            ScrollTarget(itemIndex = index + 1, offsetPx = -top.roundToInt())
        }.filterNotNull()
            .distinctUntilChanged { old, new -> old.itemIndex == new.itemIndex && abs(old.offsetPx - new.offsetPx) <= 1 }
            .collectLatest { target ->
                if (target.itemIndex >= listState.layoutInfo.totalItemsCount) return@collectLatest
                val visibleItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target.itemIndex }
                when {
                    !latestAnimate -> {
                        listState.scrollToItem(target.itemIndex, target.offsetPx)
                    }

                    visibleItem != null -> {
                        // Ease in and out over a fixed time, rather than the default scroll
                        // animation, which starts fast and stops sharply.
                        listState.animateScrollBy(
                            value = (visibleItem.offset + target.offsetPx).toFloat(),
                            animationSpec = tween(durationMillis = FOLLOW_SCROLL_DURATION_MS, easing = FollowScrollEasing),
                        )
                    }

                    else -> {
                        listState.animateScrollToItem(target.itemIndex, target.offsetPx)
                    }
                }
                latestOnScroll()
            }
    }
}

private data class ScrollTarget(
    val itemIndex: Int,
    val offsetPx: Int,
)

// Where the top of the entry being read sits, as a fraction of the list's height.
private const val ENTRY_TOP_ANCHOR = 0.15f

// A follow scroll eases in and out over about a third of a second.
private const val FOLLOW_SCROLL_DURATION_MS = 350
private val FollowScrollEasing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

// The lowest the line being read may sit in a tall entry, as a fraction of the list's height.
private const val READING_LINE_LIMIT = 0.65f

@Composable
private fun AutoScrollEffect(
    highlightIndex: Int?,
    listState: LazyListState,
    isSearching: Boolean,
    isPlaying: Boolean,
    isAutoScrollSuppressed: Boolean,
    animate: Boolean,
    forceScrollIndex: Int?,
    onConsumeForceScroll: () -> Unit,
    onScroll: () -> Unit,
) {
    val latestOnScroll by rememberUpdatedState(onScroll)
    val latestOnConsumeForceScroll by rememberUpdatedState(onConsumeForceScroll)
    if (highlightIndex != null && isPlaying && !isSearching && !isAutoScrollSuppressed) {
        LaunchedEffect(highlightIndex) {
            if (highlightIndex >= listState.layoutInfo.totalItemsCount) return@LaunchedEffect
            val viewportHeight = listState.layoutInfo.viewportSize.height
            val scrollOffset = (viewportHeight * 0.3f).roundToInt()
            if (animate) {
                listState.animateScrollToItem(highlightIndex, -scrollOffset)
            } else {
                listState.scrollToItem(highlightIndex, -scrollOffset)
            }
            latestOnScroll()
        }
    }

    if (forceScrollIndex != null && !isSearching) {
        LaunchedEffect(forceScrollIndex) {
            if (forceScrollIndex < listState.layoutInfo.totalItemsCount) {
                val viewportHeight = listState.layoutInfo.viewportSize.height
                val scrollOffset = (viewportHeight * 0.3f).roundToInt()
                listState.animateScrollToItem(forceScrollIndex, -scrollOffset)
            }
            latestOnConsumeForceScroll()
        }
    }
}

@Composable
private fun UserScrollDetectionEffect(
    listState: LazyListState,
    onSuppressScroll: () -> Unit,
    onResumeScroll: (manualScrollDurationMs: Long?) -> Unit,
) {
    val latestOnSuppressScroll by rememberUpdatedState(onSuppressScroll)
    val latestOnResumeScroll by rememberUpdatedState(onResumeScroll)
    LaunchedEffect(listState) {
        var resumeJob: Job? = null
        var dragStartMs: Long? = null
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> {
                    resumeJob?.cancel()
                    dragStartMs = SystemClock.elapsedRealtime()
                    latestOnSuppressScroll()
                }

                is DragInteraction.Stop, is DragInteraction.Cancel -> {
                    val manualScrollDurationMs = dragStartMs?.let { SystemClock.elapsedRealtime() - it }
                    dragStartMs = null
                    resumeJob?.cancel()
                    resumeJob = launch {
                        delay(AUTO_SCROLL_BACK_DELAY_MS.milliseconds)
                        latestOnResumeScroll(manualScrollDurationMs)
                    }
                }
            }
        }
    }
}

internal data class HighlightState(
    val entryIndex: Int? = null,
    val wordIndex: Int? = null,
    // With the word highlight, the entry is lit from its start up to this character.
    val litCharCount: Int? = null,
)

internal data class PendingTapSeek(
    // Null while the bounded resolve is still computing the target position.
    val positionMs: Int?,
    val entryIndex: Int,
)

private const val AUTO_SCROLL_BACK_DELAY_MS = 5000L
