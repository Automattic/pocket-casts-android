package au.com.shiftyjelly.pocketcasts.component

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import au.com.shiftyjelly.pocketcasts.theme.TvTopBarHeight
import au.com.shiftyjelly.pocketcasts.theme.tvColors
import au.com.shiftyjelly.pocketcasts.theme.tvTypography
import kotlinx.coroutines.flow.first
import timber.log.Timber

@Composable
internal fun TvPodcastGridScaffold(
    itemKeys: List<Any>,
    modifier: Modifier = Modifier,
    title: String? = null,
    horizontalContentPadding: Dp = 42.dp,
    autoFocusFirstItem: Boolean = false,
    restoreFocusTrigger: Int = 0,
    scrollsTopBar: Boolean = false,
    scrollsTitle: Boolean = false,
    titleAction: (@Composable (onMoveDown: () -> Unit) -> Unit)? = null,
    itemContent: @Composable (index: Int, itemModifier: Modifier) -> Unit,
) {
    val titleScrolls = scrollsTopBar || scrollsTitle
    val headerCount = if (title != null && titleScrolls) 1 else 0
    val gridModifier = if (scrollsTopBar) Modifier.scrollAwayTopBar() else Modifier

    val gridState = rememberLazyGridState()
    var lastFocusedKey by rememberSaveable { mutableStateOf<String?>(null) }
    val focusRequesters = remember(itemKeys.size) { List(itemKeys.size) { FocusRequester() } }
    val gridFocusRequester = remember { FocusRequester() }
    // The title action sits at the end of the header, so the tile underneath it is the last one in the first row.
    val moveFocusBelowTitleAction = {
        val index = minOf(GRID_COLUMNS, itemKeys.size) - 1
        if (index >= 0) {
            runCatching { focusRequesters[index].requestFocus() }.onFailure { Timber.e(it, "Failed to request focus") }
        }
    }

    Column(modifier = modifier) {
        if (title != null && !titleScrolls) {
            GridTitle(
                title = title,
                action = titleAction?.let { action -> { action(moveFocusBelowTitleAction) } },
                modifier = Modifier.padding(horizontal = horizontalContentPadding).padding(top = 40.dp),
            )
        }
        ScrollToTopEffect { gridState.scrollToItem(0) }
        if (scrollsTopBar) {
            TopBarScrollReporter(gridState)
        }

        if (autoFocusFirstItem) {
            LaunchedEffect(Unit) {
                snapshotFlow { gridState.layoutInfo.visibleItemsInfo.isNotEmpty() }.first { it }
                runCatching { focusRequesters.firstOrNull()?.requestFocus() }.onFailure { Timber.e(it, "Failed to request focus") }
            }
        }

        var isInitialComposition by remember { mutableStateOf(true) }
        LaunchedEffect(restoreFocusTrigger) {
            // Only restore on an actual trigger change, not when a fresh grid mounts with a
            // non-zero trigger inherited from a hoisted state holder.
            if (isInitialComposition) {
                isInitialComposition = false
            } else {
                runCatching { gridFocusRequester.requestFocus() }.onFailure { Timber.e(it, "Failed to request focus") }
            }
        }

        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(GRID_COLUMNS),
            horizontalArrangement = Arrangement.spacedBy(TvTileSpacing),
            verticalArrangement = Arrangement.spacedBy(TvTileSpacing),
            contentPadding = PaddingValues(
                start = horizontalContentPadding,
                // A scrolling title sits inside the grid and carries its own top padding, so it
                // aligns with the other screens; a fixed title needs a gap above the first row.
                top = if (titleScrolls) 0.dp else 20.dp,
                end = horizontalContentPadding,
                bottom = 32.dp,
            ),
            modifier = gridModifier
                .focusRequester(gridFocusRequester)
                .focusGroup()
                .focusProperties {
                    onEnter = {
                        val visible = gridState.layoutInfo.visibleItemsInfo
                        val target = itemKeys.indexOfFirst { it.toString() == lastFocusedKey }
                            .takeIf { index -> index >= 0 && visible.any { it.index == index + headerCount } }
                            ?: visible.firstOrNull { it.index >= headerCount }?.index?.minus(headerCount)
                        target?.let { runCatching { focusRequesters.getOrNull(it)?.requestFocus() }.onFailure { Timber.e(it, "Failed to request focus") } }
                    }
                },
        ) {
            if (titleScrolls && title != null) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    GridTitle(
                        title = title,
                        action = titleAction?.let { action -> { action(moveFocusBelowTitleAction) } },
                        modifier = Modifier.padding(top = 40.dp),
                    )
                }
            }
            items(
                count = itemKeys.size,
                key = { index -> itemKeys[index] },
            ) { index ->
                itemContent(
                    index,
                    Modifier
                        .focusRequester(focusRequesters[index])
                        .onFocusChanged { focusState ->
                            if (focusState.hasFocus) {
                                lastFocusedKey = itemKeys[index].toString()
                            }
                        },
                )
            }
        }
    }
}

@Composable
private fun GridTitle(
    title: String,
    action: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier,
    ) {
        Text(
            text = title,
            style = MaterialTheme.tvTypography.title2,
            color = MaterialTheme.tvColors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        action?.invoke()
    }
}

private const val GRID_COLUMNS = 6
