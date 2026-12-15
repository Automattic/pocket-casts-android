package au.com.shiftyjelly.pocketcasts.playlists.manual

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshots.Snapshot
import au.com.shiftyjelly.pocketcasts.analytics.testing.TestEventSink
import au.com.shiftyjelly.pocketcasts.models.to.EpisodeUuidPair
import au.com.shiftyjelly.pocketcasts.models.to.PlaylistPreviewForEpisode
import au.com.shiftyjelly.pocketcasts.playlists.create.FakePlaylistManager
import au.com.shiftyjelly.pocketcasts.playlists.manual.AddToPlaylistViewModel.AddedPlaylist
import au.com.shiftyjelly.pocketcasts.playlists.manual.AddToPlaylistViewModel.PlaylistChangeFeedback
import au.com.shiftyjelly.pocketcasts.playlists.manual.AddToPlaylistViewModel.PlaylistChangeFeedback.PluralResource
import au.com.shiftyjelly.pocketcasts.playlists.manual.AddToPlaylistViewModel.PlaylistChangeFeedback.SinglePlaylistAddition
import au.com.shiftyjelly.pocketcasts.playlists.manual.AddToPlaylistViewModel.PlaylistChangeFeedback.StringResource
import au.com.shiftyjelly.pocketcasts.playlists.manual.AddToPlaylistViewModel.PlaylistChangeSummary
import au.com.shiftyjelly.pocketcasts.sharedtest.MainCoroutineRule
import au.com.shiftyjelly.pocketcasts.views.swipe.AddToPlaylistFragmentFactory
import com.automattic.eventhorizon.EventHorizon
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import au.com.shiftyjelly.pocketcasts.localization.R as LR

@OptIn(ExperimentalCoroutinesApi::class)
class AddToPlaylistViewModelTest {
    @get:Rule
    val coroutineRule = MainCoroutineRule()

    private val playlistManager = FakePlaylistManager()

    private val episodes = List(3) { index ->
        EpisodeUuidPair("episode-uuid-$index", "podcast-uuid-$index")
    }

    private val episodeUuids = episodes.mapTo(mutableSetOf(), EpisodeUuidPair::episodeUuid)

    private lateinit var viewModel: AddToPlaylistViewModel

    @Before
    fun setUp() {
        viewModel = createViewModel()
    }

    private fun createViewModel(): AddToPlaylistViewModel {
        return AddToPlaylistViewModel(
            playlistManager = playlistManager,
            eventHorizon = EventHorizon(TestEventSink()),
            source = AddToPlaylistFragmentFactory.Source.Shelf,
            episodeUuids = episodes,
            initialPlaylistTitle = "Title",
        )
    }

    @Test
    fun `playlist change summary reports net added and removed playlist counts`() = runTest(coroutineRule.testDispatcher) {
        assertEquals(
            PlaylistChangeSummary(addedCount = 0, removedCount = 0),
            viewModel.getPlaylistChangeSummary(),
        )

        viewModel.addToPlaylist("playlist-uuid-1", "Playlist 1")
        viewModel.addToPlaylist("playlist-uuid-2", "Playlist 2")
        viewModel.removeFromPlaylist("playlist-uuid-3", "Playlist 3")

        assertEquals(
            PlaylistChangeSummary(addedCount = 2, removedCount = 1),
            viewModel.getPlaylistChangeSummary(),
        )

        viewModel.removeFromPlaylist("playlist-uuid-2", "Playlist 2")
        viewModel.addToPlaylist("playlist-uuid-3", "Playlist 3")

        assertEquals(
            PlaylistChangeSummary(addedCount = 1, removedCount = 0),
            viewModel.getPlaylistChangeSummary(),
        )
    }

    @Test
    fun `playlist change feedback selects the correct message for every outcome`() = runTest(coroutineRule.testDispatcher) {
        val addedPlaylist = AddedPlaylist(uuid = "playlist-uuid", title = "Playlist title")
        val cases = listOf(
            FeedbackCase(
                summary = PlaylistChangeSummary(addedCount = 0, removedCount = 0),
                singleAddedPlaylist = null,
                expectedFeedback = PlaylistChangeFeedback.None,
            ),
            FeedbackCase(
                summary = PlaylistChangeSummary(addedCount = 1, removedCount = 0),
                singleAddedPlaylist = addedPlaylist,
                expectedFeedback = SinglePlaylistAddition(
                    resourceId = LR.string.added_to_playlist_single,
                    playlist = addedPlaylist,
                ),
            ),
            FeedbackCase(
                summary = PlaylistChangeSummary(addedCount = 2, removedCount = 0),
                singleAddedPlaylist = null,
                expectedFeedback = PluralResource(LR.plurals.added_to_playlist_single_multiple, quantity = 2),
            ),
            FeedbackCase(
                summary = PlaylistChangeSummary(addedCount = 0, removedCount = 1),
                singleAddedPlaylist = null,
                expectedFeedback = StringResource(LR.string.removed_from_playlist_feedback),
            ),
            FeedbackCase(
                summary = PlaylistChangeSummary(addedCount = 0, removedCount = 2),
                singleAddedPlaylist = null,
                expectedFeedback = PluralResource(LR.plurals.removed_from_playlists, quantity = 2),
            ),
            FeedbackCase(
                summary = PlaylistChangeSummary(addedCount = 1, removedCount = 1),
                singleAddedPlaylist = addedPlaylist,
                expectedFeedback = PluralResource(LR.plurals.changed_playlists, quantity = 2),
            ),
            FeedbackCase(
                summary = PlaylistChangeSummary(addedCount = 2, removedCount = 1),
                singleAddedPlaylist = null,
                expectedFeedback = PluralResource(LR.plurals.changed_playlists, quantity = 3),
            ),
        )

        cases.forEach { case ->
            assertEquals(
                case.expectedFeedback,
                PlaylistChangeFeedback.from(case.summary, case.singleAddedPlaylist),
            )
        }
    }

