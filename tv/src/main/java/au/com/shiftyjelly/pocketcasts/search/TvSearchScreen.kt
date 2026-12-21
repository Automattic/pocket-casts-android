package au.com.shiftyjelly.pocketcasts.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import au.com.shiftyjelly.pocketcasts.analytics.SourceView
import au.com.shiftyjelly.pocketcasts.component.LocalOpenNowPlaying
import au.com.shiftyjelly.pocketcasts.component.LocalTopBarScrollState
import au.com.shiftyjelly.pocketcasts.component.LocalTvToastHostState
import au.com.shiftyjelly.pocketcasts.component.ScrollToTopEffect
import au.com.shiftyjelly.pocketcasts.component.TopBarScrollReporter
import au.com.shiftyjelly.pocketcasts.component.TvCategoryTile
import au.com.shiftyjelly.pocketcasts.component.TvDetailOverlay
import au.com.shiftyjelly.pocketcasts.component.TvEmptyState
import au.com.shiftyjelly.pocketcasts.component.TvEpisodeActionContext
import au.com.shiftyjelly.pocketcasts.component.TvEpisodeActionsModal
import au.com.shiftyjelly.pocketcasts.component.TvEpisodeInfoModal
import au.com.shiftyjelly.pocketcasts.component.TvFolderCard
import au.com.shiftyjelly.pocketcasts.component.TvPodcastGridScaffold
import au.com.shiftyjelly.pocketcasts.component.TvPodcastTile
import au.com.shiftyjelly.pocketcasts.component.TvPodcastTileDefaults
import au.com.shiftyjelly.pocketcasts.component.TvRow
import au.com.shiftyjelly.pocketcasts.component.TvTile
import au.com.shiftyjelly.pocketcasts.component.collapseWithTopBar
import au.com.shiftyjelly.pocketcasts.component.scrollAwayTopBar
import au.com.shiftyjelly.pocketcasts.component.tvFocusInactiveWhen
import au.com.shiftyjelly.pocketcasts.compose.CallOnce
import au.com.shiftyjelly.pocketcasts.compose.loading.LoadingView
import au.com.shiftyjelly.pocketcasts.discover.TvCategoryPodcastsScreen
import au.com.shiftyjelly.pocketcasts.discover.TvDiscoverEpisode
import au.com.shiftyjelly.pocketcasts.discover.TvDiscoverPodcast
import au.com.shiftyjelly.pocketcasts.discover.TvDiscoverRow
import au.com.shiftyjelly.pocketcasts.discover.TvOpenedCategory
import au.com.shiftyjelly.pocketcasts.discover.TvOpenedCategorySaver
import au.com.shiftyjelly.pocketcasts.discover.tvDiscoverRow
import au.com.shiftyjelly.pocketcasts.models.entity.Folder
import au.com.shiftyjelly.pocketcasts.models.entity.Podcast
import au.com.shiftyjelly.pocketcasts.models.entity.PodcastEpisode
import au.com.shiftyjelly.pocketcasts.models.to.FolderItem
import au.com.shiftyjelly.pocketcasts.models.to.ImprovedSearchResultItem
import au.com.shiftyjelly.pocketcasts.models.type.PodcastsSortType
import au.com.shiftyjelly.pocketcasts.podcasts.TvFolderDetailScreen
import au.com.shiftyjelly.pocketcasts.podcasts.TvPodcastDetailsScreen
import au.com.shiftyjelly.pocketcasts.repositories.images.PodcastImage
import au.com.shiftyjelly.pocketcasts.servers.model.DiscoverCategory
import au.com.shiftyjelly.pocketcasts.theme.TvTheme
import au.com.shiftyjelly.pocketcasts.theme.TvTopBarHeight
import au.com.shiftyjelly.pocketcasts.theme.tvColors
import au.com.shiftyjelly.pocketcasts.theme.tvTypography
import java.util.Date
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.launch
import timber.log.Timber
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import au.com.shiftyjelly.pocketcasts.localization.R as LR

private val ContentHorizontalPadding = 42.dp
private val ContentPadding = PaddingValues(horizontal = ContentHorizontalPadding)
private const val SEARCH_ROW_LIMIT = 10
private const val FOLDER_COVER_COUNT = 4
private val SearchEpisodeCardWidth = 270.dp
private const val EPISODE_GRID_COLUMNS = 2
private val ResultsTopPadding = 20.dp
private val TopResultsRowTopPadding = 2.dp

private data class SearchOpenedFolder(val uuid: String, val name: String, val sortType: PodcastsSortType)

private val SearchOpenedFolderSaver = listSaver<SearchOpenedFolder?, String>(
    save = { folder -> folder?.let { listOf(it.uuid, it.name, it.sortType.name) } ?: emptyList() },
    restore = { saved ->
        saved.takeIf { it.size == 3 }?.let { (uuid, name, sortType) ->
            PodcastsSortType.entries.firstOrNull { it.name == sortType }?.let { SearchOpenedFolder(uuid, name, it) }
        }
    },
)

