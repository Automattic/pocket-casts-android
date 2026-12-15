package au.com.shiftyjelly.pocketcasts.transcripts

import android.content.Context
import app.cash.turbine.test
import au.com.shiftyjelly.pocketcasts.analytics.AnalyticsTracker
import au.com.shiftyjelly.pocketcasts.analytics.experiments.Experiment
import au.com.shiftyjelly.pocketcasts.analytics.experiments.ExperimentProvider
import au.com.shiftyjelly.pocketcasts.analytics.experiments.Variation
import au.com.shiftyjelly.pocketcasts.analytics.testing.TestEventSink
import au.com.shiftyjelly.pocketcasts.models.entity.Bookmark
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.models.to.Transcript
import au.com.shiftyjelly.pocketcasts.models.to.TranscriptEntry
import au.com.shiftyjelly.pocketcasts.models.to.TranscriptType
import au.com.shiftyjelly.pocketcasts.models.type.EpisodeDownloadStatus
import au.com.shiftyjelly.pocketcasts.models.type.SignInState
import au.com.shiftyjelly.pocketcasts.models.type.Subscription
import au.com.shiftyjelly.pocketcasts.payment.PaymentClient
import au.com.shiftyjelly.pocketcasts.payment.PaymentDataSource
import au.com.shiftyjelly.pocketcasts.payment.PaymentResultCode
import au.com.shiftyjelly.pocketcasts.repositories.bookmark.BookmarkManager
import au.com.shiftyjelly.pocketcasts.repositories.chat.ChatManager
import au.com.shiftyjelly.pocketcasts.repositories.fingerprint.ChapterSeekResult
import au.com.shiftyjelly.pocketcasts.repositories.fingerprint.FingerprintTimingManager
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackManager
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackState
import au.com.shiftyjelly.pocketcasts.repositories.podcast.EpisodeManager
import au.com.shiftyjelly.pocketcasts.repositories.transcript.GeneratedChaptersResult
import au.com.shiftyjelly.pocketcasts.repositories.transcript.TranscriptManager
import au.com.shiftyjelly.pocketcasts.sharedtest.InMemoryFeatureFlagRule
import au.com.shiftyjelly.pocketcasts.sharedtest.MainCoroutineRule
import au.com.shiftyjelly.pocketcasts.sharing.SharingRequest
import au.com.shiftyjelly.pocketcasts.sharing.SharingResponse
import au.com.shiftyjelly.pocketcasts.utils.featureflag.Feature
import au.com.shiftyjelly.pocketcasts.utils.featureflag.FeatureFlag
import au.com.shiftyjelly.pocketcasts.utils.search.SearchCoordinates
import au.com.shiftyjelly.pocketcasts.utils.search.SearchMatches
import com.automattic.eventhorizon.EventHorizon
import com.automattic.eventhorizon.GeneratedChaptersDownloadTriggerType
import com.automattic.eventhorizon.SyncedTranscriptsAutoScrollResumedEvent
import com.automattic.eventhorizon.SyncedTranscriptsSeekFailedEvent
import com.automattic.eventhorizon.SyncedTranscriptsSeekUsedEvent
import com.automattic.eventhorizon.TranscriptShownEvent
import com.automattic.eventhorizon.TranscriptSourceType
import java.util.Date
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.rx2.asFlowable
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doSuspendableAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import timber.log.Timber

@OptIn(ExperimentalCoroutinesApi::class)
class TranscriptViewModelTest {
    @get:Rule
    val coroutineRule = MainCoroutineRule()

    @get:Rule
    val featureFlagRule = InMemoryFeatureFlagRule()

    private val transcriptManager = TestTranscriptManager()
    private val signInStateFlow = MutableStateFlow<SignInState>(SignInState.SignedOut)
    private val playbackStateFlow = MutableStateFlow(PlaybackState(episodeUuid = ""))
    private val syncedStateFlow = MutableStateFlow<FingerprintTimingManager.State>(FingerprintTimingManager.State.Idle)
    private val eventSink = TestEventSink()
    private val fingerprintTimingManager = mock<FingerprintTimingManager> {
        on { state } doReturn FingerprintTimingManager.State.Idle
        on { stateFlow } doReturn syncedStateFlow
    }
    private val userSeeksFlow = MutableSharedFlow<Unit>()
    private val playbackManager = mock<PlaybackManager> {
        on { playbackStateFlow } doReturn playbackStateFlow
        on { userSeeks } doReturn userSeeksFlow
    }
    private val episodeManager = mock<EpisodeManager>()
    private val bookmarkManager = mock<BookmarkManager>()
    private val chatManager = mock<ChatManager>()
    private val experimentProvider = mock<ExperimentProvider>()
    private val context = mock<Context> {
        on { getString(any()) } doReturn "Bookmark"
    }

    lateinit var viewModel: TranscriptViewModel

