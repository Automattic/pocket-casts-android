package au.com.shiftyjelly.pocketcasts.player.view.shelf

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.Icon
import androidx.compose.material.LocalRippleConfiguration
import androidx.compose.material.MaterialTheme
import androidx.compose.material.RippleConfiguration
import androidx.compose.material.RippleDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import au.com.shiftyjelly.pocketcasts.compose.AppTheme
import au.com.shiftyjelly.pocketcasts.compose.components.TextH40
import au.com.shiftyjelly.pocketcasts.compose.components.TextH50
import au.com.shiftyjelly.pocketcasts.compose.preview.ThemePreviewParameterProvider
import au.com.shiftyjelly.pocketcasts.compose.theme
import au.com.shiftyjelly.pocketcasts.models.entity.BaseEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.models.entity.UserEpisode
import au.com.shiftyjelly.pocketcasts.preferences.model.ShelfItem
import au.com.shiftyjelly.pocketcasts.ui.theme.Theme
import java.util.Date
import au.com.shiftyjelly.pocketcasts.images.R as IR
import au.com.shiftyjelly.pocketcasts.localization.R as LR

@OptIn(ExperimentalMaterialApi::class)
@Composable
fun ShelfItemRow(
    episode: BaseEpisode?,
    item: ShelfItem,
    modifier: Modifier = Modifier,
    isEditable: Boolean = true,
    isTranscriptAvailable: Boolean = false,
    isEpisodeChatAvailable: Boolean = false,
    isVideoEnabled: Boolean = true,
    @StringRes badgeTextId: Int? = null,
    dragHandleModifier: Modifier = Modifier,
    onClick: ((ShelfItem, Boolean) -> Unit)? = null,
) {
    val subtitleResId = item.subtitleId(episode)
    val isEnabled = when (item) {
        ShelfItem.Transcript -> isTranscriptAvailable
        ShelfItem.EpisodeChat -> isEpisodeChatAvailable
        else -> true
    }
    val showVideoToggleLabel = item == ShelfItem.StreamSelector && !isEditable
    val titleResId = if (showVideoToggleLabel) {
        if (isVideoEnabled) LR.string.player_action_hide_video else LR.string.player_action_show_video
    } else {
        item.titleId(episode)
    }
    val iconResId = if (showVideoToggleLabel) {
        if (isVideoEnabled) IR.drawable.ic_video_off else IR.drawable.ic_video_on
    } else {
        item.iconId(episode)
    }
    CompositionLocalProvider(
        LocalRippleConfiguration provides if (isEditable) {
            null
        } else {
            RippleConfiguration(
                color = Color.White,
                rippleAlpha = RippleDefaults.rippleAlpha(Color.White, true),
            )
        },
    ) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .alpha(if (isEnabled || isEditable) 1f else 0.4f)
                .clickable { onClick?.invoke(item, isEnabled) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(iconResId),
                contentDescription = null,
                modifier = Modifier
                    .padding(start = 16.dp)
                    .size(24.dp),
                tint = MaterialTheme.theme.colors.playerContrast02,
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 24.dp, vertical = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextH40(
                        text = stringResource(titleResId),
                        color = MaterialTheme.theme.colors.playerContrast01,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (badgeTextId != null) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Badge(text = stringResource(badgeTextId))
                    }
                }
                if (isEditable && subtitleResId != null) {
                    TextH50(
                        text = stringResource(subtitleResId),
                        color = MaterialTheme.theme.colors.playerContrast03,
                    )
                }
            }
            if (isEditable) {
                Icon(
                    painter = painterResource(IR.drawable.ic_reorder),
                    contentDescription = stringResource(LR.string.rearrange_actions),
                    modifier = dragHandleModifier
                        .padding(start = 8.dp, top = 12.dp, end = 16.dp, bottom = 12.dp)
                        .size(24.dp),
                    tint = MaterialTheme.theme.colors.playerContrast02,
                )
            }
        }
    }
}

@Composable
private fun Badge(text: String) {
    Text(
        text = text,
        color = MaterialTheme.theme.colors.playerContrast01,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .background(
                color = MaterialTheme.theme.colors.playerContrast05,
                shape = RoundedCornerShape(4.dp),
            )
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Preview
@Composable
private fun ShelfItemWithoutSubtitlePreview(
    @PreviewParameter(ThemePreviewParameterProvider::class) themeType: Theme.ThemeType,
) {
    AppTheme(themeType) {
        ShelfItemRow(
            episode = PodcastEpisode(
                title = "Podcast Episode",
                uuid = "",
                publishedDate = Date(),
            ),
            item = ShelfItem.Star,
            onClick = { _, _ -> },
        )
    }
}

@Preview
@Composable
private fun ShelfItemWithBadgePreview(
    @PreviewParameter(ThemePreviewParameterProvider::class) themeType: Theme.ThemeType,
) {
    AppTheme(themeType) {
        ShelfItemRow(
            episode = PodcastEpisode(
                title = "Podcast Episode",
                uuid = "",
                publishedDate = Date(),
            ),
            item = ShelfItem.EpisodeChat,
            isEditable = false,
            badgeTextId = LR.string.episode_chat_beta_badge,
            onClick = { _, _ -> },
        )
    }
}

@Preview
@Composable
private fun ShelfItemWithSubtitlePreview(
    @PreviewParameter(ThemePreviewParameterProvider::class) themeType: Theme.ThemeType,
) {
    AppTheme(themeType) {
        ShelfItemRow(
            episode = UserEpisode(
                title = "User Episode",
                uuid = "",
                publishedDate = Date(),
            ),
            item = ShelfItem.Star,
            onClick = { _, _ -> },
        )
    }
}