@Composable
fun TvSearchScreen(
    modifier: Modifier = Modifier,
    viewModel: TvSearchViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val hasFolderResults by viewModel.hasFolderResults.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val discoverRows by viewModel.discoverRows.collectAsStateWithLifecycle()
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val actionsEpisode by viewModel.actionsEpisode.collectAsStateWithLifecycle()

    var openedPodcastUuid by rememberSaveable { mutableStateOf<String?>(null) }
    var openedCategory by rememberSaveable(stateSaver = TvOpenedCategorySaver) { mutableStateOf<TvOpenedCategory?>(null) }
    var openedFolder by rememberSaveable(stateSaver = SearchOpenedFolderSaver) { mutableStateOf<SearchOpenedFolder?>(null) }
    val coroutineScope = rememberCoroutineScope()
    var detailsEpisode by remember { mutableStateOf<PodcastEpisode?>(null) }
    var restoreFocusTrigger by remember { mutableIntStateOf(0) }
    var categoryRestoreTrigger by remember { mutableIntStateOf(0) }
    var folderRestoreTrigger by remember { mutableIntStateOf(0) }
    val podcastUuid = openedPodcastUuid
    val category = openedCategory
    val folder = openedFolder

    val openNowPlaying = LocalOpenNowPlaying.current
    val toastHostState = LocalTvToastHostState.current
    val playFailedMessage = stringResource(LR.string.error_generic_message)

    CallOnce { viewModel.trackSearchShown() }

    LaunchedEffect(Unit) {
        viewModel.playStarted.collect { openNowPlaying() }
    }
    LaunchedEffect(Unit) {
        viewModel.playFailures.collect { toastHostState.show(playFailedMessage) }
    }

    Box(modifier = modifier.fillMaxSize()) {
        TvSearchContent(
            query = query,
            searchState = searchState,
            filter = filter,
            hasFolderResults = hasFolderResults,
            categories = categories,
            discoverRows = discoverRows,
            onQueryChange = viewModel::onQueryChange,
            onFilterSelect = viewModel::onFilterSelected,
            onOpenFolder = { item ->
                openedFolder = SearchOpenedFolder(item.folder.uuid, item.folder.name, item.folder.podcastsSortType)
            },
            onPodcastResultClick = { podcast ->
                viewModel.trackPodcastResultTapped(podcast)
                openedPodcastUuid = podcast.uuid
            },
            onDiscoverPodcastClick = { row, podcast ->
                viewModel.trackDiscoverPodcastTapped(row, podcast)
                openedPodcastUuid = podcast.uuid
            },
            onDiscoverEpisodePodcastClick = { row, episode ->
                viewModel.trackDiscoverEpisodePodcastTapped(row, episode)
                openedPodcastUuid = episode.podcastUuid
            },
            onDiscoverEpisodePlay = { row, episode ->
                viewModel.trackDiscoverEpisodePlayed(row, episode)
                viewModel.playDiscoverEpisode(episode)
            },
            onDiscoverPlayLatestEpisode = viewModel::playLatestEpisode,
            onDiscoverCategoryClick = { discoverCategory, index ->
                viewModel.trackCategoryPillTapped(discoverCategory, index)
                openedCategory = TvOpenedCategory(discoverCategory.id, discoverCategory.name, discoverCategory.source)
            },
            onDiscoverListImpression = viewModel::trackDiscoverListShown,
            onDiscoverRetryRow = viewModel::retryDiscoverRow,
            onPlayEpisode = { episode ->
                viewModel.trackEpisodeResultTapped(episode.uuid)
                viewModel.playEpisode(episode)
            },
            onOpenEpisodeActions = viewModel::openEpisodeActions,
            history = history,
            onHistorySelect = viewModel::selectHistoryItem,
            suggestions = suggestions,
            onSuggestionSelect = viewModel::selectSuggestion,
            onSaveSearch = viewModel::saveSearchTerm,
            loadCategoryCovers = viewModel::categoryCoverUrls,
            restoreFocusTrigger = restoreFocusTrigger,
            modifier = Modifier
                .fillMaxSize()
                .tvFocusInactiveWhen(podcastUuid != null || category != null || folder != null),
        )
        TvDetailOverlay(
            target = folder,
            onBack = { openedFolder = null },
            modifier = Modifier.tvFocusInactiveWhen(podcastUuid != null),
            onHide = { restoreFocusTrigger++ },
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
                onClose = { openedFolder = null },
                onFolderImpression = {},
                restoreFocusTrigger = folderRestoreTrigger,
            )
        }
        TvDetailOverlay(
            target = category,
            onBack = { openedCategory = null },
            modifier = Modifier.tvFocusInactiveWhen(podcastUuid != null),
            onHide = { restoreFocusTrigger++ },
        ) { openCategory ->
            TvCategoryPodcastsScreen(
                categoryName = openCategory.name,
                categorySource = openCategory.source,
                getCategoryPodcasts = { source -> viewModel.categoryPodcasts(openCategory.id, source) },
                onOpenPodcast = { openedPodcastUuid = it },
                onPodcastClick = { listId, podcast -> viewModel.trackCategoryPodcastTapped(openCategory, listId, podcast) },
                onClose = { openedCategory = null },
                restoreFocusTrigger = categoryRestoreTrigger,
            )
        }
        TvDetailOverlay(
            target = podcastUuid,
            onBack = { openedPodcastUuid = null },
            onHide = {
                when {
                    openedCategory != null -> categoryRestoreTrigger++
                    openedFolder != null -> folderRestoreTrigger++
                    else -> restoreFocusTrigger++
                }
            },
        ) { uuid ->
            TvPodcastDetailsScreen(
                podcastUuid = uuid,
                source = SourceView.SEARCH_RESULTS,
                onClose = { openedPodcastUuid = null },
            )
        }
        actionsEpisode?.let { episode ->
            TvEpisodeActionsModal(
                episode = episode,
                actionContext = TvEpisodeActionContext.SearchResults,
                onDismissRequest = viewModel::dismissEpisodeActions,
                onShowEpisodeDetails = {
                    detailsEpisode = episode
                    viewModel.dismissEpisodeActions()
                },
                onGoToPodcast = {
                    viewModel.trackEpisodeResultTapped(episode.uuid)
                    openedPodcastUuid = episode.podcastUuid
                },
            )
        }
        detailsEpisode?.let { episode ->
            TvEpisodeInfoModal(
                episode = episode,
                actionContext = TvEpisodeActionContext.SearchResults,
                onDismissRequest = { detailsEpisode = null },
            )
        }
    }
}