    @Before
    fun setUp() {
        viewModel = createViewModel()
    }

    private fun createViewModel(
        source: TranscriptViewModel.Source = TranscriptViewModel.Source.Player,
        paymentClient: PaymentClient = PaymentClient.test(),
    ) = TranscriptViewModel(
        context = context,
        transcriptManager = transcriptManager,
        episodeManager = episodeManager,
        userManager = mock {
            on { getSignInState() } doReturn signInStateFlow.asFlowable()
        },
        paymentClient = paymentClient,
        experimentProvider = experimentProvider,
        eventHorizon = EventHorizon(eventSink),
        source = source,
        sharingClient = object : TranscriptSharingClient {
            override suspend fun shareTranscript(request: SharingRequest): SharingResponse {
                Timber.i("Sharing transcript with request: $request")
                return SharingResponse(isSuccessful = true, feedbackMessage = null, error = null)
            }
        },
        bookmarkManager = bookmarkManager,
        chatManager = chatManager,
        fingerprintTimingManager = fingerprintTimingManager,
        playbackManager = playbackManager,
    )

    @Test
    fun `create bookmark from a transcript selection`() = runTest {
        val selected = "The AI revolution is underhyped."
        transcriptManager.avaiableTranscript = Transcript.Text(
            entries = listOf(TranscriptEntry.Text(selected, startTimeMs = 10_000)),
            type = TranscriptType.Vtt,
            url = "https://example.com/transcript.vtt",
            isGenerated = true,
            episodeUuid = "episode-id",
            podcastUuid = "podcast-id",
        )
        whenever(episodeManager.findByUuid("episode-id"))
            .thenReturn(PodcastEpisode(uuid = "episode-id", podcastUuid = "podcast-id", publishedDate = Date()))
        whenever(fingerprintTimingManager.playbackTimeMs(any())).thenReturn(12_000)
        whenever(
            bookmarkManager.add(any(), any(), any(), any(), any(), anyOrNull(), anyOrNull(), anyOrNull()),
        ).thenReturn(Bookmark(uuid = "bookmark-id"))

        viewModel.loadTranscript("episode-id")
        runCurrent()

        viewModel.messages.test {
            viewModel.createBookmarkFromSelection(selected)
            assertEquals(TranscriptMessage.OpenBookmarkEditor("bookmark-id", isNewBookmark = true, fromEpisode = false), awaitItem())
        }

        // Generated transcript: reference time (10s) is mapped to the 12s playback time and kept.
        verify(bookmarkManager).add(
            episode = any(),
            timeSecs = eq(12),
            title = any(),
            creationSource = any(),
            addedAt = any(),
            passage = eq(selected),
            passageLocation = eq(0),
            referenceTime = eq(10),
        )
    }

    @Test
    fun `flag the editor as existing when a bookmark already sits at that time`() = runTest {
        val selected = "The AI revolution is underhyped."
        transcriptManager.avaiableTranscript = Transcript.Text(
            entries = listOf(TranscriptEntry.Text(selected, startTimeMs = 10_000)),
            type = TranscriptType.Vtt,
            url = "https://example.com/transcript.vtt",
            isGenerated = true,
            episodeUuid = "episode-id",
            podcastUuid = "podcast-id",
        )
        whenever(episodeManager.findByUuid("episode-id"))
            .thenReturn(PodcastEpisode(uuid = "episode-id", podcastUuid = "podcast-id", publishedDate = Date()))
        whenever(fingerprintTimingManager.playbackTimeMs(any())).thenReturn(12_000)
        whenever(bookmarkManager.findByEpisodeTime(any(), eq(12))).thenReturn(Bookmark(uuid = "bookmark-id"))
        whenever(
            bookmarkManager.add(any(), any(), any(), any(), any(), anyOrNull(), anyOrNull(), anyOrNull()),
        ).thenReturn(Bookmark(uuid = "bookmark-id"))

        viewModel.loadTranscript("episode-id")
        runCurrent()

        viewModel.messages.test {
            viewModel.createBookmarkFromSelection(selected)
            assertEquals(TranscriptMessage.OpenBookmarkEditor("bookmark-id", isNewBookmark = false, fromEpisode = false), awaitItem())
        }
    }

