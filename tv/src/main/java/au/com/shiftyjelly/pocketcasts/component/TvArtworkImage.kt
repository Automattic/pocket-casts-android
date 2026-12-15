package au.com.shiftyjelly.pocketcasts.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import au.com.shiftyjelly.pocketcasts.models.entity.BaseEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.UserEpisode
import au.com.shiftyjelly.pocketcasts.repositories.images.PocketCastsImageRequestFactory
import au.com.shiftyjelly.pocketcasts.repositories.images.PocketCastsImageRequestFactory.PlaceholderType
import au.com.shiftyjelly.pocketcasts.repositories.images.PodcastImage
import coil3.compose.AsyncImage

@Composable
fun TvArtworkImage(
    model: Any?,
    modifier: Modifier = Modifier,
) {
    val placeholder = remember { ColorPainter(Color.Black.copy(alpha = 0.2f)) }
    AsyncImage(
        model = model,
        placeholder = placeholder,
        error = placeholder,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier,
    )
}

/**
 * The image model to show as an episode's artwork.
 *
 * Uploaded files have no podcast artwork to fall back to, so they always use their own artwork: the embedded
 * artwork, the uploaded artwork, or the coloured placeholder the user picked.
 */
@Composable
fun rememberTvEpisodeArtworkModel(
    episode: BaseEpisode,
    useEpisodeArtwork: Boolean,
): Any? {
    val context = LocalContext.current
    return if (useEpisodeArtwork || episode is UserEpisode) {
        val userEpisode = episode as? UserEpisode
        remember(episode.uuid, userEpisode?.artworkUrl, userEpisode?.tintColorIndex, context) {
            PocketCastsImageRequestFactory(context, placeholderType = PlaceholderType.None)
                .create(episode, useEpisodeArtwork = true)
        }
    } else {
        PodcastImage.getMediumArtworkUrl(episode.podcastOrSubstituteUuid)
    }
}
