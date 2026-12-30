package au.com.shiftyjelly.pocketcasts.playlists.create

import app.cash.turbine.test
import au.com.shiftyjelly.pocketcasts.compose.text.SearchFieldState
import au.com.shiftyjelly.pocketcasts.models.entity.Podcast
import au.com.shiftyjelly.pocketcasts.models.type.PlaylistEpisodeSortType
import au.com.shiftyjelly.pocketcasts.models.type.SmartRules.PodcastsRule
import au.com.shiftyjelly.pocketcasts.playlists.smart.AppliedRules
import au.com.shiftyjelly.pocketcasts.playlists.smart.RulesBuilder
import au.com.shiftyjelly.pocketcasts.playlists.smart.SmartRulesEditor
import au.com.shiftyjelly.pocketcasts.sharedtest.MainCoroutineRule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

class SmartRulesEditorTest {
    @get:Rule
    val coroutineRule = MainCoroutineRule()

    @Test
    fun `selected podcast count only includes followed podcasts`() = runTest {
        val followedPodcasts = MutableStateFlow(listOf(Podcast(uuid = "id-1"), Podcast(uuid = "id-2")))
        val editor = SmartRulesEditor(
            playlistManager = FakePlaylistManager(),
            podcastManager = mock {
                on { findSubscribedFlow(anyOrNull()) } doReturn flowOf(listOf(Podcast(uuid = "id-1")))
                on { findSubscribedNoOrderFlow() } doReturn followedPodcasts
            },
            scope = backgroundScope,
            initialBuilder = RulesBuilder.Empty,
            initialAppliedRules = AppliedRules.Empty.copy(
                podcasts = PodcastsRule.Selected(setOf("id-1", "id-2", "id-unfollowed")),
            ),
            sortType = PlaylistEpisodeSortType.NewestToOldest,
            podcastSearchState = SearchFieldState(initialText = "One"),
        )

        editor.followedPodcastUuids.test {
            assertEquals(emptySet<String>(), awaitItem())
            assertEquals(setOf("id-1", "id-2"), awaitItem())
        }

        editor.selectedPodcastCount.test {
            assertEquals(0, awaitItem())
            assertEquals(2, awaitItem())

            followedPodcasts.value = listOf(Podcast(uuid = "id-2"))
            assertEquals(1, awaitItem())
        }
    }

    @Test
    fun `select all picks every followed podcast while searching and keeps unfollowed picks`() = runTest {
        val editor = SmartRulesEditor(
            playlistManager = FakePlaylistManager(),
            podcastManager = mock {
                on { findSubscribedFlow(anyOrNull()) } doReturn flowOf(listOf(Podcast(uuid = "id-1")))
                on { findSubscribedNoOrderFlow() } doReturn flowOf(listOf(Podcast(uuid = "id-1"), Podcast(uuid = "id-2")))
            },
            scope = backgroundScope,
            initialBuilder = RulesBuilder.Empty.copy(selectedPodcasts = setOf("id-unfollowed")),
            initialAppliedRules = AppliedRules.Empty,
            sortType = PlaylistEpisodeSortType.NewestToOldest,
            podcastSearchState = SearchFieldState(initialText = "One"),
        )
        editor.followedPodcastUuids.first { it.isNotEmpty() }

        editor.selectAllPodcasts()

        assertEquals(setOf("id-unfollowed", "id-1", "id-2"), editor.builderFlow.value.selectedPodcasts)
    }
}
