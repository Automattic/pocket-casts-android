package au.com.shiftyjelly.pocketcasts.podcasts

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import au.com.shiftyjelly.pocketcasts.component.TvSortButton
import au.com.shiftyjelly.pocketcasts.models.type.PodcastsSortType

/** Sort button for a grid of podcasts and folders, offering the same orders as the phone app. */
@Composable
internal fun TvPodcastsSortButton(
    selected: PodcastsSortType,
    onSelect: (PodcastsSortType) -> Unit,
    onMoveDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TvSortButton(
        selected = selected,
        options = PodcastsSortType.entries,
        label = { stringResource(it.labelId) },
        onSelect = onSelect,
        onMoveDown = onMoveDown,
        modifier = modifier,
    )
}
