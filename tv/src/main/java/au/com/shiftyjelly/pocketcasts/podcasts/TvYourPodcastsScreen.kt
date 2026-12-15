package au.com.shiftyjelly.pocketcasts.podcasts

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import au.com.shiftyjelly.pocketcasts.analytics.SourceView
import au.com.shiftyjelly.pocketcasts.component.TvDetailOverlay
import au.com.shiftyjelly.pocketcasts.component.TvEmptyState
import au.com.shiftyjelly.pocketcasts.component.TvFolderCard
import au.com.shiftyjelly.pocketcasts.component.TvPodcastGridScaffold
import au.com.shiftyjelly.pocketcasts.component.TvPodcastTile
import au.com.shiftyjelly.pocketcasts.component.tvFocusInactiveWhen
import au.com.shiftyjelly.pocketcasts.compose.loading.LoadingView
import au.com.shiftyjelly.pocketcasts.models.entity.Folder
import au.com.shiftyjelly.pocketcasts.models.entity.Podcast
import au.com.shiftyjelly.pocketcasts.models.to.FolderItem
import au.com.shiftyjelly.pocketcasts.models.type.PodcastsSortType
import au.com.shiftyjelly.pocketcasts.repositories.images.PodcastImage
import au.com.shiftyjelly.pocketcasts.theme.TvTheme
import au.com.shiftyjelly.pocketcasts.theme.TvTopBarHeight
import au.com.shiftyjelly.pocketcasts.theme.tvColors
import java.util.Date
import kotlinx.coroutines.launch
import au.com.shiftyjelly.pocketcasts.localization.R as LR

@Composable
fun TvYourPodcastsScreen(
    onNavigateToHome: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TvYourPodcastsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var openedFolder by rememberSaveable(stateSaver = OpenedFolderSaver) { mutableStateOf<OpenedFolder?>(null) }
    var openedPodcastUuid by rememberSaveable { mutableStateOf<String?>(null) }
    var gridRestoreTrigger by remember { mutableIntStateOf(0) }
    var folderRestoreTrigger by remember { mutableIntStateOf(0) }
    var podcastsListShownTracked by rememberSaveable { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(uiState) {
        if (!podcastsListShownTracked) {
            when (val state = uiState) {
                is TvYourPodcastsUiState.Loaded -> {
                    viewModel.trackPodcastsListShown(state.items)
                    podcastsListShownTracked = true
                }

                is TvYourPodcastsUiState.Empty -> {
                    viewModel.trackPodcastsListShown(emptyList())
                    podcastsListShownTracked = true
                }

                is TvYourPodcastsUiState.Loading -> Unit
            }
        }
    }

    val podcastUuid = openedPodcastUuid
    val folder = openedFolder
    Box(modifier = modifier.fillMaxSize()) {
        TvYourPodcastsContent(
            uiState = uiState,
            onNavigateToHome = {
                viewModel.trackDiscoverButtonTapped()
                onNavigateToHome()
            },
            onOpenFolder = {
                viewModel.trackFolderTapped()
                openedFolder = OpenedFolder(it.uuid, it.name, it.podcastsSortType)
            },
            onOpenPodcast = {
                viewModel.trackPodcastTapped()
                openedPodcastUuid = it
            },
            onChangeSortType = viewModel::changeSortType,
            modifier = Modifier
                .fillMaxSize()
                .tvFocusInactiveWhen(folder != null || podcastUuid != null),
            restoreFocusTrigger = gridRestoreTrigger,
        )
        TvDetailOverlay(
            target = folder,
            onBack = { openedFolder = null },
            modifier = Modifier.tvFocusInactiveWhen(podcastUuid != null),
            onHide = { gridRestoreTrigger++ },
        ) { openFolder ->
            TvFolderDetailScreen(
                folderUuid = openFolder.uuid,
                folderName = openFolder.name,
                sortType = openFolder.sortType,
                onChangeSortType = { sortType ->
                    coroutineScope.launch {
                        viewModel.changeFolderSortType(openFolder.uuid, sortType)
                        if (openedFolder?.uuid == openFolder.uuid) {
                            openedFolder = openFolder.copy(sortType = sortType)
                        }
                    }
                },
                getFolderPodcasts = viewModel::folderPodcasts,
                onOpenPodcast = { openedPodcastUuid = it },
                onFolderImpression = { podcastCount -> viewModel.trackFolderShown(podcastCount, openFolder.sortType) },
                onClose = { openedFolder = null },
                restoreFocusTrigger = folderRestoreTrigger,
            )
        }
        TvDetailOverlay(
            target = podcastUuid,
            onBack = { openedPodcastUuid = null },
            onHide = { if (openedFolder != null) folderRestoreTrigger++ else gridRestoreTrigger++ },
        ) { uuid ->
            TvPodcastDetailsScreen(
                podcastUuid = uuid,
                source = SourceView.PODCAST_LIST,
                onClose = { openedPodcastUuid = null },
            )
        }
    }
}

private data class OpenedFolder(val uuid: String, val name: String, val sortType: PodcastsSortType)

private val OpenedFolderSaver = listSaver<OpenedFolder?, String>(
    save = { folder -> folder?.let { listOf(it.uuid, it.name, it.sortType.name) }.orEmpty() },
    restore = { saved ->
        saved.takeIf { it.size == 3 }?.let { (uuid, name, sortType) ->
            PodcastsSortType.entries.firstOrNull { it.name == sortType }?.let { OpenedFolder(uuid, name, it) }
        }
    },
)

@Composable
private fun TvYourPodcastsContent(
    uiState: TvYourPodcastsUiState,
    onNavigateToHome: () -> Unit,
    onOpenFolder: (Folder) -> Unit,
    onOpenPodcast: (String) -> Unit,
    onChangeSortType: (PodcastsSortType) -> Unit,
    modifier: Modifier = Modifier,
    restoreFocusTrigger: Int = 0,
) {
    AnimatedContent(
        targetState = uiState,
        transitionSpec = { fadeIn(tween(durationMillis = 300)) togetherWith fadeOut(tween(durationMillis = 300)) },
        contentKey = { state ->
            when (state) {
                is TvYourPodcastsUiState.Loading -> "loading"
                is TvYourPodcastsUiState.Empty -> "empty"
                is TvYourPodcastsUiState.Loaded -> "content"
            }
        },
        label = "TvYourPodcastsContent",
        modifier = modifier,
    ) { state ->
        when (state) {
            is TvYourPodcastsUiState.Loading -> LoadingView(
                color = MaterialTheme.tvColors.textPrimary,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = TvTopBarHeight),
            )

            is TvYourPodcastsUiState.Empty -> TvEmptyState(
                title = stringResource(LR.string.tv_your_podcasts_empty_title),
                subtitle = stringResource(LR.string.tv_your_podcasts_empty_subtitle),
                actionLabel = stringResource(LR.string.tv_your_podcasts_empty_action_title),
                onAction = onNavigateToHome,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = TvTopBarHeight),
            )

            is TvYourPodcastsUiState.Loaded -> TvYourPodcastsGrid(
                items = state.items,
                sortType = state.sortType,
                onOpenFolder = onOpenFolder,
                onOpenPodcast = onOpenPodcast,
                onChangeSortType = onChangeSortType,
                modifier = Modifier.fillMaxSize(),
                restoreFocusTrigger = restoreFocusTrigger,
            )
        }
    }
}

