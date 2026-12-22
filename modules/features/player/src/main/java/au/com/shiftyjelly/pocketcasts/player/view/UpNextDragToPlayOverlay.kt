package au.com.shiftyjelly.pocketcasts.player.view

import android.view.View
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import au.com.shiftyjelly.pocketcasts.models.entity.BaseEpisode
import au.com.shiftyjelly.pocketcasts.player.databinding.ViewUpNextDragToPlayBinding
import au.com.shiftyjelly.pocketcasts.repositories.images.PocketCastsImageRequestFactory
import au.com.shiftyjelly.pocketcasts.repositories.images.loadInto
import au.com.shiftyjelly.pocketcasts.ui.theme.Theme

/**
 * Covers the now playing row while an episode is held over it, to say that letting go plays that episode.
 */
internal class UpNextDragToPlayOverlay(
    private val binding: ViewUpNextDragToPlayBinding,
    private val imageRequestFactory: PocketCastsImageRequestFactory,
    theme: Theme.ThemeType,
) {
    private var nowPlayingRow: View? = null

    init {
        binding.background.theme = theme
    }

    fun show(episode: BaseEpisode, nowPlayingRow: View, useEpisodeArtwork: Boolean) {
        this.nowPlayingRow = nowPlayingRow
        imageRequestFactory.create(episode, useEpisodeArtwork).loadInto(binding.image)
        binding.title.text = episode.title

        val root = binding.root
        root.updateLayoutParams { height = nowPlayingRow.height }
        updatePosition()
        root.animate().cancel()
        if (!root.isVisible) {
            root.alpha = 0f
            root.isVisible = true
        }
        root.animate().alpha(1f).setDuration(UP_NEXT_DRAG_TO_PLAY_FADE_MS)
    }

    fun hide() {
        val root = binding.root
        root.animate().cancel()
        root.animate().alpha(0f).setDuration(UP_NEXT_DRAG_TO_PLAY_FADE_MS).withEndAction {
            root.isVisible = false
            nowPlayingRow = null
        }
    }

    /** Keeps the overlay on the now playing row when the list scrolls. */
    fun updatePosition() {
        nowPlayingRow?.takeIf(View::isAttachedToWindow)?.let { row ->
            binding.root.translationY = row.y
        }
    }
}

internal const val UP_NEXT_DRAG_TO_PLAY_FADE_MS = 150L