@Composable
private fun TvSearchContent(
    query: String,
    searchState: TvSearchState,
    filter: TvSearchFilter,
    hasFolderResults: Boolean,
    categories: List<DiscoverCategory>,
    discoverRows: List<TvDiscoverRow>,
    onQueryChange: (String) -> Unit,
    onFilterSelect: (TvSearchFilter) -> Unit,
    onOpenFolder: (FolderItem.Folder) -> Unit,
    onPodcastResultClick: (ImprovedSearchResultItem.PodcastItem) -> Unit,
    onDiscoverPodcastClick: (TvDiscoverRow, TvDiscoverPodcast) -> Unit,
    onDiscoverEpisodePodcastClick: (TvDiscoverRow, TvDiscoverEpisode) -> Unit,
    onDiscoverEpisodePlay: (TvDiscoverRow, TvDiscoverEpisode) -> Unit,
    onDiscoverPlayLatestEpisode: (TvDiscoverRow, TvDiscoverPodcast) -> Unit,
    onDiscoverCategoryClick: (DiscoverCategory, Int) -> Unit,
    onPlayEpisode: (ImprovedSearchResultItem.EpisodeItem) -> Unit,
    onOpenEpisodeActions: (ImprovedSearchResultItem.EpisodeItem) -> Unit,
    modifier: Modifier = Modifier,
    onDiscoverListImpression: (TvDiscoverRow) -> Unit = {},
    onDiscoverRetryRow: (TvDiscoverRow) -> Unit = {},
    history: List<String> = emptyList(),
    onHistorySelect: (String) -> Unit = {},
    suggestions: List<String> = emptyList(),
    onSuggestionSelect: (String) -> Unit = {},
    onSaveSearch: (String) -> Unit = {},
    loadCategoryCovers: (suspend (DiscoverCategory) -> List<String>)? = null,
    restoreFocusTrigger: Int = 0,
) {
    val searchFieldFocusRequester = remember { FocusRequester() }
    val dropdownFocusRequester = remember { FocusRequester() }
    val filtersFocusRequester = remember { FocusRequester() }
    var isEditing by remember { mutableStateOf(false) }
    var searchFieldFocused by remember { mutableStateOf(false) }
    var suggestionsFocused by remember { mutableStateOf(false) }
    var historyFocused by remember { mutableStateOf(false) }
    val showSuggestions = (isEditing || suggestionsFocused) && suggestions.isNotEmpty()
    val showHistory = (searchFieldFocused || historyFocused || isEditing) && !showSuggestions && query.isBlank() && history.isNotEmpty()

    val topBarScroll = LocalTopBarScrollState.current
    val barHeightPx = with(LocalDensity.current) { TvTopBarHeight.toPx() }
    val isSearchActive = searchState !is TvSearchState.Idle
    var resultsFocused by remember { mutableStateOf(false) }
    val headerCollapse by animateFloatAsState(
        targetValue = if (resultsFocused && isSearchActive) barHeightPx else 0f,
        label = "searchHeaderCollapse",
    )
    LaunchedEffect(isSearchActive) {
        if (isSearchActive) {
            snapshotFlow { headerCollapse }.collect { topBarScroll.offsetPx = it }
        }
    }
    DisposableEffect(topBarScroll) {
        onDispose { topBarScroll.offsetPx = 0f }
    }

    Column(modifier = modifier.fillMaxSize().scrollAwayTopBar()) {
        Column(modifier = Modifier.collapseWithTopBar().padding(ContentPadding)) {
            Spacer(modifier = Modifier.height(30.dp))
            TvSearchField(
                query = query,
                onQueryChange = onQueryChange,
                onEditingChange = { editing ->
                    if (!editing && isEditing && query.isNotBlank()) {
                        onSaveSearch(query)
                    }
                    isEditing = editing
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(searchFieldFocusRequester)
                    .onFocusChanged { searchFieldFocused = it.hasFocus }
                    .focusProperties { if (showSuggestions || showHistory) down = dropdownFocusRequester },
            )
            Spacer(modifier = Modifier.height(18.dp))
        }

        AnimatedVisibility(
            visible = showSuggestions || showHistory,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Column(
                modifier = Modifier
                    .focusRequester(dropdownFocusRequester)
                    .focusGroup(),
            ) {
                if (showSuggestions) {
                    TvSearchSuggestions(
                        suggestions = suggestions,
                        onSuggestionSelect = onSuggestionSelect,
                        modifier = Modifier.onFocusChanged { suggestionsFocused = it.hasFocus },
                    )
                } else if (history.isNotEmpty()) {
                    TvSearchHistory(
                        history = history,
                        onHistorySelect = onHistorySelect,
                        modifier = Modifier.onFocusChanged { historyFocused = it.hasFocus },
                    )
                }
                Spacer(modifier = Modifier.height(18.dp))
            }
        }

        val filters = remember(hasFolderResults) { TvSearchFilter.entries.filter { it != TvSearchFilter.Folders || hasFolderResults } }
        val effectiveFilter = if (filter in filters) filter else TvSearchFilter.TopResults

        if (searchState !is TvSearchState.Idle) {
            Column(modifier = Modifier.collapseWithTopBar()) {
                TvSearchFilters(
                    selected = effectiveFilter,
                    onFilterSelect = onFilterSelect,
                    filters = filters,
                    modifier = Modifier
                        .padding(ContentPadding)
                        .focusRequester(filtersFocusRequester)
                        .focusGroup(),
                    upFocusRequester = searchFieldFocusRequester,
                )
                Spacer(modifier = Modifier.height(18.dp))
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .onFocusChanged { resultsFocused = it.hasFocus }
                .focusProperties {
                    onExit = {
                        if (requestedFocusDirection == FocusDirection.Up && isSearchActive) {
                            runCatching { filtersFocusRequester.requestFocus() }.onFailure { Timber.e(it, "Failed to request focus") }
                        }
                    }
                }
                .focusGroup(),
        ) {
            when (searchState) {
                is TvSearchState.Idle -> TvSearchIdle(
                    categories = categories,
                    discoverRows = discoverRows,
                    onDiscoverPodcastClick = onDiscoverPodcastClick,
                    onDiscoverEpisodePodcastClick = onDiscoverEpisodePodcastClick,
                    onDiscoverEpisodePlay = onDiscoverEpisodePlay,
                    onDiscoverPlayLatestEpisode = onDiscoverPlayLatestEpisode,
                    onDiscoverCategoryClick = onDiscoverCategoryClick,
                    onDiscoverListImpression = onDiscoverListImpression,
                    onDiscoverRetryRow = onDiscoverRetryRow,
                    loadCategoryCovers = loadCategoryCovers,
                    restoreFocusTrigger = restoreFocusTrigger,
                )

                is TvSearchState.Searching -> TvSearchLoading()

                is TvSearchState.Error -> TvSearchMessage(
                    title = stringResource(LR.string.error_generic_message),
                    subtitle = stringResource(LR.string.tv_search_error_subtitle),
                    actionLabel = stringResource(LR.string.retry),
                    onAction = { onQueryChange(query) },
                )

                is TvSearchState.NoResults -> TvSearchMessage(
                    title = stringResource(LR.string.tv_search_no_results_for_title, query.trim()),
                    subtitle = stringResource(LR.string.tv_search_no_results_subtitle),
                )

                is TvSearchState.Results -> TvSearchResults(
                    results = searchState,
                    filter = effectiveFilter,
                    searchTerm = query.trim(),
                    onPodcastResultClick = onPodcastResultClick,
                    onOpenFolder = onOpenFolder,
                    onPlayEpisode = onPlayEpisode,
                    onOpenEpisodeActions = onOpenEpisodeActions,
                    restoreFocusTrigger = restoreFocusTrigger,
                )
            }
        }
    }
}

@Composable
private fun TvSearchIdle(
    categories: List<DiscoverCategory>,
    discoverRows: List<TvDiscoverRow>,
    onDiscoverPodcastClick: (TvDiscoverRow, TvDiscoverPodcast) -> Unit,
    onDiscoverEpisodePodcastClick: (TvDiscoverRow, TvDiscoverEpisode) -> Unit,
    onDiscoverEpisodePlay: (TvDiscoverRow, TvDiscoverEpisode) -> Unit,
    onDiscoverPlayLatestEpisode: (TvDiscoverRow, TvDiscoverPodcast) -> Unit,
    onDiscoverCategoryClick: (DiscoverCategory, Int) -> Unit,
    onDiscoverListImpression: (TvDiscoverRow) -> Unit,
    onDiscoverRetryRow: (TvDiscoverRow) -> Unit,
    restoreFocusTrigger: Int,
    loadCategoryCovers: (suspend (DiscoverCategory) -> List<String>)? = null,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TvSearchDiscover(
            categories = categories,
            discoverRows = discoverRows,
            onDiscoverPodcastClick = onDiscoverPodcastClick,
            onDiscoverEpisodePodcastClick = onDiscoverEpisodePodcastClick,
            onDiscoverEpisodePlay = onDiscoverEpisodePlay,
            onDiscoverPlayLatestEpisode = onDiscoverPlayLatestEpisode,
            onDiscoverCategoryClick = onDiscoverCategoryClick,
            onDiscoverListImpression = onDiscoverListImpression,
            onDiscoverRetryRow = onDiscoverRetryRow,
            loadCategoryCovers = loadCategoryCovers,
            restoreFocusTrigger = restoreFocusTrigger,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun TvSearchDiscover(
    categories: List<DiscoverCategory>,
    discoverRows: List<TvDiscoverRow>,
    onDiscoverPodcastClick: (TvDiscoverRow, TvDiscoverPodcast) -> Unit,
    onDiscoverEpisodePodcastClick: (TvDiscoverRow, TvDiscoverEpisode) -> Unit,
    onDiscoverEpisodePlay: (TvDiscoverRow, TvDiscoverEpisode) -> Unit,
    onDiscoverPlayLatestEpisode: (TvDiscoverRow, TvDiscoverPodcast) -> Unit,
    onDiscoverCategoryClick: (DiscoverCategory, Int) -> Unit,
    onDiscoverListImpression: (TvDiscoverRow) -> Unit,
    onDiscoverRetryRow: (TvDiscoverRow) -> Unit,
    restoreFocusTrigger: Int,
    modifier: Modifier = Modifier,
    loadCategoryCovers: (suspend (DiscoverCategory) -> List<String>)? = null,
) {
    val categoryOffset = if (categories.isNotEmpty()) 1 else 0
    val rowCount = categoryOffset + discoverRows.size
    val rowFocusRequesters = remember(rowCount) { List(rowCount) { FocusRequester() } }
    var lastFocusedRowIndex by rememberSaveable(rowCount) { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    ScrollToTopEffect { listState.scrollToItem(0) }
    TopBarScrollReporter(listState)

    var isInitialComposition by remember { mutableStateOf(true) }
    LaunchedEffect(restoreFocusTrigger) {
        if (isInitialComposition) {
            isInitialComposition = false
        } else {
            runCatching { rowFocusRequesters.getOrNull(lastFocusedRowIndex)?.requestFocus() }.onFailure { Timber.e(it, "Failed to request focus") }
        }
    }

    LazyColumn(state = listState, modifier = modifier.fillMaxSize()) {
        if (categories.isNotEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(ContentPadding)
                        .height(1.dp)
                        .background(MaterialTheme.tvColors.overlayBorder),
                )
            }
            item {
                Spacer(modifier = Modifier.height(18.dp))
                TvRow(
                    title = stringResource(LR.string.tv_search_browse_categories),
                    items = categories,
                    contentPadding = ContentPadding,
                    key = { it.id },
                    focusRequester = rowFocusRequesters.getOrNull(0),
                    modifier = Modifier.onFocusChanged { if (it.hasFocus) lastFocusedRowIndex = 0 },
                ) { category ->
                    val categoryIndex = remember(category.id, categories) {
                        categories.indexOfFirst { it.id == category.id }
                    }
                    TvCategoryTile(
                        category = category,
                        onClick = { onDiscoverCategoryClick(category, categoryIndex) },
                        colorIndex = categoryIndex,
                        loadCoverUrls = loadCategoryCovers?.let { load -> { load(category) } },
                    )
                }
            }
        }

        discoverRows.forEachIndexed { index, row ->
            val rowIndex = categoryOffset + index
            item { Spacer(modifier = Modifier.height(40.dp)) }
            tvDiscoverRow(
                row = row,
                onPodcastClick = onDiscoverPodcastClick,
                onEpisodePlay = onDiscoverEpisodePlay,
                onEpisodePodcastClick = onDiscoverEpisodePodcastClick,
                onCategoryClick = onDiscoverCategoryClick,
                onPlayLatestEpisode = onDiscoverPlayLatestEpisode,
                onListImpression = onDiscoverListImpression,
                onRetryRow = onDiscoverRetryRow,
                contentPadding = ContentPadding,
                focusRequester = rowFocusRequesters.getOrNull(rowIndex),
                loadCategoryCovers = loadCategoryCovers,
                modifier = Modifier.onFocusChanged { if (it.hasFocus) lastFocusedRowIndex = rowIndex },
            )
        }

        item { Spacer(modifier = Modifier.height(30.dp)) }
    }
}

@Composable
private fun TvSearchResults(
    results: TvSearchState.Results,
    filter: TvSearchFilter,
    searchTerm: String,
    onPodcastResultClick: (ImprovedSearchResultItem.PodcastItem) -> Unit,
    onOpenFolder: (FolderItem.Folder) -> Unit,
    onPlayEpisode: (ImprovedSearchResultItem.EpisodeItem) -> Unit,
    onOpenEpisodeActions: (ImprovedSearchResultItem.EpisodeItem) -> Unit,
    restoreFocusTrigger: Int,
) {
    when (filter) {
        TvSearchFilter.TopResults -> TvSearchTopResults(
            podcasts = results.podcasts,
            episodes = results.episodes,
            folders = results.folders,
            onPodcastResultClick = onPodcastResultClick,
            onOpenFolder = onOpenFolder,
            onPlayEpisode = onPlayEpisode,
            onOpenEpisodeActions = onOpenEpisodeActions,
            restoreFocusTrigger = restoreFocusTrigger,
        )

        TvSearchFilter.Podcasts -> if (results.podcasts.isEmpty()) {
            if (results.isPartial) {
                TvSearchLoading()
            } else {
                TvSearchMessage(
                    title = stringResource(LR.string.tv_search_no_results_for_title, searchTerm),
                    subtitle = stringResource(LR.string.tv_search_no_results_subtitle),
                )
            }
        } else {
            TvPodcastGridScaffold(
                itemKeys = results.podcasts.map(ImprovedSearchResultItem.PodcastItem::uuid),
                modifier = Modifier.fillMaxSize(),
                horizontalContentPadding = ContentHorizontalPadding,
                restoreFocusTrigger = restoreFocusTrigger,
            ) { index, itemModifier ->
                val podcast = results.podcasts[index]
                TvPodcastTile(
                    artworkUrl = PodcastImage.getMediumArtworkUrl(podcast.uuid),
                    podcastTitle = podcast.title,
                    onClick = { onPodcastResultClick(podcast) },
                    imageModifier = Modifier.fillMaxWidth(),
                    modifier = itemModifier,
                )
            }
        }

        TvSearchFilter.Episodes -> if (results.episodes.isEmpty()) {
            if (results.isPartial) {
                TvSearchLoading()
            } else {
                TvSearchMessage(
                    title = stringResource(LR.string.tv_search_no_results_for_title, searchTerm),
                    subtitle = stringResource(LR.string.tv_search_no_results_subtitle),
                )
            }
        } else {
            TvSearchEpisodeGrid(
                episodes = results.episodes,
                onPlayEpisode = onPlayEpisode,
                onOpenEpisodeActions = onOpenEpisodeActions,
                restoreFocusTrigger = restoreFocusTrigger,
            )
        }

        TvSearchFilter.Folders -> if (results.folders.isEmpty()) {
            if (results.isPartial) {
                TvSearchLoading()
            } else {
                TvSearchMessage(
                    title = stringResource(LR.string.tv_search_no_results_for_title, searchTerm),
                    subtitle = stringResource(LR.string.tv_search_no_results_subtitle),
                )
            }
        } else {
            TvPodcastGridScaffold(
                itemKeys = results.folders.map { it.folder.uuid },
                modifier = Modifier.fillMaxSize(),
                horizontalContentPadding = ContentHorizontalPadding,
                restoreFocusTrigger = restoreFocusTrigger,
            ) { index, itemModifier ->
                val folderItem = results.folders[index]
                TvFolderCard(
                    folder = folderItem.folder,
                    coverUrls = folderItem.podcasts.take(FOLDER_COVER_COUNT).map { PodcastImage.getMediumArtworkUrl(it.uuid) },
                    onClick = { onOpenFolder(folderItem) },
                    modifier = itemModifier,
                )
            }
        }
    }
}

@Composable
private fun TvSearchTopResults(
    podcasts: List<ImprovedSearchResultItem.PodcastItem>,
    episodes: List<ImprovedSearchResultItem.EpisodeItem>,
    folders: List<FolderItem.Folder>,
    onPodcastResultClick: (ImprovedSearchResultItem.PodcastItem) -> Unit,
    onOpenFolder: (FolderItem.Folder) -> Unit,
    onPlayEpisode: (ImprovedSearchResultItem.EpisodeItem) -> Unit,
    onOpenEpisodeActions: (ImprovedSearchResultItem.EpisodeItem) -> Unit,
    restoreFocusTrigger: Int,
) {
    val restoreFocusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    ScrollToTopEffect { listState.scrollToItem(0) }
    var isInitialComposition by remember { mutableStateOf(true) }
    LaunchedEffect(restoreFocusTrigger) {
        if (isInitialComposition) {
            isInitialComposition = false
        } else {
            runCatching { restoreFocusRequester.requestFocus() }.onFailure { Timber.e(it, "Failed to request focus") }
        }
    }

    val featured = episodes.filter { it.hasVideo }.take(SEARCH_ROW_LIMIT)
    val otherEpisodes = episodes.filterNot { it.hasVideo }.take(SEARCH_ROW_LIMIT)
    val topFolders = folders.take(SEARCH_ROW_LIMIT)
    val topPodcasts = podcasts.take(SEARCH_ROW_LIMIT)
    val featuredFirst = featured.isNotEmpty()
    val episodesFirst = !featuredFirst && otherEpisodes.isNotEmpty()
    val foldersFirst = !featuredFirst && !episodesFirst && topFolders.isNotEmpty()
    val podcastsFirst = !featuredFirst && !episodesFirst && !foldersFirst

    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        item { Spacer(modifier = Modifier.height(TopResultsRowTopPadding)) }
        if (featured.isNotEmpty()) {
            item {
                TvSearchEpisodeCarousel(
                    title = stringResource(LR.string.tv_search_featured),
                    episodes = featured,
                    onPlayEpisode = onPlayEpisode,
                    onOpenEpisodeActions = onOpenEpisodeActions,
                    focusRequester = restoreFocusRequester.takeIf { featuredFirst },
                )
            }
        }
        if (otherEpisodes.isNotEmpty()) {
            item { Spacer(modifier = Modifier.height(18.dp)) }
            item {
                TvSearchEpisodeCarousel(
                    title = stringResource(LR.string.episodes),
                    episodes = otherEpisodes,
                    onPlayEpisode = onPlayEpisode,
                    onOpenEpisodeActions = onOpenEpisodeActions,
                    focusRequester = restoreFocusRequester.takeIf { episodesFirst },
                )
            }
        }
        if (topFolders.isNotEmpty()) {
            item { Spacer(modifier = Modifier.height(18.dp)) }
            tvSearchFoldersRow(
                folders = topFolders,
                onOpenFolder = onOpenFolder,
                focusRequester = restoreFocusRequester.takeIf { foldersFirst },
            )
        }
        if (topPodcasts.isNotEmpty()) {
            item { Spacer(modifier = Modifier.height(18.dp)) }
            tvSearchPodcastsRow(
                podcasts = topPodcasts,
                onPodcastResultClick = onPodcastResultClick,
                focusRequester = restoreFocusRequester.takeIf { podcastsFirst },
            )
        }
        item { Spacer(modifier = Modifier.height(30.dp)) }
    }
}

private fun LazyListScope.tvSearchFoldersRow(
    folders: List<FolderItem.Folder>,
    onOpenFolder: (FolderItem.Folder) -> Unit,
    focusRequester: FocusRequester?,
) {
    item {
        TvRow(
            title = stringResource(LR.string.folders),
            items = folders,
            contentPadding = ContentPadding,
            key = { it.folder.uuid },
            focusRequester = focusRequester,
        ) { folderItem ->
            TvFolderCard(
                folder = folderItem.folder,
                coverUrls = folderItem.podcasts.take(FOLDER_COVER_COUNT).map { PodcastImage.getMediumArtworkUrl(it.uuid) },
                onClick = { onOpenFolder(folderItem) },
                modifier = Modifier.width(TvPodcastTileDefaults.RowImageWidth),
            )
        }
    }
}

@Composable
private fun TvSearchEpisodeCarousel(
    title: String,
    episodes: List<ImprovedSearchResultItem.EpisodeItem>,
    onPlayEpisode: (ImprovedSearchResultItem.EpisodeItem) -> Unit,
    onOpenEpisodeActions: (ImprovedSearchResultItem.EpisodeItem) -> Unit,
    focusRequester: FocusRequester?,
) {
    TvRow(
        title = title,
        items = episodes,
        contentPadding = ContentPadding,
        key = ImprovedSearchResultItem.EpisodeItem::uuid,
        focusRequester = focusRequester,
    ) { episode ->
        TvSearchEpisodeCard(
            episode = episode,
            onClick = { onPlayEpisode(episode) },
            onLongClick = { onOpenEpisodeActions(episode) },
            modifier = Modifier.width(SearchEpisodeCardWidth),
        )
    }
}

@Composable
private fun TvSearchEpisodeGrid(
    episodes: List<ImprovedSearchResultItem.EpisodeItem>,
    onPlayEpisode: (ImprovedSearchResultItem.EpisodeItem) -> Unit,
    onOpenEpisodeActions: (ImprovedSearchResultItem.EpisodeItem) -> Unit,
    restoreFocusTrigger: Int,
) {
    val gridState = rememberLazyGridState()
    ScrollToTopEffect { gridState.scrollToItem(0) }
    val focusRequesters = remember(episodes.size) { List(episodes.size) { FocusRequester() } }
    val gridFocusRequester = remember { FocusRequester() }
    var lastFocusedKey by rememberSaveable { mutableStateOf<String?>(null) }

    var isInitialComposition by remember { mutableStateOf(true) }
    LaunchedEffect(restoreFocusTrigger) {
        if (isInitialComposition) {
            isInitialComposition = false
        } else {
            runCatching { gridFocusRequester.requestFocus() }.onFailure { Timber.e(it, "Failed to request focus") }
        }
    }

    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(EPISODE_GRID_COLUMNS),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(start = 42.dp, top = ResultsTopPadding, end = 42.dp, bottom = 30.dp),
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(gridFocusRequester)
            .focusGroup()
            .focusProperties {
                onEnter = {
                    val visible = gridState.layoutInfo.visibleItemsInfo
                    val target = episodes.indexOfFirst { it.uuid == lastFocusedKey }
                        .takeIf { index -> index >= 0 && visible.any { it.index == index } }
                        ?: visible.firstOrNull()?.index
                    target?.let { runCatching { focusRequesters.getOrNull(it)?.requestFocus() }.onFailure { Timber.e(it, "Failed to request focus") } }
                }
            },
    ) {
        gridItemsIndexed(episodes, key = { _, episode -> episode.uuid }) { index, episode ->
            TvSearchEpisodeCard(
                episode = episode,
                onClick = { onPlayEpisode(episode) },
                onLongClick = { onOpenEpisodeActions(episode) },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequesters[index])
                    .onFocusChanged { focusState ->
                        if (focusState.hasFocus) {
                            lastFocusedKey = episode.uuid
                        }
                    },
            )
        }
    }
}

