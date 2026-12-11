package au.com.shiftyjelly.pocketcasts.transcripts.ui

import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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

    // With word highlight on, split each cue's time between its words so the fill can follow speech.
    val isWordFillEnabled = FeatureFlag.isEnabled(Feature.TRANSCRIPT_WORD_HIGHLIGHT)
    val loadedTextTranscript = (uiState.transcriptState as? TranscriptState.Loaded)?.transcript as? Transcript.Text
    val textTranscript = remember(loadedTextTranscript, isWordFillEnabled) {
        if (isWordFillEnabled && loadedTextTranscript != null) {
            loadedTextTranscript.copy(entries = TranscriptWordInterpolator.interpolate(loadedTextTranscript.entries))
        } else {
            loadedTextTranscript
        }
    }

    var highlightState by remember { mutableStateOf(HighlightState()) }
    var currentWordLine by remember { mutableStateOf<CurrentWordLine?>(null) }
    // Until when an automatic follow scroll counts as running, in uptime milliseconds.
    val followScrollUntilMs = remember { longArrayOf(0L) }
    val isFollowScrolling = remember(listState) {
        { listState.isScrollInProgress || SystemClock.uptimeMillis() < followScrollUntilMs[0] }
    }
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
                                highlightState = HighlightState(entryIndex = index)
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
                                    highlightState = HighlightState(entryIndex = index)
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
                    textTranscript = textTranscript,
                    fillPlayedWords = isWordFillEnabled,
                    onCurrentWordLineBottom = { currentWordLine = it },
                    isFollowScrolling = isFollowScrolling,
                    listState = listState,
                    theme = theme,
                    onClickReload = onClickReload,
                    highlightState = highlightState,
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

    HighlightEffect(
        uiState = uiState,
        transcript = textTranscript,
        fingerprintTimingManager = fingerprintTimingManager,
        playbackManager = playbackManager,
        pendingSeek = pendingSeek,
        onConsumePendingSeek = { pendingSeek = null },
        onHighlightChange = { highlightState = it },
    )

    if (isWordFillEnabled) {
        WordFillScrollEffect(
            highlightIndex = highlightState.entryIndex,
            currentWordLine = currentWordLine,
            resetKey = textTranscript?.entries,
            listState = listState,
            isSearching = isSearching,
            isPlaying = isPlaying,
            isAutoScrollSuppressed = isAutoScrollSuppressed,
            animate = hasInitiallyScrolled,
            onScroll = { hasInitiallyScrolled = true },
            onScrollStart = { followScrollUntilMs[0] = SystemClock.uptimeMillis() + FOLLOW_SCROLL_DURATION_MS },
        )
    }
    AutoScrollEffect(
        highlightIndex = highlightState.entryIndex.takeUnless { isWordFillEnabled },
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
    textTranscript: Transcript.Text?,
    fillPlayedWords: Boolean,
    onCurrentWordLineBottom: (CurrentWordLine) -> Unit,
    isFollowScrolling: () -> Boolean,
    listState: LazyListState,
    theme: TranscriptTheme,
    onClickReload: () -> Unit,
    onHighlightText: (() -> Unit)?,
    modifier: Modifier = Modifier,
    highlightState: HighlightState = HighlightState(),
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
                    transcript = textTranscript ?: transcript,
                    fillPlayedWords = fillPlayedWords,
                    onCurrentWordLineBottom = onCurrentWordLineBottom,
                    isFollowScrolling = isFollowScrolling,
                    isContentObscured = uiState.isPaywallVisible,
                    searchState = uiState.searchState,
                    highlightState = highlightState,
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
    transcript: Transcript.Text?,
    fingerprintTimingManager: FingerprintTimingManager?,
    playbackManager: PlaybackManager?,
    pendingSeek: PendingTapSeek?,
    onConsumePendingSeek: () -> Unit,
    onHighlightChange: (HighlightState) -> Unit,
) {
    if (fingerprintTimingManager == null || playbackManager == null) return

    if (transcript == null) return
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
            // The word fill steps word by word, so hold the reference time steady against the small
            // backward steps the fingerprint mapping makes as it refines, which would light a word,
            // unlight it and light it again.
            val forwardOnlyTime = if (FeatureFlag.isEnabled(Feature.TRANSCRIPT_WORD_HIGHLIGHT)) ForwardOnlyTime() else null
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
                val outcome = resolveHighlight(transcript.entries, posMs, fingerprintTimingManager, cueIndexHolder[0], forwardOnlyTime)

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
    forwardOnlyTime: ForwardOnlyTime? = null,
): HighlightOutcome {
    val refTime = fingerprintTimingManager.matchedReferenceTime(forPlaybackTimeMs = posMs)
        ?: return HighlightOutcome.Clear
    // Round, not truncate: truncating lands before a cue boundary and resolves to the prior cue.
    val rawRefTimeMs = (refTime * 1000).roundToLong()
    val refTimeMs = forwardOnlyTime?.next(rawRefTimeMs) ?: rawRefTimeMs
    return TranscriptCueHelper.resolveHighlight(entries, refTimeMs, cachedIndex)
}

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