@Composable
private fun TvYourPodcastsGrid(
    items: List<FolderItem>,
    sortType: PodcastsSortType,
    onOpenFolder: (Folder) -> Unit,
    onOpenPodcast: (String) -> Unit,
    onChangeSortType: (PodcastsSortType) -> Unit,
    modifier: Modifier = Modifier,
    restoreFocusTrigger: Int = 0,
) {
    TvPodcastGridScaffold(
        title = stringResource(LR.string.tv_tab_your_podcasts),
        itemKeys = items.map(FolderItem::uuid),
        modifier = modifier,
        restoreFocusTrigger = restoreFocusTrigger,
        scrollsTopBar = true,
        titleAction = { onMoveDown ->
            TvPodcastsSortButton(
                selected = sortType,
                onSelect = onChangeSortType,
                onMoveDown = onMoveDown,
            )
        },
    ) { index, itemModifier ->
        when (val item = items[index]) {
            is FolderItem.Podcast -> TvPodcastTile(
                artworkUrl = PodcastImage.getMediumArtworkUrl(item.podcast.uuid),
                podcastTitle = item.podcast.title,
                onClick = { onOpenPodcast(item.podcast.uuid) },
                imageModifier = Modifier.fillMaxWidth(),
                modifier = itemModifier,
            )

            is FolderItem.Folder -> TvFolderCard(
                folder = item.folder,
                coverUrls = item.podcasts.take(FOLDER_COVER_COUNT).map { PodcastImage.getMediumArtworkUrl(it.uuid) },
                onClick = { onOpenFolder(item.folder) },
                modifier = itemModifier,
            )
        }
    }
}

private const val FOLDER_COVER_COUNT = 4

@Preview(device = Devices.TV_1080p)
@Composable
private fun TvYourPodcastsGridPreview() {
    TvTheme {
        Box(modifier = Modifier.background(MaterialTheme.tvColors.backgroundSunken)) {
            TvYourPodcastsContent(
                uiState = TvYourPodcastsUiState.Loaded(
                    items = buildList {
                        add(
                            FolderItem.Folder(
                                folder = Folder(
                                    uuid = "folder",
                                    name = "Tech & Science",
                                    color = 3,
                                    addedDate = Date(0),
                                    sortPosition = 0,
                                    podcastsSortType = PodcastsSortType.NAME_A_TO_Z,
                                    deleted = false,
                                    syncModified = 0,
                                ),
                                podcasts = List(4) { index -> Podcast(uuid = "cover-$index") },
                            ),
                        )
                        repeat(11) { index ->
                            add(FolderItem.Podcast(Podcast(uuid = "podcast-$index", title = "Podcast $index")))
                        }
                    },
                    sortType = PodcastsSortType.NAME_A_TO_Z,
                ),
                onNavigateToHome = {},
                onOpenFolder = {},
                onOpenPodcast = {},
                onChangeSortType = {},
            )
        }
    }
}

@Preview(device = Devices.TV_1080p)
@Composable
private fun TvYourPodcastsEmptyPreview() {
    TvTheme {
        Box(modifier = Modifier.background(MaterialTheme.tvColors.backgroundSunken)) {
            TvYourPodcastsContent(
                uiState = TvYourPodcastsUiState.Empty,
                onNavigateToHome = {},
                onOpenFolder = {},
                onOpenPodcast = {},
                onChangeSortType = {},
            )
        }
    }
}