private fun LazyListScope.tvSearchPodcastsRow(
    podcasts: List<ImprovedSearchResultItem.PodcastItem>,
    onPodcastResultClick: (ImprovedSearchResultItem.PodcastItem) -> Unit,
    focusRequester: FocusRequester?,
) {
    item {
        TvRow(
            title = stringResource(LR.string.podcasts),
            items = podcasts,
            contentPadding = ContentPadding,
            key = ImprovedSearchResultItem.PodcastItem::uuid,
            focusRequester = focusRequester,
        ) { podcast ->
            TvPodcastTile(
                artworkUrl = PodcastImage.getMediumArtworkUrl(podcast.uuid),
                podcastTitle = podcast.title,
                onClick = { onPodcastResultClick(podcast) },
                imageModifier = Modifier.width(TvPodcastTileDefaults.RowImageWidth),
            )
        }
    }
}

@Composable
private fun TvSearchMessage(
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    TvEmptyState(
        title = title,
        subtitle = subtitle,
        actionLabel = actionLabel,
        onAction = onAction,
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun TvSearchSuggestions(
    suggestions: List<String>,
    onSuggestionSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = ContentPadding,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        items(suggestions) { term ->
            TvTile(onClick = { onSuggestionSelect(term) }) {
                Text(
                    text = term,
                    style = MaterialTheme.tvTypography.body,
                    color = MaterialTheme.tvColors.textPrimary,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 15.dp, vertical = 9.dp),
                )
            }
        }
    }
}