    @Test
    fun `single playlist addition feedback keeps the cached playlist title and uuid`() = runTest(
        coroutineRule.testDispatcher,
    ) {
        viewModel.addToPlaylist(
            playlistUuid = "playlist-uuid",
            playlistTitle = "Playlist title",
        )
        viewModel.addToPlaylist(
            playlistUuid = "other-playlist-uuid",
            playlistTitle = "Other playlist",
        )
        viewModel.removeFromPlaylist(
            playlistUuid = "other-playlist-uuid",
            playlistTitle = "Other playlist",
        )

        assertEquals(
            SinglePlaylistAddition(
                resourceId = LR.string.added_to_playlist_single,
                playlist = AddedPlaylist(
                    uuid = "playlist-uuid",
                    title = "Playlist title",
                ),
            ),
            viewModel.getPlaylistChangeFeedback(),
        )
    }

    @Test
    fun `submit playlist changes only when committing`() = runTest(coroutineRule.testDispatcher) {
        viewModel.addToPlaylist("playlist-uuid-1", "Playlist 1")
        viewModel.removeFromPlaylist("playlist-uuid-1", "Playlist 1")
        viewModel.addToPlaylist("playlist-uuid-1", "Playlist 1")

        viewModel.addToPlaylist("playlist-uuid-2", "Playlist 2")
        viewModel.removeFromPlaylist("playlist-uuid-2", "Playlist 2")

        viewModel.addToPlaylist("playlist-uuid-3", "Playlist 3")

        viewModel.removeFromPlaylist("playlist-uuid-4", "Playlist 4")

        playlistManager.addManualEpisodeTurbine.expectNoEvents()
        playlistManager.deleteManualEpisodeTurbine.expectNoEvents()

        viewModel.commitPlaylistChanges()
        repeat(3) { index ->
            assertEquals(
                "playlist-uuid-1" to "episode-uuid-$index",
                playlistManager.addManualEpisodeTurbine.awaitItem(),
            )
        }
        repeat(3) { index ->
            assertEquals(
                "playlist-uuid-3" to "episode-uuid-$index",
                playlistManager.addManualEpisodeTurbine.awaitItem(),
            )
        }
        repeat(3) { index ->
            assertEquals(
                "playlist-uuid-4" to "episode-uuid-$index",
                playlistManager.deleteManualEpisodeTurbine.awaitItem(),
            )
        }
        playlistManager.addManualEpisodeTurbine.expectNoEvents()
        playlistManager.deleteManualEpisodeTurbine.expectNoEvents()
    }

    @Test
    fun `pending playlist changes stay visible after the search term changes`() = runTest(coroutineRule.testDispatcher) {
        playlistManager.playlistPreviewsForEpisode.value = listOf(
            PlaylistPreviewForEpisode(uuid = "workout-uuid", title = "Workout", episodeUuids = emptySet()),
            PlaylistPreviewForEpisode(uuid = "road-trip-uuid", title = "Road Trip", episodeUuids = episodeUuids),
        )
        viewModel = createViewModel()
        advanceUntilIdle()
        assertEquals(mapOf("workout-uuid" to false, "road-trip-uuid" to true), viewModel.checkedPlaylists())

        viewModel.addToPlaylist("workout-uuid", "Workout")
        viewModel.removeFromPlaylist("road-trip-uuid", "Road Trip")
        advanceUntilIdle()
        assertEquals(mapOf("workout-uuid" to true, "road-trip-uuid" to false), viewModel.checkedPlaylists())

        setSearchTerm("xyz")
        assertEquals(emptyMap<String, Boolean>(), viewModel.checkedPlaylists())

        setSearchTerm("")
        assertEquals(mapOf("workout-uuid" to true, "road-trip-uuid" to false), viewModel.checkedPlaylists())

        setSearchTerm("road")
        assertEquals(mapOf("road-trip-uuid" to false), viewModel.checkedPlaylists())
    }

    @Test
    fun `reverting a pending change shows the saved playlist state`() = runTest(coroutineRule.testDispatcher) {
        playlistManager.playlistPreviewsForEpisode.value = listOf(
            PlaylistPreviewForEpisode(uuid = "workout-uuid", title = "Workout", episodeUuids = emptySet()),
        )
        viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.addToPlaylist("workout-uuid", "Workout")
        setSearchTerm("work")
        assertEquals(mapOf("workout-uuid" to true), viewModel.checkedPlaylists())

        viewModel.removeFromPlaylist("workout-uuid", "Workout")
        setSearchTerm("")
        assertEquals(mapOf("workout-uuid" to false), viewModel.checkedPlaylists())
        assertEquals(
            PlaylistChangeSummary(addedCount = 0, removedCount = 0),
            viewModel.getPlaylistChangeSummary(),
        )
    }

    private fun AddToPlaylistViewModel.checkedPlaylists(): Map<String, Boolean> {
        return requireNotNull(uiState.value).playlistPreviews.associate { preview ->
            preview.uuid to preview.hasAllEpisodes(episodeUuids)
        }
    }

    private fun TestScope.setSearchTerm(searchTerm: String) {
        viewModel.searchFieldState.textState.setTextAndPlaceCursorAtEnd(searchTerm)
        Snapshot.sendApplyNotifications()
        advanceUntilIdle()
    }

    private data class FeedbackCase(
        val summary: PlaylistChangeSummary,
        val singleAddedPlaylist: AddedPlaylist?,
        val expectedFeedback: PlaylistChangeFeedback,
    )
}
