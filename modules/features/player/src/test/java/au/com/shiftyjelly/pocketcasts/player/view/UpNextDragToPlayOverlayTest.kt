package au.com.shiftyjelly.pocketcasts.player.view

import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.isVisible
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.player.databinding.ViewUpNextDragToPlayBinding
import au.com.shiftyjelly.pocketcasts.repositories.images.PocketCastsImageRequestFactory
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
    private lateinit var nowPlayingRow: View
    private lateinit var overlay: UpNextDragToPlayOverlay

    @Before
    fun setUp() {
        val activity = Robolectric.buildActivity(Activity::class.java).apply { get().setTheme(UR.style.ThemeLight) }.setup().get()
        val container = FrameLayout(activity)
        nowPlayingRow = View(activity)
        container.addView(nowPlayingRow, FrameLayout.LayoutParams(400, 120))
        binding = ViewUpNextDragToPlayBinding.inflate(LayoutInflater.from(activity), container, true)
        binding.root.isVisible = false
        activity.setContentView(container)
        finishAnimations()
        overlay = UpNextDragToPlayOverlay(binding, PocketCastsImageRequestFactory(activity), Theme.ThemeType.LIGHT)
    }

    @Test
    fun `show covers the now playing row with the dragged episode`() {
        nowPlayingRow.translationY = 30f

        show()

        assertTrue(binding.root.isVisible)
        assertEquals(1f, binding.root.alpha)
        assertEquals("Dragged episode", binding.title.text.toString())
        assertEquals(120, binding.root.layoutParams.height)
        assertEquals(nowPlayingRow.y, binding.root.translationY)
    }

    @Test
    fun `hide removes the overlay`() {
        show()

        overlay.hide()
        finishAnimations()

        assertFalse(binding.root.isVisible)
    }

    @Test
    fun `showing again while hiding keeps the overlay`() {
        show()

        overlay.hide()
        show()

        assertTrue(binding.root.isVisible)
        assertEquals(1f, binding.root.alpha)
    }

    @Test
    fun `overlay follows the now playing row until it is hidden`() {
        show()

        nowPlayingRow.translationY = -40f
        overlay.updatePosition()
        assertEquals(-40f, binding.root.translationY)

        overlay.hide()
        finishAnimations()
        nowPlayingRow.translationY = 0f
        overlay.updatePosition()
        assertEquals(-40f, binding.root.translationY)
    }

    private fun show() {
        overlay.show(PodcastEpisode(uuid = "uuid", title = "Dragged episode", publishedDate = Date(0)), nowPlayingRow, useEpisodeArtwork = false)
        finishAnimations()
    }

    private fun finishAnimations() = ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
}
