package au.com.shiftyjelly.pocketcasts.widget.ui

import android.graphics.Bitmap
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.cornerRadius
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.wrapContentSize
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import au.com.shiftyjelly.pocketcasts.repositories.images.PocketCastsImageRequestFactory
import au.com.shiftyjelly.pocketcasts.widget.R
import au.com.shiftyjelly.pocketcasts.widget.action.OpenPocketCastsAction
import au.com.shiftyjelly.pocketcasts.widget.action.PausePlaybackAction
import au.com.shiftyjelly.pocketcasts.widget.action.ResumePlaybackAction
import au.com.shiftyjelly.pocketcasts.widget.action.SkipBackAction
import au.com.shiftyjelly.pocketcasts.widget.action.SkipForwardAction
import au.com.shiftyjelly.pocketcasts.widget.data.ClassicPlayerWidgetState
import au.com.shiftyjelly.pocketcasts.widget.data.LocalSource
import au.com.shiftyjelly.pocketcasts.widget.data.PlayerWidgetEpisode
import coil3.imageLoader
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ClassicPlayer(state: ClassicPlayerWidgetState) {
    WidgetTheme(state.useDynamicColors) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = GlanceModifier
                .height(72.dp)
                .fillMaxWidth(),
        ) {
            BackgroundSurface(state.useDynamicColors)
            if (state.episode != null) {
                Content(state)
            } else {
                NoContent(state.useDynamicColors)
            }
        }
    }
}

@Composable
private fun BackgroundSurface(
    useDynamicColors: Boolean,
) {
    AndroidRemoteViews(
        remoteViews = RemoteViews(
            LocalContext.current.packageName,
            if (useDynamicColors) R.layout.classic_surface_dynamic else R.layout.classic_surface_default,
        ),
        modifier = GlanceModifier.fillMaxSize(),
    )
}

@Composable
private fun Content(
    state: ClassicPlayerWidgetState,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = GlanceModifier.fillMaxSize(),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = GlanceModifier
                .size(72.dp)
                .clickable(OpenPocketCastsAction.action())
                .semantics { contentDescription = "${state.episode?.title}. Open Pocket Casts" },
        ) {
            Cover(episode = state.episode, useEpisodeArtwork = state.useEpisodeArtwork)
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = GlanceModifier
                .fillMaxHeight()
                .defaultWeight()
                .clickable(SkipBackAction.action(LocalSource.current))
                .semantics { contentDescription = "Skip back ${state.skipBackwardSeconds} seconds" },
        ) {
            SkipLabel(
                seconds = state.skipBackwardSeconds,
                useDynamicColors = state.useDynamicColors,
                modifier = GlanceModifier.padding(top = 4.dp, start = 2.dp),
            )
            ControlIcon(
                iconRes = R.drawable.widget_classic_skip_backward,
                useDynamicColors = state.useDynamicColors,
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = GlanceModifier
                .fillMaxHeight()
                .defaultWeight()
                .clickable(if (state.isPlaying) PausePlaybackAction.action(LocalSource.current) else ResumePlaybackAction.action(LocalSource.current))
                .semantics { contentDescription = if (state.isPlaying) "Pause" else "Play" },
        ) {
            ControlIcon(
                iconRes = if (state.isPlaying) R.drawable.widget_classic_pause else R.drawable.widget_classic_play,
                useDynamicColors = state.useDynamicColors,
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = GlanceModifier
                .fillMaxHeight()
                .defaultWeight()
                .clickable(SkipForwardAction.action(LocalSource.current))
                .semantics { contentDescription = "Skip forward ${state.skipForwardSeconds} seconds" },
        ) {
            SkipLabel(
                seconds = state.skipForwardSeconds,
                useDynamicColors = state.useDynamicColors,
                modifier = GlanceModifier.padding(top = 4.dp, end = 2.dp),
            )
            ControlIcon(
                iconRes = R.drawable.widget_classic_skip_forward,
                useDynamicColors = state.useDynamicColors,
            )
        }
    }
}

