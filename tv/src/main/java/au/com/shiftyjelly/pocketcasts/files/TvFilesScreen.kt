package au.com.shiftyjelly.pocketcasts.files

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import au.com.shiftyjelly.pocketcasts.component.LocalOpenNowPlaying
import au.com.shiftyjelly.pocketcasts.component.TvEmptyState
import au.com.shiftyjelly.pocketcasts.component.TvEpisodeActionContext
import au.com.shiftyjelly.pocketcasts.component.TvEpisodeActionsModal
import au.com.shiftyjelly.pocketcasts.component.TvEpisodeListItem
import au.com.shiftyjelly.pocketcasts.component.TvSortButton
import au.com.shiftyjelly.pocketcasts.component.rememberTvEpisodeListFocus
import au.com.shiftyjelly.pocketcasts.compose.loading.LoadingView
import au.com.shiftyjelly.pocketcasts.localization.helper.RelativeDateFormatter
import au.com.shiftyjelly.pocketcasts.models.entity.UserEpisode
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.theme.TvTheme
import au.com.shiftyjelly.pocketcasts.theme.tvColors
import au.com.shiftyjelly.pocketcasts.theme.tvTypography
import java.util.Date
import kotlinx.coroutines.launch
import au.com.shiftyjelly.pocketcasts.localization.R as LR

@Composable
fun TvFilesScreen(
    modifier: Modifier = Modifier,
    viewModel: TvFilesViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val openNowPlaying = LocalOpenNowPlaying.current

    LaunchedEffect(Unit) {
        viewModel.trackFilesShown()
        viewModel.onShown()
    }

    TvFilesContent(
        uiState = uiState,
        onPlayFile = { file ->
            viewModel.play(file)
            openNowPlaying()
        },
        onChangeSortOrder = viewModel::changeSortOrder,
        modifier = modifier,
    )
}

@Composable
private fun TvFilesContent(
    uiState: TvFilesUiState,
    onPlayFile: (UserEpisode) -> Unit,
    onChangeSortOrder: (Settings.CloudSortOrder) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxSize()) {
        when (uiState) {
            is TvFilesUiState.Loading -> {
                LoadingView(color = MaterialTheme.tvColors.textPrimary, modifier = Modifier.fillMaxSize())
            }

            is TvFilesUiState.Empty -> {
                FilesEmpty(modifier = Modifier.fillMaxSize())
            }

            is TvFilesUiState.Loaded -> {
                FilesList(
                    files = uiState.files,
                    sortOrder = uiState.sortOrder,
                    onPlayFile = onPlayFile,
                    onChangeSortOrder = onChangeSortOrder,
                )
            }
        }
    }
}