    @Test
    fun `flag the bookmark as created from the episode when the transcript is shown there`() = runTest {
        viewModel = createViewModel(TranscriptViewModel.Source.Episode)
        val selected = "The AI revolution is underhyped."
        transcriptManager.avaiableTranscript = Transcript.Text(
            entries = listOf(TranscriptEntry.Text(selected, startTimeMs = 10_000)),
            type = TranscriptType.Vtt,
            url = "https://example.com/transcript.vtt",
            isGenerated = true,
            episodeUuid = "episode-id",
            podcastUuid = "podcast-id",
        )
        whenever(episodeManager.findByUuid("episode-id"))
            .thenReturn(PodcastEpisode(uuid = "episode-id", podcastUuid = "podcast-id", publishedDate = Date()))
        whenever(fingerprintTimingManager.playbackTimeMs(any())).thenReturn(12_000)
        whenever(
            bookmarkManager.add(any(), any(), any(), any(), any(), anyOrNull(), anyOrNull(), anyOrNull()),
        ).thenReturn(Bookmark(uuid = "bookmark-id"))

        viewModel.loadTranscript("episode-id")
        runCurrent()

        viewModel.messages.test {
            viewModel.createBookmarkFromSelection(selected)
            assertEquals(TranscriptMessage.OpenBookmarkEditor("bookmark-id", isNewBookmark = true, fromEpisode = true), awaitItem())
        }
    }

    @Test
    fun `emit bookmark failed when the selection cannot be located`() = runTest {
        transcriptManager.avaiableTranscript = Transcript.Text(
            entries = listOf(TranscriptEntry.Text("The AI revolution is underhyped.", startTimeMs = 10_000)),
            type = TranscriptType.Vtt,
            url = "https://example.com/transcript.vtt",
            isGenerated = true,
            episodeUuid = "episode-id",
            podcastUuid = "podcast-id",
        )

        viewModel.loadTranscript("episode-id")
        runCurrent()

        viewModel.messages.test {
            viewModel.createBookmarkFromSelection("text that is not in the transcript")
            assertEquals(TranscriptMessage.BookmarkFailed, awaitItem())
        }

        verify(bookmarkManager, never()).add(any(), any(), any(), any(), any(), anyOrNull(), anyOrNull(), anyOrNull())
    }

    @Test
    fun `bookmark from selection is unavailable for an author transcript`() = runTest {
        setUpTapToSeek()
        transcriptManager.avaiableTranscript = Transcript.TextPreview
        syncedStateFlow.value = FingerprintTimingManager.State.Active(coverage = 1)

        viewModel.uiState.test {
            viewModel.loadTranscript("episode-uuid")
            var state = awaitItem()
            while (!state.isSyncedActive) {
                state = awaitItem()
            }
            assertFalse(state.isBookmarkFromSelectionAvailable)
        }
    }