@Composable
private fun ControlIcon(
    @DrawableRes iconRes: Int,
    useDynamicColors: Boolean,
) {
    if (useDynamicColors) {
        // Glance tints from its own colour set, which doesn't always match the Material theme the bar
        // uses, so the icon is drawn from the same theme as the bar.
        val remoteViews = RemoteViews(LocalContext.current.packageName, R.layout.classic_control_icon_dynamic).apply {
            setImageViewResource(R.id.classicControlIcon, iconRes)
        }
        AndroidRemoteViews(
            remoteViews = remoteViews,
            modifier = GlanceModifier.wrapContentSize(),
        )
    } else {
        Image(
            provider = ImageProvider(iconRes),
            colorFilter = ColorFilter.tint(LocalWidgetTheme.current.iconClassic),
            contentDescription = null,
        )
    }
}

@Composable
private fun SkipLabel(
    seconds: Int,
    useDynamicColors: Boolean,
    modifier: GlanceModifier = GlanceModifier,
) {
    if (useDynamicColors) {
        // The shared dynamic text layouts use a colour meant for the other widgets' backgrounds,
        // so the Classic widget has its own that matches its bar's colorPrimaryContainer.
        val remoteViews = RemoteViews(LocalContext.current.packageName, R.layout.classic_skip_label_dynamic).apply {
            setTextViewText(R.id.nonScalingText, seconds.toString())
            setTextViewTextSize(R.id.nonScalingText, TypedValue.COMPLEX_UNIT_DIP, SkipLabelTextSize.value)
        }
        AndroidRemoteViews(
            remoteViews = remoteViews,
            modifier = modifier.wrapContentSize(),
        )
    } else {
        NonScalingText(
            text = seconds.toString(),
            textSize = SkipLabelTextSize,
            useDynamicColors = false,
            nonDynamicTextColor = Color.White,
            modifier = modifier,
        )
    }
}

private val SkipLabelTextSize = 12.dp

@Composable
private fun Cover(
    episode: PlayerWidgetEpisode?,
    useEpisodeArtwork: Boolean,
) {
    var episodeBitmap by remember(episode?.uuid, useEpisodeArtwork) {
        mutableStateOf<Bitmap?>(null)
    }

    if (episode != null) {
        val context = LocalContext.current
        LaunchedEffect(episode.uuid, useEpisodeArtwork) {
            val requestFactory = PocketCastsImageRequestFactory(
                context,
                // Before Android 12 widgets can't clip views, so round the bitmap itself.
                cornerRadius = if (isSystemCornerRadiusSupported) 0 else CoverCornerRadius.value.toInt(),
            ).smallSize()
            val request = requestFactory.create(episode.toBaseEpisode(), useEpisodeArtwork)
            val image = context.imageLoader.execute(request).image
            episodeBitmap = withContext(Dispatchers.Default) { image?.toBitmap() }
        }
    }

    val bitmap = episodeBitmap
    if (bitmap != null) {
        Box(
            modifier = GlanceModifier
                .size(72.dp)
                .padding(8.dp),
        ) {
            Image(
                provider = ImageProvider(bitmap),
                contentDescription = null,
                modifier = GlanceModifier
                    .fillMaxSize()
                    .applyIf(isSystemCornerRadiusSupported) { it.cornerRadius(CoverCornerRadius) },
            )
        }
    }
}

private val CoverCornerRadius = 6.dp

@Composable
private fun NoContent(
    useDynamicColors: Boolean,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = GlanceModifier
            .fillMaxSize()
            .clickable(OpenPocketCastsAction.action()),
    ) {
        AndroidRemoteViews(
            remoteViews = RemoteViews(
                LocalContext.current.packageName,
                if (useDynamicColors) R.layout.classic_no_content_dynamic else R.layout.classic_no_content_default,
            ),
            modifier = GlanceModifier.wrapContentSize(),
        )
    }
}