@Composable
private fun FilesList(
    files: List<UserEpisode>,
    sortOrder: Settings.CloudSortOrder,
    onPlayFile: (UserEpisode) -> Unit,
    onChangeSortOrder: (Settings.CloudSortOrder) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val dateFormatter = remember(context) { RelativeDateFormatter(context) }
    val listState = rememberLazyListState()
    val focus = rememberTvEpisodeListFocus(files, listState, requestInitialFocus = true)
    var actionsFile by remember { mutableStateOf<UserEpisode?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(sortOrder) {
        listState.scrollToItem(0)
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .fillMaxWidth(ROW_WIDTH_FRACTION)
            .padding(start = 42.dp, top = 6.dp),
    ) {
        FilesListHeader(
            sortOrder = sortOrder,
            onChangeSortOrder = onChangeSortOrder,
            onMoveDown = {
                val index = listState.firstVisibleItemIndex.coerceIn(0, files.lastIndex)
                val targetUuid = files[index].uuid
                scope.launch { focus.focusRow(listState, targetUuid = targetUuid, removedUuid = null) }
            },
        )
        Spacer(Modifier.height(12.dp))
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(9.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
            modifier = Modifier.weight(1f),
        ) {
            itemsIndexed(
                items = files,
                key = { _, file -> file.uuid },
            ) { index, file ->
                TvEpisodeListItem(
                    episode = file,
                    dateFormatter = dateFormatter,
                    onClick = { onPlayFile(file) },
                    onOpenActions = {
                        focus.watchForRemoval(files, index)
                        actionsFile = file
                    },
                    episodeFocusRequester = focus.requesterFor(file.uuid),
                )
            }
        }
    }

    actionsFile?.let { file ->
        TvEpisodeActionsModal(
            episode = file,
            actionContext = TvEpisodeActionContext.Files,
            onDismissRequest = { actionsFile = null },
            // Files have no show notes, so the actions list never offers episode details.
            onShowEpisodeDetails = { actionsFile = null },
        )
    }
}

@Composable
private fun FilesListHeader(
    sortOrder: Settings.CloudSortOrder,
    onChangeSortOrder: (Settings.CloudSortOrder) -> Unit,
    onMoveDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth(),
    ) {
        Text(
            text = stringResource(LR.string.profile_navigation_files),
            style = MaterialTheme.tvTypography.title3,
            color = MaterialTheme.tvColors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        TvSortButton(
            selected = sortOrder,
            options = FilesSortOptions,
            label = { it.displayLabel() },
            onSelect = onChangeSortOrder,
            onMoveDown = onMoveDown,
        )
    }
}

@Composable
private fun FilesEmpty(
    modifier: Modifier = Modifier,
) {
    TvEmptyState(
        title = stringResource(LR.string.tv_files_empty_title),
        subtitle = stringResource(LR.string.tv_files_empty_subtitle),
        modifier = modifier,
    )
}

@Composable
@ReadOnlyComposable
private fun Settings.CloudSortOrder.displayLabel(): String = when (this) {
    Settings.CloudSortOrder.A_TO_Z -> stringResource(LR.string.episode_sort_title_a_z)
    Settings.CloudSortOrder.Z_TO_A -> stringResource(LR.string.episode_sort_title_z_a)
    Settings.CloudSortOrder.NEWEST_OLDEST -> stringResource(LR.string.episode_sort_newest_to_oldest)
    Settings.CloudSortOrder.OLDEST_NEWEST -> stringResource(LR.string.episode_sort_oldest_to_newest)
    Settings.CloudSortOrder.SHORT_LONG -> stringResource(LR.string.episode_sort_short_to_long)
    Settings.CloudSortOrder.LONG_SHORT -> stringResource(LR.string.episode_sort_long_to_short)
}

private const val ROW_WIDTH_FRACTION = 0.75f

// Same order as the podcast details episode sort menu.
private val FilesSortOptions = listOf(
    Settings.CloudSortOrder.A_TO_Z,
    Settings.CloudSortOrder.Z_TO_A,
    Settings.CloudSortOrder.NEWEST_OLDEST,
    Settings.CloudSortOrder.OLDEST_NEWEST,
    Settings.CloudSortOrder.SHORT_LONG,
    Settings.CloudSortOrder.LONG_SHORT,
)

@Preview(device = Devices.TV_1080p)
@Composable
private fun TvFilesLoadedPreview() {
    TvTheme {
        Box(modifier = Modifier.background(MaterialTheme.tvColors.backgroundSunken)) {
            TvFilesContent(
                uiState = TvFilesUiState.Loaded(
                    files = List(4) { index ->
                        UserEpisode(
                            uuid = "file-$index",
                            title = "Uploaded file $index with a title that may span multiple lines",
                            duration = 3600.0,
                            playedUpTo = 600.0,
                            publishedDate = Date(0),
                        )
                    },
                    sortOrder = Settings.CloudSortOrder.NEWEST_OLDEST,
                ),
                onPlayFile = {},
                onChangeSortOrder = {},
            )
        }
    }
}

@Preview(device = Devices.TV_1080p)
@Composable
private fun TvFilesEmptyPreview() {
    TvTheme {
        Box(modifier = Modifier.background(MaterialTheme.tvColors.backgroundSunken)) {
            TvFilesContent(
                uiState = TvFilesUiState.Empty,
                onPlayFile = {},
                onChangeSortOrder = {},
            )
        }
    }
}