    @Test
    fun `bookmark from selection becomes available when playback starts after the transcript is loaded`() = runTest {
        transcriptManager.avaiableTranscript = Transcript.TextPreview.copy(isGenerated = true)
        signInStateFlow.value = SignInState.SignedIn("email", Subscription.PlusPreview)

        viewModel.uiState.test {
            viewModel.loadTranscript("episode-uuid")
            runCurrent()

            whenever(playbackManager.getCurrentEpisode()).thenReturn(PodcastEpisode(uuid = "episode-uuid", publishedDate = Date()))
            playbackStateFlow.value = PlaybackState(episodeUuid = "episode-uuid", positionMs = 10_000)
            syncedStateFlow.value = FingerprintTimingManager.State.Active(coverage = 1)

            var state = awaitItem()
            while (!state.isBookmarkFromSelectionAvailable) {
                state = awaitItem()
            }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `start with empty state`() = runTest {
        viewModel.uiState.test {
            val state = awaitItem()

            // Free trial is available by default in the test PaymentClient
            assertEquals(UiState.Empty.copy(paywallOffer = PaywallOffer.FreeTrial), state)
        }
    }

    @Test
    fun `paywall offer is intro offer when intro offer is enabled`() = runTest {
        FeatureFlag.setEnabled(Feature.INTRO_PLUS_OFFER_ENABLED, true)
        viewModel = createViewModel()

        viewModel.uiState.test {
            assertEquals(PaywallOffer.IntroOffer(discountPercent = 50), awaitItem().paywallOffer)
        }
    }

    @Test
    fun `paywall offer is none when intro offer is enabled for installment users`() = runTest {
        FeatureFlag.setEnabled(Feature.INTRO_PLUS_OFFER_ENABLED, true)
        FeatureFlag.setEnabled(Feature.NEW_INSTALLMENT_PLAN, true)
        whenever(experimentProvider.getVariation(Experiment.YearlyInstallments)).thenReturn(Variation.Treatment())
        viewModel = createViewModel()

        viewModel.uiState.test {
            assertEquals(PaywallOffer.None, awaitItem().paywallOffer)
        }
    }

    @Test
    fun `paywall offer is free trial for installment users`() = runTest {
        FeatureFlag.setEnabled(Feature.NEW_INSTALLMENT_PLAN, true)
        whenever(experimentProvider.getVariation(Experiment.YearlyInstallments)).thenReturn(Variation.Treatment())
        viewModel = createViewModel()

        viewModel.uiState.test {
            assertEquals(PaywallOffer.FreeTrial, awaitItem().paywallOffer)
        }
    }

    @Test
    fun `paywall offer is none when plans fail to load`() = runTest {
        val dataSource = PaymentDataSource.fake().apply {
            loadedProductsResultCode = PaymentResultCode.Unknown(0)
        }
        viewModel = createViewModel(paymentClient = PaymentClient.test(dataSource))

        viewModel.uiState.test {
            assertEquals(PaywallOffer.None, awaitItem().paywallOffer)
        }
    }

    @Test
    fun `paywall offer is none when trial is unavailable`() = runTest {
        val dataSource = PaymentDataSource.fake().apply {
            loadedProducts = loadedProducts.map { product ->
                product.copy(pricingPlans = product.pricingPlans.copy(offerPlans = emptyList()))
            }
        }
        viewModel = createViewModel(paymentClient = PaymentClient.test(dataSource))

        viewModel.uiState.test {
            assertEquals(PaywallOffer.None, awaitItem().paywallOffer)
        }
    }

    @Test
    fun `update plus user status`() = runTest {
        viewModel.uiState.test {
            skipItems(1)

            signInStateFlow.emit(SignInState.SignedIn("email", Subscription.PlusPreview))
            assertTrue(awaitItem().isPlusUser)

            signInStateFlow.emit(SignInState.SignedIn("email", subscription = null))
            assertFalse(awaitItem().isPlusUser)

            signInStateFlow.emit(SignInState.SignedIn("email", Subscription.PatronPreview))
            assertTrue(awaitItem().isPlusUser)

            signInStateFlow.emit(SignInState.SignedOut)
            assertFalse(awaitItem().isPlusUser)
        }
    }

    @Test
    fun `load transcript`() = runTest {
        viewModel.uiState.test {
            skipItems(1)

            viewModel.loadTranscript("episode-uuid")
            assertEquals(TranscriptState.Loaded(transcriptManager.avaiableTranscript), awaitItem().transcriptState)
        }
    }

    @Test
    fun `track transcript shown on an episode with a chat`() = runTest {
        FeatureFlag.setEnabled(Feature.EPISODE_CHAT, true)
        whenever(chatManager.hasChatWithMessages("episode-uuid")).thenReturn(true)

        viewModel.loadTranscript("episode-uuid")
        runCurrent()

        assertEquals(true, (eventSink.pollEvent() as TranscriptShownEvent).hasEpisodeChat)
    }

    @Test
    fun `track transcript shown on an episode without a chat`() = runTest {
        FeatureFlag.setEnabled(Feature.EPISODE_CHAT, true)
        whenever(chatManager.hasChatWithMessages("episode-uuid")).thenReturn(false)

        viewModel.loadTranscript("episode-uuid")
        runCurrent()

        assertEquals(false, (eventSink.pollEvent() as TranscriptShownEvent).hasEpisodeChat)
    }

    @Test
    fun `omit the episode chat from transcript shown when the lookup fails`() = runTest {
        FeatureFlag.setEnabled(Feature.EPISODE_CHAT, true)
        whenever(chatManager.hasChatWithMessages("episode-uuid")).thenThrow(IllegalStateException())

        viewModel.loadTranscript("episode-uuid")
        runCurrent()

        assertNull((eventSink.pollEvent() as TranscriptShownEvent).hasEpisodeChat)
    }

    @Test
    fun `omit the episode chat from transcript shown when episode chat is disabled`() = runTest {
        FeatureFlag.setEnabled(Feature.EPISODE_CHAT, false)
        whenever(chatManager.hasChatWithMessages("episode-uuid")).thenReturn(true)

        viewModel.loadTranscript("episode-uuid")
        runCurrent()

        assertNull((eventSink.pollEvent() as TranscriptShownEvent).hasEpisodeChat)
        verify(chatManager, never()).hasChatWithMessages(any())
    }

    @Test
    fun `load transcript with no content`() = runTest {
        viewModel.uiState.test {
            skipItems(1)

            transcriptManager.avaiableTranscript = Transcript.TextPreview.copy(entries = emptyList())
            viewModel.loadTranscript("episode-uuid")
            assertEquals(TranscriptState.NoContent, awaitItem().transcriptState)
        }
    }

    @Test
    fun `fail to load transcript`() = runTest {
        viewModel.uiState.test {
            skipItems(1)

            transcriptManager.shouldLoadTranscripts = false
            viewModel.loadTranscript("episode-uuid")
            assertEquals(TranscriptState.Failure, awaitItem().transcriptState)
        }
    }

    @Test
    fun `reload transcript`() = runTest {
        viewModel.uiState.test {
            skipItems(1)

            transcriptManager.shouldLoadTranscripts = false
            viewModel.loadTranscript("episode-uuid")
            assertEquals(TranscriptState.Failure, awaitItem().transcriptState)

            viewModel.reloadTranscript()
            assertEquals(TranscriptState.Loading, awaitItem().transcriptState)
            assertEquals(TranscriptState.Loaded(transcriptManager.avaiableTranscript), awaitItem().transcriptState)
        }
    }

    @Test
    fun `toggle search`() = runTest {
        viewModel.uiState.test {
            skipItems(1)

            viewModel.openSearch()
            assertTrue(awaitItem().searchState.isSearchOpen)

            viewModel.hideSearch()
            assertFalse(awaitItem().searchState.isSearchOpen)
        }
    }

    @Test
    fun `find searched text`() = runTest {
        viewModel.uiState.test {
            skipItems(1)

            transcriptManager.avaiableTranscript = Transcript.TextPreview.copy(
                entries = listOf(
                    TranscriptEntry.Text("Some text"),
                    TranscriptEntry.Text("And more"),
                    TranscriptEntry.Text("And even more text"),
                ),
            )
            viewModel.loadTranscript("episode-uuid")
            skipItems(1)

            viewModel.searchInTranscript("text")
            assertEquals(SearchState.Empty.copy(searchTerm = "text"), awaitItem().searchState)
            assertEquals(
                SearchState(
                    isSearchOpen = true,
                    searchTerm = "text",
                    matches = SearchMatches(
                        selectedCoordinate = SearchCoordinates(line = 0, match = 5),
                        matchingCoordinates = mapOf(
                            0 to listOf(5),
                            2 to listOf(14),
                        ),
                    ),
                ),
                awaitItem().searchState,
            )
        }
    }

    @Test
    fun `cycle search matches`() = runTest {
        viewModel.uiState.test {
            skipItems(1)

            transcriptManager.avaiableTranscript = Transcript.TextPreview.copy(
                entries = listOf(
                    TranscriptEntry.Text("Some text"),
                    TranscriptEntry.Text("And more text and text"),
                    TranscriptEntry.Text("And even more text"),
                ),
            )
            viewModel.loadTranscript("episode-uuid")
            skipItems(1)

            viewModel.searchInTranscript("text")
            skipItems(1)
            assertEquals(0, awaitItem().searchState.matches.selectedMatchIndex)

            viewModel.selectNextSearchMatch()
            assertEquals(1, awaitItem().searchState.matches.selectedMatchIndex)

            viewModel.selectPreviousSearchMatch()
            assertEquals(0, awaitItem().searchState.matches.selectedMatchIndex)

            viewModel.selectPreviousSearchMatch()
            assertEquals(3, awaitItem().searchState.matches.selectedMatchIndex)

            viewModel.selectNextSearchMatch()
            assertEquals(0, awaitItem().searchState.matches.selectedMatchIndex)
        }
    }

    @Test
    fun `cancel search when loading new transript`() = runTest {
        viewModel.uiState.test {
            skipItems(1)

            viewModel.loadTranscript("episode-uuid-1")
            viewModel.openSearch()
            viewModel.searchInTranscript("lorem")
            skipItems(3)

            viewModel.loadTranscript("episode-uuid-2")
            val state = awaitItem()
            assertEquals(SearchState.Empty, state.searchState)
            assertFalse(state.searchState.isSearchOpen)

            assertEquals(TranscriptState.Loaded(transcriptManager.avaiableTranscript), awaitItem().transcriptState)
        }
    }

    @Test
    fun `debounce search`() = runTest {
        viewModel.uiState.test {
            skipItems(1)

            viewModel.loadTranscript("episode-uuid")
            skipItems(1)

            viewModel.searchInTranscript("lorem")
            assertEquals("lorem", awaitItem().searchState.searchTerm)
            advanceTimeBy(200)
            expectNoEvents()

            viewModel.searchInTranscript("lore")
            assertEquals("lore", awaitItem().searchState.searchTerm)
            advanceTimeBy(299)
            expectNoEvents()

            viewModel.searchInTranscript("lor")
            assertEquals("lor", awaitItem().searchState.searchTerm)
            advanceTimeBy(300)
            assertTrue(awaitItem().searchState.matches.matchingCoordinates.isNotEmpty())
        }
    }

    @Test
    fun `clear search`() = runTest {
        viewModel.uiState.test {
            skipItems(1)

            viewModel.loadTranscript("episode-uuid")
            skipItems(1)

            viewModel.searchInTranscript("lorem")
            skipItems(2)

            // Trigger search to make sure that clearing ignores debounce
            // and no search event is emitted afterwards
            viewModel.searchInTranscript("lor")
            skipItems(1)
            advanceTimeBy(200)

            viewModel.clearSearch()
            assertEquals(SearchState.Empty.copy(isSearchOpen = true), awaitItem().searchState)
        }
    }

    @Test
    fun `track synced transcript seek used event`() = runTest {
        setUpTapToSeek()
        whenever(fingerprintTimingManager.state).thenReturn(FingerprintTimingManager.State.Active(coverage = 1))
        whenever(fingerprintTimingManager.densePlaybackTime(any(), any())).thenReturn(20.seconds)
        syncedStateFlow.value = FingerprintTimingManager.State.Active(coverage = 1)

        awaitTapToSeekAvailable()
        drainEvents()

        val seekTarget = viewModel.seekToTranscriptEntry(TranscriptEntry.Text("Line", startTimeMs = 30_000))

        assertEquals(TranscriptViewModel.TapSeekResult.Seeked(20_000), seekTarget)
        assertEquals(
            SyncedTranscriptsSeekUsedEvent(
                fromPositionSeconds = 10L,
                toPositionSeconds = 20L,
                source = TranscriptSourceType.Player,
                episodeUuid = "episode-uuid",
                podcastUuid = AnalyticsTracker.INVALID_OR_NULL_VALUE,
            ),
            eventSink.pollEvent(),
        )
    }

    @Test
    fun `track synced transcript seek failed event when preparing`() = runTest {
        setUpTapToSeek()
        whenever(episodeManager.findByUuid("episode-uuid")).thenReturn(PodcastEpisode(uuid = "episode-uuid", publishedDate = Date(), podcastUuid = "podcast-uuid"))
        whenever(fingerprintTimingManager.resolvePlaybackTime(any(), any(), eq(GeneratedChaptersDownloadTriggerType.TranscriptView)))
            .thenReturn(ChapterSeekResult.Unresolved(ChapterSeekResult.REASON_NO_MATCH))
        syncedStateFlow.value = FingerprintTimingManager.State.Preparing

        awaitTapToSeekAvailable()
        drainEvents()

        viewModel.messages.test {
            val entry = TranscriptEntry.Text("Line", startTimeMs = 30_000)
            assertEquals(TranscriptViewModel.TapSeekResult.Resolving, viewModel.seekToTranscriptEntry(entry))
            assertNull(viewModel.resolveAndSeekToEntry(entry))
            assertEquals(
                SyncedTranscriptsSeekFailedEvent(
                    reason = "no_match",
                    syncedState = "preparing",
                    source = TranscriptSourceType.Player,
                    episodeUuid = "episode-uuid",
                    podcastUuid = "podcast-uuid",
                ),
                eventSink.pollEvent(),
            )
            assertEquals(TranscriptMessage.TapToSeekStreamingUnavailable, awaitItem())
            verify(playbackManager, never()).seekToTimeMs(any(), anyOrNull())
        }
    }

    @Test
    fun `resolve and seek follows a bounded resolve outside the dense mapping`() = runTest {
        setUpTapToSeek()
        whenever(episodeManager.findByUuid("episode-uuid")).thenReturn(PodcastEpisode(uuid = "episode-uuid", publishedDate = Date(), podcastUuid = "podcast-uuid"))
        whenever(fingerprintTimingManager.resolvePlaybackTime(any(), any(), any()))
            .thenReturn(ChapterSeekResult.Resolved(playbackTime = 45.seconds, usedPrior = false))
        syncedStateFlow.value = FingerprintTimingManager.State.Preparing

        awaitTapToSeekAvailable()
        drainEvents()

        val entry = TranscriptEntry.Text("Line", startTimeMs = 30_000)
        assertEquals(TranscriptViewModel.TapSeekResult.Resolving, viewModel.seekToTranscriptEntry(entry))
        assertEquals(45_000, viewModel.resolveAndSeekToEntry(entry))

        verify(playbackManager).seekToTimeMs(eq(45_000), anyOrNull())
        assertEquals(
            SyncedTranscriptsSeekUsedEvent(
                fromPositionSeconds = 10L,
                toPositionSeconds = 45L,
                source = TranscriptSourceType.Player,
                episodeUuid = "episode-uuid",
                podcastUuid = "podcast-uuid",
            ),
            eventSink.pollEvent(),
        )
    }

    @Test
    fun `user seek cancels an active tap resolve`() = runTest {
        setUpTapToSeek()
        whenever(episodeManager.findByUuid("episode-uuid")).thenReturn(PodcastEpisode(uuid = "episode-uuid", publishedDate = Date(), podcastUuid = "podcast-uuid"))
        whenever(fingerprintTimingManager.resolvePlaybackTime(any(), any(), any())).doSuspendableAnswer { awaitCancellation() }
        syncedStateFlow.value = FingerprintTimingManager.State.Preparing

        awaitTapToSeekAvailable()
        drainEvents()

        val entry = TranscriptEntry.Text("Line", startTimeMs = 30_000)
        val resolveJob = launch { viewModel.resolveAndSeekToEntry(entry) }
        runCurrent()

        userSeeksFlow.emit(Unit)
        resolveJob.join()

        assertTrue(resolveJob.isCancelled)
        verify(playbackManager, never()).seekToTimeMs(any(), anyOrNull())
    }

    @Test
    fun `track synced transcript seek failed event when failed`() = runTest {
        setUpTapToSeek()
        whenever(episodeManager.findByUuid("episode-uuid")).thenReturn(PodcastEpisode(uuid = "episode-uuid", publishedDate = Date(), podcastUuid = "podcast-uuid"))
        whenever(fingerprintTimingManager.resolvePlaybackTime(any(), any(), any()))
            .thenReturn(ChapterSeekResult.Unresolved(ChapterSeekResult.REASON_NO_MATCH))
        syncedStateFlow.value = FingerprintTimingManager.State.Failed(
            RuntimeException("no match"),
            episodeUuid = "episode-uuid",
        )

        awaitTapToSeekAvailable()
        drainEvents()

        viewModel.messages.test {
            val entry = TranscriptEntry.Text("Line", startTimeMs = 30_000)
            assertEquals(TranscriptViewModel.TapSeekResult.Resolving, viewModel.seekToTranscriptEntry(entry))
            assertNull(viewModel.resolveAndSeekToEntry(entry))
            assertEquals(
                SyncedTranscriptsSeekFailedEvent(
                    reason = "no_match",
                    syncedState = "failed",
                    source = TranscriptSourceType.Player,
                    episodeUuid = "episode-uuid",
                    podcastUuid = "podcast-uuid",
                ),
                eventSink.pollEvent(),
            )
            assertEquals(TranscriptMessage.TapToSeekStreamingUnavailable, awaitItem())
        }
    }

    @Test
    fun `track synced transcript seek failed event without message when unavailable`() = runTest {
        setUpTapToSeek()
        whenever(episodeManager.findByUuid("episode-uuid")).thenReturn(PodcastEpisode(uuid = "episode-uuid", publishedDate = Date(), podcastUuid = "podcast-uuid"))
        whenever(fingerprintTimingManager.resolvePlaybackTime(any(), any(), any()))
            .thenReturn(ChapterSeekResult.Unresolved(ChapterSeekResult.REASON_NO_REFERENCE))
        syncedStateFlow.value = FingerprintTimingManager.State.Unavailable(episodeUuid = "episode-uuid")

        awaitTapToSeekAvailable()
        drainEvents()

        viewModel.messages.test {
            val entry = TranscriptEntry.Text("Line", startTimeMs = 30_000)
            assertEquals(TranscriptViewModel.TapSeekResult.Resolving, viewModel.seekToTranscriptEntry(entry))
            assertNull(viewModel.resolveAndSeekToEntry(entry))
            assertEquals(
                SyncedTranscriptsSeekFailedEvent(
                    reason = "no_reference",
                    syncedState = "unavailable",
                    source = TranscriptSourceType.Player,
                    episodeUuid = "episode-uuid",
                    podcastUuid = "podcast-uuid",
                ),
                eventSink.pollEvent(),
            )
            expectNoEvents()
        }
    }

    @Test
    fun `track synced transcript seek failed event without message when episode is downloaded`() = runTest {
        setUpTapToSeek()
        val episode = PodcastEpisode(
            uuid = "episode-uuid",
            publishedDate = Date(),
            podcastUuid = "podcast-uuid",
            downloadStatus = EpisodeDownloadStatus.Downloaded,
        )
        whenever(episodeManager.findByUuid("episode-uuid")).thenReturn(episode)
        whenever(fingerprintTimingManager.resolvePlaybackTime(any(), any(), any()))
            .thenReturn(ChapterSeekResult.Unresolved(ChapterSeekResult.REASON_NO_MATCH))
        syncedStateFlow.value = FingerprintTimingManager.State.Preparing

        awaitTapToSeekAvailable()
        drainEvents()

        viewModel.messages.test {
            val entry = TranscriptEntry.Text("Line", startTimeMs = 30_000)
            assertEquals(TranscriptViewModel.TapSeekResult.Resolving, viewModel.seekToTranscriptEntry(entry))
            assertNull(viewModel.resolveAndSeekToEntry(entry))
            assertEquals(
                SyncedTranscriptsSeekFailedEvent(
                    reason = "no_match",
                    syncedState = "preparing",
                    source = TranscriptSourceType.Player,
                    episodeUuid = "episode-uuid",
                    podcastUuid = "podcast-uuid",
                ),
                eventSink.pollEvent(),
            )
            expectNoEvents()
        }
    }

    @Test
    fun `do not track seek events for non generated transcript`() = runTest {
        setUpTapToSeek()
        transcriptManager.avaiableTranscript = Transcript.TextPreview
        syncedStateFlow.value = FingerprintTimingManager.State.Active(coverage = 1)

        awaitSyncedActive()
        drainEvents()

        val seekTarget = viewModel.seekToTranscriptEntry(TranscriptEntry.Text("Line", startTimeMs = 30_000))

        assertEquals(TranscriptViewModel.TapSeekResult.Unavailable, seekTarget)
        assertTrue(eventSink.isEmpty())
        verify(playbackManager, never()).seekToTimeMs(any(), anyOrNull())
    }

    @Test
    fun `do not track seek events when transcript episode is not playing`() = runTest {
        setUpTapToSeek()
        playbackStateFlow.value = PlaybackState(episodeUuid = "other-uuid", positionMs = 10_000)
        syncedStateFlow.value = FingerprintTimingManager.State.Active(coverage = 1)

        awaitUiState { it.transcriptState is TranscriptState.Loaded && it.playingEpisodeUuid == "other-uuid" }
        drainEvents()

        val seekTarget = viewModel.seekToTranscriptEntry(TranscriptEntry.Text("Line", startTimeMs = 30_000))

        assertEquals(TranscriptViewModel.TapSeekResult.Unavailable, seekTarget)
        assertTrue(eventSink.isEmpty())
    }

    @Test
    fun `do not track seek events when paywall is visible`() = runTest {
        setUpTapToSeek()
        signInStateFlow.value = SignInState.SignedOut
        syncedStateFlow.value = FingerprintTimingManager.State.Active(coverage = 1)

        awaitSyncedActive()
        drainEvents()

        val seekTarget = viewModel.seekToTranscriptEntry(TranscriptEntry.Text("Line", startTimeMs = 30_000))

        assertEquals(TranscriptViewModel.TapSeekResult.Unavailable, seekTarget)
        assertTrue(eventSink.isEmpty())
    }

    @Test
    fun `do not track seek events for untimed entries`() = runTest {
        setUpTapToSeek()
        syncedStateFlow.value = FingerprintTimingManager.State.Preparing

        awaitTapToSeekAvailable()
        drainEvents()

        assertEquals(TranscriptViewModel.TapSeekResult.Unavailable, viewModel.seekToTranscriptEntry(TranscriptEntry.Speaker("Speaker")))
        assertEquals(TranscriptViewModel.TapSeekResult.Unavailable, viewModel.seekToTranscriptEntry(TranscriptEntry.Text("Line", startTimeMs = -1)))
        assertTrue(eventSink.isEmpty())
    }

    @Test
    fun `track synced transcript auto scroll resumed event`() = runTest {
        drainEvents()

        viewModel.trackAutoScrollResumed(manualScrollDurationMs = 1_500L)

        assertEquals(
            SyncedTranscriptsAutoScrollResumedEvent(
                manualScrollDurationMs = 1_500L,
                source = TranscriptSourceType.Player,
                episodeUuid = AnalyticsTracker.INVALID_OR_NULL_VALUE,
                podcastUuid = AnalyticsTracker.INVALID_OR_NULL_VALUE,
            ),
            eventSink.pollEvent(),
        )
    }

    private fun setUpTapToSeek() {
        transcriptManager.avaiableTranscript = Transcript.TextPreview.copy(isGenerated = true)
        signInStateFlow.value = SignInState.SignedIn("email", Subscription.PlusPreview)
        playbackStateFlow.value = PlaybackState(episodeUuid = "episode-uuid", positionMs = 10_000)
        whenever(playbackManager.getCurrentEpisode()).thenReturn(PodcastEpisode(uuid = "episode-uuid", publishedDate = Date()))
    }

    private suspend fun awaitSyncedActive() = awaitUiState { it.isSyncedActive }

    private suspend fun awaitTapToSeekAvailable() = awaitUiState { it.isTapToSeekAvailable && it.syncedState == syncedStateFlow.value }

    private suspend fun awaitUiState(predicate: (UiState) -> Boolean) {
        viewModel.uiState.test {
            viewModel.loadTranscript("episode-uuid")
            var state = awaitItem()
            while (!predicate(state)) {
                state = awaitItem()
            }
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun drainEvents() {
        while (!eventSink.isEmpty()) {
            eventSink.pollEvent()
        }
    }
}

private class TestTranscriptManager : TranscriptManager {
    var avaiableTranscript: Transcript = Transcript.TextPreview
    var shouldLoadTranscripts = true

    override fun observeIsTranscriptAvailable(episodeUuid: String) = emptyFlow<Boolean>()

    override fun observeIsGeneratedTranscriptAvailable(episodeUuid: String) = emptyFlow<Boolean>()

    override suspend fun loadTranscript(episodeUuid: String): Transcript? {
        yield()
        return avaiableTranscript.takeIf { shouldLoadTranscripts }
    }

    override suspend fun loadGeneratedTranscript(episodeUuid: String): Transcript.Text? {
        yield()
        return (avaiableTranscript as? Transcript.Text).takeIf { shouldLoadTranscripts }
    }

    override fun resetInvalidTranscripts(episodeUuid: String) {
        shouldLoadTranscripts = true
    }

    override suspend fun loadGeneratedChapters(episodeUuid: String) = GeneratedChaptersResult.Unavailable
}
