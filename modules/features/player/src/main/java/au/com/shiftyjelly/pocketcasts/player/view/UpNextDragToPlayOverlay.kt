package au.com.shiftyjelly.pocketcasts.player.view

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import androidx.core.graphics.ColorUtils
import androidx.core.view.doOnPreDraw
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import au.com.shiftyjelly.pocketcasts.models.entity.BaseEpisode
import au.com.shiftyjelly.pocketcasts.player.databinding.ViewUpNextDragToPlayBinding
import au.com.shiftyjelly.pocketcasts.ui.theme.Theme
import au.com.shiftyjelly.pocketcasts.ui.theme.ThemeColor
import au.com.shiftyjelly.pocketcasts.utils.extensions.dpToPx

/**
 * Morphs the dragged episode into a raised card while it is held over the now playing row, to say that letting go
 * plays it. The now playing row is pushed out underneath. The card then either turns back into the dragged row,
 * or settles into the now playing row.
 */
internal class UpNextDragToPlayOverlay(
    private val binding: ViewUpNextDragToPlayBinding,
    theme: Theme.ThemeType,
) {
    /** An Up Next row, with the views that the card's views turn into. */
    class Row(val root: View, val background: View, val artwork: View, val image: ImageView, val title: View)

    private val context get() = binding.root.context
    private val cardOutset = 8.dpToPx(context)
    private val pushDistance = 48.dpToPx(context).toFloat()
    private val cardElevation = binding.background.elevation
    private val imageElevation = 2.dpToPx(context).toFloat()

    private var draggedRow: Row? = null
    private var nowPlayingRow: Row? = null
    private var isSettling = false

    // 0 is the row that the card comes from or goes to, and 1 is the raised card
    private var progress = 0f
    private var animator: ValueAnimator? = null

    init {
        binding.background.background = GradientDrawable().apply {
            cornerRadius = 8.dpToPx(context).toFloat()
            // Opaque, as some themes have a translucent now playing row
            setColor(ColorUtils.compositeColors(ChapterProgressBar.backgroundColor(theme), ThemeColor.primaryUi01(theme)))
        }
        listOf(binding.background, binding.imageCardView).forEach { view ->
            view.pivotX = 0f
            view.pivotY = 0f
        }
    }

    fun show(episode: BaseEpisode, draggedRow: Row, nowPlayingRow: Row) {
        val isReturning = binding.root.isVisible && !isSettling &&
            this.draggedRow?.root === draggedRow.root && this.nowPlayingRow?.root === nowPlayingRow.root
        if (!isReturning) {
            reset()
            this.draggedRow = draggedRow
            this.nowPlayingRow = nowPlayingRow
            // Already loaded in the row, so it doesn't flash a placeholder
            binding.image.setImageDrawable(draggedRow.image.drawable?.run { constantState?.newDrawable() ?: this })
            binding.title.text = episode.title
            binding.card.updateLayoutParams { height = nowPlayingRow.background.height + 2 * cardOutset }
        }

        if (isReturning) {
            animateTo(1f, ENTER_DURATION_MS, OvershootInterpolator(ENTER_TENSION))
        } else {
            // The card needs a layout before its views can be placed over the row
            binding.root.isInvisible = true
            binding.root.doOnPreDraw {
                if (this.draggedRow === draggedRow) {
                    binding.root.isVisible = true
                    animateTo(1f, ENTER_DURATION_MS, OvershootInterpolator(ENTER_TENSION))
                }
            }
        }
    }

    /** Turns the card back into the dragged row, wherever that is by now. */
    fun hide() {
        if (binding.root.isVisible && !isSettling) {
            animateTo(0f, LEAVE_DURATION_MS, DecelerateInterpolator(), onEnd = ::reset)
        } else {
            reset()
        }
    }

    /** Lands the card on [nowPlayingRow], which now shows the dropped episode. */
    fun settle(nowPlayingRow: Row?) {
        val isShown = binding.root.isVisible
        restoreRows()
        if (isShown && nowPlayingRow != null) {
            draggedRow = null
            this.nowPlayingRow = nowPlayingRow
            isSettling = true
            // The card's own title lands in its place
            nowPlayingRow.title.alpha = 0f
            binding.title.updatePadding(right = (binding.title.width - nowPlayingRow.title.width).coerceAtLeast(0))
            animateTo(0f, SETTLE_DURATION_MS, FastOutSlowInInterpolator(), onEnd = ::reset)
        } else {
            reset()
        }
    }

    /**
     * Keeps the card on the rows as they move. Call after the list draws, as that's when
     * [androidx.recyclerview.widget.ItemTouchHelper] moves the dragged row.
     */
    fun updatePosition() {
        if (binding.root.isVisible) {
            update()
        }
    }

    /** Removes the card at once, and leaves the rows as they were. */
    fun reset() {
        animator?.cancel()
        animator = null
        restoreRows()
        draggedRow = null
        nowPlayingRow = null
        isSettling = false
        progress = 0f
        binding.title.updatePadding(right = 0)
        binding.root.isVisible = false
    }

    private fun restoreRows() {
        draggedRow?.root?.alpha = 1f
        nowPlayingRow?.title?.alpha = 1f
        nowPlayingRow?.root?.run {
            alpha = 1f
            scaleX = 1f
            scaleY = 1f
            translationY = 0f
            translationZ = 0f
        }
    }

    private fun animateTo(target: Float, durationMs: Long, interpolator: TimeInterpolator, onEnd: () -> Unit = {}) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(progress, target).apply {
            duration = durationMs
            this.interpolator = interpolator
            addUpdateListener {
                progress = it.animatedValue as Float
                update()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var isCancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    isCancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!isCancelled) onEnd()
                }
            })
            start()
        }
        update()
    }

    private fun update() {
        val nowPlayingRow = nowPlayingRow ?: return
        val origin = if (isSettling) nowPlayingRow else draggedRow ?: return
        val list = nowPlayingRow.root.parent as? View ?: return

        // Not the row's current position, as it's pushed out
        val card = binding.card
        card.translationY = (nowPlayingRow.root.top + nowPlayingRow.background.top - cardOutset).toFloat()

        morph(binding.background, origin.background.boundsIn(list))
        morph(binding.imageCardView, origin.artwork.boundsIn(list))
        val titleBounds = origin.title.boundsIn(list)
        binding.title.translationX = lerp(titleBounds.left - card.x - binding.title.left, 0f, progress)
        binding.title.translationY = lerp(titleBounds.top - card.y - binding.title.top, 0f, progress)

        // Swaps with the dragged row while they are nearly in the same place
        val visibility = fraction(progress, 0f, if (isSettling) 1f else 0.1f)
        binding.background.alpha = visibility
        val contentVisibility = if (isSettling) 1f else visibility
        binding.title.alpha = contentVisibility
        binding.imageCardView.alpha = contentVisibility
        val lift = if (isSettling) visibility else 1f
        binding.background.elevation = cardElevation * lift
        binding.imageCardView.elevation = cardElevation * lift + imageElevation

        val cue = fraction(progress, 0.5f, 1f)
        binding.release.alpha = cue
        binding.release.translationY = -binding.release.height * (1 - cue) / 2
        binding.imageScrim.alpha = cue
        binding.playIcon.alpha = cue
        binding.playIcon.scaleX = progress
        binding.playIcon.scaleY = progress

        if (!isSettling) {
            // Stays under the card until that is opaque, so the now playing row doesn't show through both
            origin.root.alpha = if (visibility < 1f) 1f else 0f
            nowPlayingRow.root.run {
                alpha = 1 - fraction(progress, 0.3f, 1f)
                scaleX = lerp(1f, PUSHED_SCALE, progress)
                scaleY = lerp(1f, PUSHED_SCALE, progress)
                translationY = pushDistance * progress
            }
        }
    }

    private fun morph(view: View, origin: RectF) {
        view.translationX = lerp(origin.left - binding.card.x - view.left, 0f, progress)
        view.translationY = lerp(origin.top - binding.card.y - view.top, 0f, progress)
        view.scaleX = lerp(origin.width() / view.width, 1f, progress)
        view.scaleY = lerp(origin.height() / view.height, 1f, progress)
    }

    private fun View.boundsIn(ancestor: View): RectF {
        var left = 0f
        var top = 0f
        var view: View? = this
        while (view != null && view !== ancestor) {
            left += view.x
            top += view.y
            view = view.parent as? View
        }
        return RectF(left, top, left + width, top + height)
    }

    private fun lerp(start: Float, end: Float, fraction: Float) = start + (end - start) * fraction

    private fun fraction(value: Float, start: Float, end: Float) = ((value - start) / (end - start)).coerceIn(0f, 1f)

    private companion object {
        const val ENTER_DURATION_MS = 400L
        const val ENTER_TENSION = 1.6f
        const val LEAVE_DURATION_MS = 220L
        const val SETTLE_DURATION_MS = 300L
        const val PUSHED_SCALE = 0.85f
    }
}