@Composable
private fun TvSearchHistory(
    history: List<String>,
    onHistorySelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    TvRow(
        title = stringResource(LR.string.tv_search_recent),
        items = history,
        contentPadding = ContentPadding,
        key = { it },
        modifier = modifier,
    ) { term ->
        TvTile(onClick = { onHistorySelect(term) }) {
            Text(
                text = term,
                style = MaterialTheme.tvTypography.body,
                color = MaterialTheme.tvColors.textPrimary,
                modifier = Modifier.padding(horizontal = 15.dp, vertical = 9.dp),
            )
        }
    }
}

@Composable
private fun TvSearchLoading() {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        LoadingView(
            color = MaterialTheme.tvColors.textPrimary,
            modifier = Modifier.size(36.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(LR.string.tv_search_searching),
            style = MaterialTheme.tvTypography.body,
            color = MaterialTheme.tvColors.textSecondary,
        )
    }
}

@Preview(device = Devices.TV_1080p)
@Composable
private fun TvSearchScreenPreview() {
    TvTheme {
        Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.tvColors.backgroundSunken)) {
            TvSearchContent(
                query = "",
                searchState = TvSearchState.Idle,
                filter = TvSearchFilter.TopResults,
                hasFolderResults = false,
                categories = listOf(
                    DiscoverCategory(id = 1, name = "Comedy", icon = "", source = ""),
                    DiscoverCategory(id = 2, name = "True Crime", icon = "", source = ""),
                    DiscoverCategory(id = 3, name = "Fiction", icon = "", source = ""),
                ),
                discoverRows = emptyList(),
                onQueryChange = {},
                onFilterSelect = {},
                onOpenFolder = {},
                onPodcastResultClick = {},
                onDiscoverPodcastClick = { _, _ -> },
                onDiscoverEpisodePodcastClick = { _, _ -> },
                onDiscoverEpisodePlay = { _, _ -> },
                onDiscoverPlayLatestEpisode = { _, _ -> },
                onDiscoverCategoryClick = { _, _ -> },
                onPlayEpisode = {},
                onOpenEpisodeActions = {},
            )
        }
    }
}

