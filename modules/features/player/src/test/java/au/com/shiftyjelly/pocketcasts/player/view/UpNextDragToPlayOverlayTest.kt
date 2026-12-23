package au.com.shiftyjelly.pocketcasts.player.view

import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.view.isVisible
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.player.databinding.ViewUpNextDragToPlayBinding
import au.com.shiftyjelly.pocketcasts.ui.theme.Theme
import java.util.Date
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper
import au.com.shiftyjelly.pocketcasts.ui.R as UR

@RunWith(RobolectricTestRunner::class)
class UpNextDragToPlayOverlayTest {
    private lateinit var binding: ViewUpNextDragToPlayBinding
    private lateinit var nowPlayingRow: UpNextDragToPlayOverlay.Row
    private lateinit var draggedRow: UpNextDragToPlayOverlay.Row
    private lateinit var overlay: UpNextDragToPlayOverlay

    @Before
    fun setUp() {
        val activity = Robolectric.buildActivity(Activity::class.java).apply { get().setTheme(UR.style.ThemeLight) }.setup().get()
        val container = FrameLayout(activity)
        val list = FrameLayout(activity)
        nowPlayingRow = createRow(list, top = 0)
        draggedRow = createRow(list, top = 300)
        container.addView(list)
        binding = ViewUpNextDragToPlayBinding.inflate(LayoutInflater.from(activity), container, true)
        binding.root.isVisible = false
        activity.setContentView(container)
        idle()
        overlay = UpNextDragToPlayOverlay(binding, Theme.ThemeType.LIGHT)
    }

    @Test
    fun `show replaces both rows with a card that is larger than the now playing row`() {
        show()

        assertTrue(binding.root.isVisible)
        assertEquals("Dragged episode", binding.title.text.toString())
        assertEquals(1f, binding.background.alpha)
        assertEquals(1f, binding.release.alpha)
        assertEquals(1f, binding.playIcon.scaleX)
        assertTrue(binding.background.height > nowPlayingRow.background.height)
        assertEquals(0f, draggedRow.root.alpha)
        assertEquals(0f, nowPlayingRow.root.alpha)
    }

    @Test
    fun `hide brings both rows back`() {
        show()

        overlay.hide()
        idle()

        assertFalse(binding.root.isVisible)
        assertRowsRestored()
    }

    @Test
    fun `showing again while hiding keeps the card`() {
        show()

        overlay.hide()
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
        show()

        assertTrue(binding.root.isVisible)
        assertEquals(1f, binding.release.alpha)
        assertEquals(0f, draggedRow.root.alpha)
    }

    @Test
    fun `settle lands on the now playing row and brings both rows back`() {
        show()

        overlay.settle(nowPlayingRow)
        assertTrue(binding.root.isVisible)
        assertRowsRestored(isTitleShown = false)
        idle()

        assertFalse(binding.root.isVisible)
        assertRowsRestored()
    }

    @Test
    fun `settle without a now playing row removes the card`() {
        show()

        overlay.settle(null)

        assertFalse(binding.root.isVisible)
        assertRowsRestored()
    }

    @Test
    fun `reset during the morph brings both rows back`() {
        overlay.show(episode, draggedRow, nowPlayingRow)
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)

        overlay.reset()
        idle()

        assertFalse(binding.root.isVisible)
        assertRowsRestored()
    }

    @Test
    fun `card follows the now playing row when the list scrolls`() {
        show()
        val before = binding.card.translationY

        nowPlayingRow.root.offsetTopAndBottom(-40)
        overlay.updatePosition()

        assertEquals(before - 40, binding.card.translationY)
    }

    private val episode = PodcastEpisode(uuid = "uuid", title = "Dragged episode", publishedDate = Date(0))

    private fun show() {
        overlay.show(episode, draggedRow, nowPlayingRow)
        idle()
    }

    private fun assertRowsRestored(isTitleShown: Boolean = true) {
        assertEquals(1f, draggedRow.root.alpha)
        assertEquals(1f, nowPlayingRow.root.alpha)
        assertEquals(1f, nowPlayingRow.root.scaleX)
        assertEquals(0f, nowPlayingRow.root.translationY)
        assertEquals(if (isTitleShown) 1f else 0f, nowPlayingRow.title.alpha)
    }

    private fun createRow(list: FrameLayout, top: Int): UpNextDragToPlayOverlay.Row {
        val root = FrameLayout(list.context)
        val background = View(list.context)
        val image = ImageView(list.context)
        val title = View(list.context)
        root.addView(background, FrameLayout.LayoutParams(300, 80))
        root.addView(image, FrameLayout.LayoutParams(56, 56))
        root.addView(title, FrameLayout.LayoutParams(200, 20))
        list.addView(root, FrameLayout.LayoutParams(300, 80).apply { topMargin = top })
        return UpNextDragToPlayOverlay.Row(root, background, artwork = image, image = image, title = title)
    }

    private fun idle() = ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
}
