package au.com.shiftyjelly.pocketcasts.player.view

import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.player.databinding.AdapterUpNextBinding
import au.com.shiftyjelly.pocketcasts.repositories.images.PocketCastsImageRequestFactory
import au.com.shiftyjelly.pocketcasts.repositories.podcast.EpisodeManager
import au.com.shiftyjelly.pocketcasts.sharedtest.InMemoryFeatureFlagRule
import au.com.shiftyjelly.pocketcasts.utils.featureflag.Feature
import au.com.shiftyjelly.pocketcasts.utils.featureflag.FeatureFlag
import au.com.shiftyjelly.pocketcasts.views.swipe.SwipeRowActions
import io.reactivex.Flowable
import java.util.Date
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.robolectric.RobolectricTestRunner
import au.com.shiftyjelly.pocketcasts.localization.R as LR
import au.com.shiftyjelly.pocketcasts.ui.R as UR

@RunWith(RobolectricTestRunner::class)
class UpNextEpisodeViewHolderTest {
    @get:Rule
    val featureFlagRule = InMemoryFeatureFlagRule()

    private val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext(), UR.style.ThemeLight)
    private val listener = mock<UpNextListener>()
    private val binding = AdapterUpNextBinding.inflate(LayoutInflater.from(context), FrameLayout(context), false)
    private val viewHolder = UpNextEpisodeViewHolder(
        binding = binding,
        episodeManager = mock<EpisodeManager> {
            on { findEpisodeByUuidRxFlowable(any()) } doReturn Flowable.never()
        },
        imageRequestFactory = PocketCastsImageRequestFactory(context),
        swipeRowActionsFactory = mock<SwipeRowActions.Factory> {
            on { upNextEpisode(any()) } doReturn SwipeRowActions.Empty
        },
        listener = listener,
        onRowClick = {},
        onRowLongClick = {},
        onSwipeAction = { _, _ -> },
    )

    @Before
    fun setUp() {
        FeatureFlag.setEnabled(Feature.UP_NEXT_DRAG_TO_PLAY, true)
    }

    @Test
    fun `play now accessibility action plays the episode`() {
        bind(isMultiSelectEnabled = false)

        val action = requireNotNull(findPlayNowAction())
        assertTrue(binding.itemContainer.performAccessibilityAction(action.id, null))

        verify(listener).onEpisodePlayNow("uuid")
    }

    @Test
    fun `play now accessibility action is hidden in multi-select`() {
        bind(isMultiSelectEnabled = false)
        bind(isMultiSelectEnabled = true)
        assertNull(findPlayNowAction())

        bind(isMultiSelectEnabled = false)
        assertNotNull(findPlayNowAction())
    }

    @Test
    fun `play now accessibility action is hidden when the feature is off`() {
        FeatureFlag.setEnabled(Feature.UP_NEXT_DRAG_TO_PLAY, false)
        bind(isMultiSelectEnabled = false)

        assertNull(findPlayNowAction())
    }

    private fun bind(isMultiSelectEnabled: Boolean) = viewHolder.bind(
        episode = PodcastEpisode(uuid = "uuid", publishedDate = Date(0)),
        isMultiSelectEnabled = isMultiSelectEnabled,
        isSelected = false,
        useEpisodeArtwork = false,
    )

    private fun findPlayNowAction(): AccessibilityNodeInfo.AccessibilityAction? {
        val view: View = binding.itemContainer
        return view.createAccessibilityNodeInfo().actionList.find { it.label == context.getString(LR.string.play_now) }
    }
}