/**
 * Keeps the paragraph being read pinned with its top [PARAGRAPH_TOP_ANCHOR] of the way down the
 * view, and only scrolls when the fill moves into the next paragraph. A paragraph taller than the
 * screen scrolls line by line instead, so the line being read never goes below
 * [READING_LINE_LIMIT] of the view.
 */
@Composable
private fun WordFillScrollEffect(
    highlightIndex: Int?,
    currentWordLine: CurrentWordLine?,
    resetKey: Any?,
    listState: LazyListState,
    isSearching: Boolean,
    isPlaying: Boolean,
    isAutoScrollSuppressed: Boolean,
    animate: Boolean,
    onScroll: () -> Unit,
    onScrollStart: () -> Unit,
) {
    val latestHighlightIndex by rememberUpdatedState(highlightIndex)
    val latestCurrentWordLine by rememberUpdatedState(currentWordLine)
    val latestAnimate by rememberUpdatedState(animate)
    val latestOnScroll by rememberUpdatedState(onScroll)
    val latestOnScrollStart by rememberUpdatedState(onScrollStart)
    if (!isPlaying || isSearching || isAutoScrollSuppressed) return

    val fontScale = LocalDensity.current.fontScale
    // Restarted on a wholesale change, such as a new transcript, a search, a text size change or
    // the end of a manual scroll, so the paragraph is pinned again from wherever the list is.
    LaunchedEffect(listState, resetKey, fontScale) {
        snapshotFlow {
            val entryIndex = latestHighlightIndex ?: return@snapshotFlow null
            val viewportHeight = listState.layoutInfo.viewportSize.height
            if (viewportHeight <= 0) return@snapshotFlow null
            val paragraphTop = viewportHeight * PARAGRAPH_TOP_ANCHOR
            val lineBottomPx = latestCurrentWordLine?.takeIf { it.entryIndex == entryIndex }?.bottomPx
            val itemTop = if (lineBottomPx != null) {
                minOf(paragraphTop, viewportHeight * READING_LINE_LIMIT - lineBottomPx)
            } else {
                paragraphTop
            }
            // The list starts with a header item, so entries sit one item further down.
            ScrollTarget(itemIndex = entryIndex + 1, offsetPx = -itemTop.roundToInt())
        }.filterNotNull()
            .distinctUntilChanged { old, new -> old.itemIndex == new.itemIndex && abs(old.offsetPx - new.offsetPx) <= 1 }
            // Only a new target interrupts a running scroll, so the list always gets where it's going.
            .collectLatest { target ->
                if (target.itemIndex >= listState.layoutInfo.totalItemsCount) return@collectLatest
                latestOnScrollStart()
                if (latestAnimate) {
                    listState.animateScrollToItem(target.itemIndex, target.offsetPx)
                } else {
                    listState.scrollToItem(target.itemIndex, target.offsetPx)
                }
                latestOnScroll()
            }
    }
}

private data class ScrollTarget(
    val itemIndex: Int,
    val offsetPx: Int,
)

// How long an automatic follow scroll counts as running after it starts, so the fill doesn't fade
// while the list slides. Matches iOS.
private const val FOLLOW_SCROLL_DURATION_MS = 350L

// Where the top of the paragraph being read sits, as a fraction of the view height.
private const val PARAGRAPH_TOP_ANCHOR = 0.15f

// How far down the view the line being read may go before a long paragraph scrolls to follow it,
// clear of the fade at the bottom.
private const val READING_LINE_LIMIT = 0.65f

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
)

internal data class PendingTapSeek(
    // Null while the bounded resolve is still computing the target position.
    val positionMs: Int?,
    val entryIndex: Int,
)

private const val AUTO_SCROLL_BACK_DELAY_MS = 5000L
