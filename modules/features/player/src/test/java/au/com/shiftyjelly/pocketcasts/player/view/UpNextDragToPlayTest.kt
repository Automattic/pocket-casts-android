package au.com.shiftyjelly.pocketcasts.player.view

import android.view.MotionEvent
import android.view.MotionEvent.ACTION_CANCEL
import android.view.MotionEvent.ACTION_DOWN
import android.view.MotionEvent.ACTION_MOVE
import android.view.MotionEvent.ACTION_POINTER_DOWN
import android.view.MotionEvent.ACTION_POINTER_UP
import android.view.MotionEvent.ACTION_UP
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.player.viewmodel.PlayerViewModel.UpNextSummary
import com.automattic.eventhorizon.UpNextSourceType
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UpNextDragToPlayTest {
    private var rowBottom = 100f
    private val overChanges = mutableListOf<Boolean>()
    private val dragToPlay = UpNextDragToPlay(
        isOverNowPlaying = { _, y -> y in 0f..<rowBottom },
        onOverNowPlayingChange = overChanges::add,
    )

    @Test
    fun `dropping on the now playing row plays`() {
        startDrag(y = 300f)
        touch(ACTION_MOVE, 50f)
        touch(ACTION_UP, 50f)

        assertTrue(dragToPlay.isDropped)
        assertTrue(dragToPlay.finish())
        assertFalse(dragToPlay.isDropped)
        assertEquals(listOf(true), overChanges)
    }

    @Test
    fun `dropping just below the now playing row does not play`() {
        startDrag(y = 300f)
        touch(ACTION_MOVE, 100f)
        touch(ACTION_UP, 100f)

        assertFalse(dragToPlay.finish())
        assertEquals(emptyList<Boolean>(), overChanges)
    }

    @Test
    fun `leaving the now playing row before letting go does not play`() {
        startDrag(y = 300f)
        touch(ACTION_MOVE, 50f)
        touch(ACTION_MOVE, 200f)
        touch(ACTION_UP, 200f)

        assertFalse(dragToPlay.finish())
        assertEquals(listOf(true, false), overChanges)
    }

    @Test
    fun `cancelled touch does not play`() {
        startDrag(y = 300f)
        touch(ACTION_MOVE, 50f)
        touch(ACTION_CANCEL, 50f)

        assertFalse(dragToPlay.finish())
        assertEquals(listOf(true, false), overChanges)
    }

    @Test
    fun `drag that ends without the touch ending does not play`() {
        startDrag(y = 300f)
        touch(ACTION_MOVE, 50f)

        assertFalse(dragToPlay.finish())
        assertEquals(listOf(true, false), overChanges)
    }

    @Test
    fun `scrolling the now playing row under a still finger plays`() {
        rowBottom = 0f
        startDrag(y = 300f)
        touch(ACTION_MOVE, 50f)
        assertEquals(emptyList<Boolean>(), overChanges)

        rowBottom = 100f
        dragToPlay.onListScrolled()
        touch(ACTION_UP, 50f)

        assertEquals(listOf(true), overChanges)
        assertTrue(dragToPlay.finish())
    }

    @Test
    fun `scrolling after the drop does not change it`() {
        startDrag(y = 300f)
        touch(ACTION_MOVE, 50f)
        touch(ACTION_UP, 50f)
        rowBottom = 0f
        dragToPlay.onListScrolled()

        assertTrue(dragToPlay.finish())
        assertEquals(listOf(true), overChanges)
    }

    @Test
    fun `touches without a drag are ignored`() {
        touch(ACTION_DOWN, 50f)
        touch(ACTION_MOVE, 60f)
        dragToPlay.onListScrolled()
        touch(ACTION_UP, 60f)

        assertFalse(dragToPlay.finish())
        assertEquals(emptyList<Boolean>(), overChanges)
    }

    @Test
    fun `second finger does not count until the first is lifted`() {
        startDrag(y = 300f)
        touch(ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 300f, 50f)
        touch(ACTION_MOVE, 300f, 50f)
        assertEquals(emptyList<Boolean>(), overChanges)

        touch(ACTION_POINTER_UP, 300f, 50f)
        assertEquals(listOf(true), overChanges)
    }

    @Test
    fun `playing an episode moves the playing one to the first position`() {
        val summary = UpNextSummary(episodeCount = 3, totalTimeSecs = 40.0, episodePlaying = true)
        val items = listOf(UpNextPlaying(episode("playing"), 0f), summary, episode("a"), episode("b"), episode("c"))

        val result = items.withNowPlaying(episode("b", playedUpTo = 5.0))

        assertEquals("b", (result[0] as UpNextPlaying).episode.uuid)
        assertEquals(0.5f, (result[0] as UpNextPlaying).progressPercent)
        assertEquals(summary, result[1])
        assertEquals(listOf("playing", "a", "c"), result.drop(2).map { (it as PodcastEpisode).uuid })
    }

    @Test
    fun `list does not change when the episode is already playing`() {
        val items = listOf(UpNextPlaying(episode("playing"), 0f), episode("a"))

        assertEquals(items, items.withNowPlaying(episode("playing")))
    }

    @Test
    fun `event matches the schema`() {
        val event = UpNextQueueEpisodeDraggedToPlayEvent(source = UpNextSourceType.TabBar, slots = 3)

        assertEquals("up_next_queue_episode_dragged_to_play", event.analyticsName)
        assertEquals(mapOf("source" to UpNextSourceType.TabBar.toString(), "slots" to 3L), event.analyticsProperties)
    }

    private fun startDrag(y: Float) {
        touch(ACTION_DOWN, y)
        dragToPlay.start()
    }

    private fun touch(action: Int, vararg fingers: Float) {
        val properties = Array(fingers.size) { index -> MotionEvent.PointerProperties().apply { id = index } }
        val coords = Array(fingers.size) { index -> MotionEvent.PointerCoords().apply { y = fingers[index] } }
        val event = MotionEvent.obtain(0, 0, action, fingers.size, properties, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        dragToPlay.onTouchEvent(event)
        event.recycle()
    }

    private fun episode(uuid: String, playedUpTo: Double = 0.0) = PodcastEpisode(uuid = uuid, publishedDate = Date(0), duration = 10.0, playedUpTo = playedUpTo)
}
