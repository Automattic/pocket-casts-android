package au.com.shiftyjelly.pocketcasts.player.view

import android.view.MotionEvent
import au.com.shiftyjelly.pocketcasts.models.entity.BaseEpisode
import com.automattic.eventhorizon.Trackable
import com.automattic.eventhorizon.UpNextSourceType
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.RawValue

/**
 * Tracks the finger while an Up Next episode is dragged, to tell when it is over the now playing row.
 *
 * [androidx.recyclerview.widget.ItemTouchHelper] only reports which rows the dragged row overlaps,
 * so it can't tell "first in the queue" from "on top of the now playing row".
 */
internal class UpNextDragToPlay(
    private val isOverNowPlaying: (x: Float, y: Float) -> Boolean,
    private val onOverNowPlayingChange: (isOver: Boolean) -> Unit,
) {
    private enum class State { Idle, Dragging, OverNowPlaying, Dropped }

    private var state = State.Idle
    private var pointerId = MotionEvent.INVALID_POINTER_ID
    private var x = 0f
    private var y = 0f

    /** Whether the episode was dropped on the now playing row, until [finish] is called. */
    val isDropped get() = state == State.Dropped

    fun start() {
        state = State.Dragging
        updateTarget()
    }

    /** Call with every touch on the list, including the one that starts the drag. */
    fun onTouchEvent(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pointerId = event.getPointerId(0)
                updateFinger(event)
            }

            MotionEvent.ACTION_MOVE -> {
                updateFinger(event)
                updateTarget()
            }

            // The list keeps dragging with another finger when the first one is lifted
            MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(event.actionIndex) == pointerId) {
                pointerId = event.getPointerId(if (event.actionIndex == 0) 1 else 0)
                updateFinger(event)
                updateTarget()
            }

            MotionEvent.ACTION_UP -> {
                updateFinger(event)
                if (state == State.OverNowPlaying && isOverNowPlaying(x, y)) {
                    state = State.Dropped
                } else {
                    cancel()
                }
            }

            MotionEvent.ACTION_CANCEL -> cancel()
        }
    }

    /** Call when the list scrolls, as the now playing row can move under a still finger. */
    fun onListScrolled() {
        updateTarget()
    }

    /** Ends the drag, and returns whether the episode was dropped on the now playing row. */
    fun finish(): Boolean {
        val wasDropped = isDropped
        if (!wasDropped) {
            cancel()
        }
        state = State.Idle
        return wasDropped
    }

    private fun cancel() {
        val wasOver = state == State.OverNowPlaying
        state = State.Idle
        if (wasOver) {
            onOverNowPlayingChange(false)
        }
    }

    private fun updateFinger(event: MotionEvent) {
        val index = event.findPointerIndex(pointerId)
        if (index >= 0) {
            x = event.getX(index)
            y = event.getY(index)
        }
    }

    private fun updateTarget() {
        if (state != State.Dragging && state != State.OverNowPlaying) return

        val newState = if (isOverNowPlaying(x, y)) State.OverNowPlaying else State.Dragging
        if (newState != state) {
            state = newState
            onOverNowPlayingChange(newState == State.OverNowPlaying)
        }
    }
}

/**
 * The Up Next list as it will be once [episode] starts playing, to show it without waiting for the queue to change.
 * The episode that was playing goes to the first position in the queue.
 */
internal fun List<Any>.withNowPlaying(episode: BaseEpisode): List<Any> {
    val nowPlaying = firstOrNull() as? UpNextPlaying ?: return this
    if (nowPlaying.episode.uuid == episode.uuid) return this

    val (queue, others) = drop(1).partition { it is BaseEpisode }
    return buildList {
        add(UpNextPlaying(episode, progressPercent = (episode.playedUpTo / episode.duration).toFloat()))
        addAll(others)
        add(nowPlaying.episode)
        addAll(queue.filterNot { (it as BaseEpisode).uuid == episode.uuid })
    }
}

/**
 * The `up_next_queue_episode_dragged_to_play` event, which isn't in the Event Horizon schema yet. Once it is, replace
 * this with the generated type. Until then this sends the properties typed as the generated type will have them.
 */
@Parcelize
internal data class UpNextQueueEpisodeDraggedToPlayEvent(
    override val analyticsProperties: Map<String, @RawValue Any>,
) : Trackable {
    constructor(source: UpNextSourceType, slots: Long) : this(mapOf("source" to source.toString(), "slots" to slots))

    override val analyticsName get() = "up_next_queue_episode_dragged_to_play"
}