@Preview(device = Devices.TV_1080p)
@Composable
private fun TvSearchHistoryPreview() {
    TvTheme {
        Box(modifier = Modifier.background(MaterialTheme.tvColors.backgroundSunken).padding(36.dp)) {
            TvSearchHistory(
                history = listOf("Freakonomics", "Business Daily", "Science Weekly"),
                onHistorySelect = {},
            )
        }
    }
}

@Preview(device = Devices.TV_1080p)
@Composable
private fun TvSearchResultsPreview() {
    TvTheme {
        Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.tvColors.backgroundSunken)) {
            TvSearchContent(
                query = "business",
                searchState = TvSearchState.Results(
                    podcasts = List(4) {
                        ImprovedSearchResultItem.PodcastItem(
                            uuid = "podcast-$it",
                            title = "Business Daily $it",
                            author = "BBC",
                            isFollowed = it == 0,
                        )
                    },
                    episodes = List(3) {
                        ImprovedSearchResultItem.EpisodeItem(
                            uuid = "episode-$it",
                            title = "The real cost of sugar and how it shapes the food we eat",
                            podcastUuid = "podcast-$it",
                            podcastTitle = "Business Daily",
                            publishedDate = Date(0),
                            duration = 1440.seconds,
                            hasVideo = it == 0,
                        )
                    },
                    folders = listOf(
                        FolderItem.Folder(
                            folder = Folder(
                                uuid = "folder-1",
                                name = "Business & Finance",
                                color = 3,
                                addedDate = Date(0),
                                sortPosition = 0,
                                podcastsSortType = PodcastsSortType.NAME_A_TO_Z,
                                deleted = false,
                                syncModified = 0,
                            ),
                            podcasts = List(4) { Podcast(uuid = "folder-podcast-$it") },
                        ),
                    ),
                ),
                filter = TvSearchFilter.TopResults,
                hasFolderResults = true,
                categories = emptyList(),
                discoverRows = emptyList(),
                onQueryChange = {},
                onFilterSelect = {},
                onPodcastResultClick = {},
                onDiscoverPodcastClick = { _, _ -> },
                onDiscoverEpisodePodcastClick = { _, _ -> },
                onDiscoverEpisodePlay = { _, _ -> },
                onDiscoverPlayLatestEpisode = { _, _ -> },
                onDiscoverCategoryClick = { _, _ -> },
                onPlayEpisode = {},
                onOpenEpisodeActions = {},
                onOpenFolder = {},
            )
        }
    }
}

@Preview(device = Devices.TV_1080p)
@Composable
private fun TvSearchSuggestionsPreview() {
    TvTheme {
        Box(modifier = Modifier.background(MaterialTheme.tvColors.backgroundSunken).padding(36.dp)) {
            TvSearchSuggestions(
                suggestions = listOf("business daily", "business wars", "business insider"),
                onSuggestionSelect = {},
            )
        }
    }
}

@Preview(device = Devices.TV_1080p)
@Composable
private fun TvSearchLoadingPreview() {
    TvTheme {
        Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.tvColors.backgroundSunken)) {
            TvSearchLoading()
        }
    }
}
