package au.com.shiftyjelly.pocketcasts.player.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.os.Bundle
import android.os.Parcelable
import android.view.ContextThemeWrapper
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.Toolbar
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import au.com.shiftyjelly.pocketcasts.analytics.SourceView
import au.com.shiftyjelly.pocketcasts.compose.AppTheme
import au.com.shiftyjelly.pocketcasts.compose.extensions.setContentWithViewCompositionStrategy
import au.com.shiftyjelly.pocketcasts.models.entity.BaseEpisode
import au.com.shiftyjelly.pocketcasts.models.type.EpisodeViewSource
import au.com.shiftyjelly.pocketcasts.player.R
import au.com.shiftyjelly.pocketcasts.player.databinding.FragmentUpnextBinding
import au.com.shiftyjelly.pocketcasts.player.viewmodel.PlayerViewModel
import au.com.shiftyjelly.pocketcasts.player.viewmodel.UpNextViewModel
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackManager
import au.com.shiftyjelly.pocketcasts.repositories.playback.UpNextQueue
import au.com.shiftyjelly.pocketcasts.repositories.playback.UpNextSource
import au.com.shiftyjelly.pocketcasts.repositories.podcast.EpisodeManager
import au.com.shiftyjelly.pocketcasts.ui.helper.FragmentHostListener
import au.com.shiftyjelly.pocketcasts.ui.helper.NavigationBarColor
import au.com.shiftyjelly.pocketcasts.ui.helper.StatusBarIconColor
import au.com.shiftyjelly.pocketcasts.ui.theme.Theme
import au.com.shiftyjelly.pocketcasts.ui.theme.ThemeColor
import au.com.shiftyjelly.pocketcasts.utils.extensions.findParcelable
import au.com.shiftyjelly.pocketcasts.utils.extensions.hideShadow
import au.com.shiftyjelly.pocketcasts.utils.extensions.requireParcelable
import au.com.shiftyjelly.pocketcasts.utils.featureflag.Feature
import au.com.shiftyjelly.pocketcasts.utils.featureflag.FeatureFlag
import au.com.shiftyjelly.pocketcasts.views.extensions.quickScrollToTop
import au.com.shiftyjelly.pocketcasts.views.extensions.tintIcons
import au.com.shiftyjelly.pocketcasts.views.fragments.BaseFragment
import au.com.shiftyjelly.pocketcasts.views.fragments.BaseFragmentToolbar.ChromeCastButton
import au.com.shiftyjelly.pocketcasts.views.fragments.TopScrollable
import au.com.shiftyjelly.pocketcasts.views.helper.NavigationIcon
import au.com.shiftyjelly.pocketcasts.views.multiselect.MultiSelectEpisodesHelper
import au.com.shiftyjelly.pocketcasts.views.multiselect.MultiSelectEpisodesHelper.Companion.MULTI_SELECT_TOGGLE_PAYLOAD
import au.com.shiftyjelly.pocketcasts.views.multiselect.MultiSelectHelper
import au.com.shiftyjelly.pocketcasts.views.multiselect.MultiSelectToolbar
import au.com.shiftyjelly.pocketcasts.views.swipe.SwipeActionViewModel
import au.com.shiftyjelly.pocketcasts.views.swipe.SwipeRowActions
import au.com.shiftyjelly.pocketcasts.views.swipe.SwipeSource
import au.com.shiftyjelly.pocketcasts.views.swipe.handleAction
import com.automattic.eventhorizon.EventHorizon
import com.automattic.eventhorizon.UpNextDiscoverButtonTappedEvent
import com.automattic.eventhorizon.UpNextMultiSelectEnteredEvent
import com.automattic.eventhorizon.UpNextMultiSelectExitedEvent
import com.automattic.eventhorizon.UpNextQueueReorderedEvent
import com.automattic.eventhorizon.UpNextReorderDirectionType.Down
import com.automattic.eventhorizon.UpNextReorderDirectionType.Up
import com.automattic.eventhorizon.UpNextSelectAllTappedEvent
import com.automattic.eventhorizon.UpNextShownEvent
import com.google.android.material.bottomsheet.BottomSheetBehavior
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.withCreationCallback
import javax.inject.Inject
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.rx2.asFlow
import kotlinx.parcelize.Parcelize
import timber.log.Timber
import au.com.shiftyjelly.pocketcasts.images.R as IR
import au.com.shiftyjelly.pocketcasts.localization.R as LR
import au.com.shiftyjelly.pocketcasts.views.R as VR

@AndroidEntryPoint
class UpNextFragment :
    BaseFragment(),
    UpNextListener,
    UpNextTouchCallback.ItemTouchHelperAdapter,
    TopScrollable {
    companion object {
        const val NEW_INSTANCE_KEY = "new_instance_key"

        private const val UP_NEXT_ADAPTER_POSITION = 2
        private val DROPPED_EPISODE_TIMEOUT = 3.seconds

        fun newInstance(
            source: UpNextSource,
            embedded: Boolean = false,
        ) = UpNextFragment().apply {
            arguments = Bundle().apply {
                putParcelable(NEW_INSTANCE_KEY, Args(source, embedded))
            }
        }
    }

    @Parcelize
    class Args(
        val source: UpNextSource,
        val isEmbedded: Boolean,
    ) : Parcelable

    @Inject
    lateinit var settings: Settings

    @Inject
    lateinit var episodeManager: EpisodeManager

    @Inject
    lateinit var playbackManager: PlaybackManager

    @Inject
    lateinit var multiSelectHelper: MultiSelectEpisodesHelper

    @Inject
    lateinit var eventHorizon: EventHorizon

    @Inject
    lateinit var swipeRowActionsFactory: SwipeRowActions.Factory

    lateinit var adapter: UpNextAdapter
    private val sourceView = SourceView.UP_NEXT
    private val playerViewModel by activityViewModels<PlayerViewModel>()
    private val upNextViewModel by viewModels<UpNextViewModel>()
    private val swipeActionViewModel by viewModels<SwipeActionViewModel>(
        extrasProducer = {
            defaultViewModelCreationExtras.withCreationCallback<SwipeActionViewModel.Factory> { factory ->
                factory.create(SwipeSource.Files, playlistUuid = null)
            }
        },
    )

    private var userRearrangingFrom: Int? = null
    private var userDraggingStart: Int? = null
    private var playingEpisodeAtStartOfDrag: String? = null

    private var realBinding: FragmentUpnextBinding? = null
    private val binding: FragmentUpnextBinding get() = realBinding ?: throw IllegalStateException("Trying to access the binding outside of the view lifecycle.")

    private var itemTouchHelper: ItemTouchHelper? = null

    private val dragToPlay = UpNextDragToPlay(
        isOverNowPlaying = ::isOverNowPlayingRow,
        onOverNowPlayingChange = ::onDragOverNowPlayingChange,
    )
    private var dragToPlayOverlay: UpNextDragToPlayOverlay? = null
    private var draggedViewHolder: UpNextEpisodeViewHolder? = null
    private var draggedEpisode: BaseEpisode? = null

    // The episode dropped on the now playing row, until the queue has it playing
    private var droppedEpisodeUuid: String? = null

    // Kept outside the list submit, as a submit's callback is never called when a newer list replaces it
    private var pendingDropCleanup: (() -> Unit)? = null

    private var upNextItems: List<Any> = emptyList()
    private var isListHidden = false
    private var skipNextListAnimation = false
    private var suppressedItemAnimator: RecyclerView.ItemAnimator? = null
    private var listSubmitCount = 0

    private val upNextEpisodes: List<BaseEpisode>
        get() = upNextItems.filterIsInstance<BaseEpisode>()

    val args get() = arguments?.findParcelable<Args>(NEW_INSTANCE_KEY)
    private val requiredArgs get() = requireArguments().requireParcelable<Args>(NEW_INSTANCE_KEY)

    val overrideTheme: Theme.ThemeType
        get() = theme.getUpNextTheme(isFullScreen = requiredArgs.source != UpNextSource.UP_NEXT_TAB)

    val multiSelectListener = object : MultiSelectHelper.Listener<BaseEpisode> {
        override fun multiSelectSelectAll() {
            eventHorizon.track(
                UpNextSelectAllTappedEvent(
                    selectAll = true,
                    source = requiredArgs.source.analyticsValue,
                ),
            )
            multiSelectHelper.selectAllInList(upNextEpisodes)
            adapter.notifyDataSetChanged()
        }

        override fun multiSelectSelectNone() {
            eventHorizon.track(
                UpNextSelectAllTappedEvent(
                    selectAll = false,
                    source = requiredArgs.source.analyticsValue,
                ),
            )
            multiSelectHelper.deselectAllInList(upNextEpisodes)
            adapter.notifyDataSetChanged()
        }

        override fun multiSelectSelectAllUp(multiSelectable: BaseEpisode) {
            val startIndex = upNextEpisodes.indexOf(multiSelectable)
            if (startIndex > -1) {
                val episodesAbove = upNextEpisodes.subList(0, startIndex + 1)
                multiSelectHelper.selectAllInList(episodesAbove)
            }

            adapter.notifyDataSetChanged()
        }

        override fun multiSelectSelectAllDown(multiSelectable: BaseEpisode) {
            val startIndex = upNextEpisodes.indexOf(multiSelectable)
            if (startIndex > -1) {
                val episodesBelow = upNextEpisodes.subList(startIndex, upNextEpisodes.size)
                multiSelectHelper.selectAllInList(episodesBelow)
            }

            adapter.notifyDataSetChanged()
        }

        override fun multiDeselectAllBelow(multiSelectable: BaseEpisode) {
            val startIndex = upNextEpisodes.indexOf(multiSelectable)
            if (startIndex > -1) {
                val episodesBelow = upNextEpisodes.subList(startIndex, upNextEpisodes.size)
                multiSelectHelper.deselectAllInList(episodesBelow)
            }
            adapter.notifyDataSetChanged()
        }

        override fun multiDeselectAllAbove(multiSelectable: BaseEpisode) {
            val startIndex = upNextEpisodes.indexOf(multiSelectable)
            if (startIndex > -1) {
                val episdesAbove = upNextEpisodes.subList(0, startIndex + 1)
                multiSelectHelper.deselectAllInList(episdesAbove)
            }
            adapter.notifyDataSetChanged()
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val themedContext = ContextThemeWrapper(activity, overrideTheme.resourceId)
        val themedInflater = inflater.cloneInContext(themedContext)
        val binding = FragmentUpnextBinding.inflate(themedInflater, container, false).also {
            realBinding = it
        }
        if (requiredArgs.source == UpNextSource.UP_NEXT_TAB) {
            eventHorizon.track(
                UpNextShownEvent(
                    source = requiredArgs.source.analyticsValue,
                ),
            )
        }

        binding.emptyUpNextView.setContentWithViewCompositionStrategy {
            val upNextState by remember {
                playerViewModel.upNextStateObservable.asFlow()
            }.collectAsStateWithLifecycle(null)

            AppTheme(theme.activeTheme) {
                if (upNextState is UpNextQueue.State.Empty) {
                    Column(
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    ) {
                        UpNextNoContentBanner(
                            onDiscoverClick = ::onDiscoverTapped,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    }
                }
            }
        }
        return binding.root
    }

    override fun onDestroyView() {
        itemTouchHelper = null
        dragToPlay.finish()
        binding.recyclerView.onDispatchTouchEvent = null
        binding.recyclerView.adapter = null
        dragToPlayOverlay?.reset()
        dragToPlayOverlay = null
        draggedViewHolder = null
        draggedEpisode = null
        droppedEpisodeUuid = null
        pendingDropCleanup = null
        super.onDestroyView()
        multiSelectHelper.context = null
        multiSelectHelper.listener = null
        realBinding = null
    }

    @SuppressLint("MissingSuperCall") // False positive
    override fun onAttach(context: Context) {
        super.onAttach(context)
        multiSelectHelper.source = SourceView.UP_NEXT
        adapter = UpNextAdapter(
            context = context,
            episodeManager = episodeManager,
            listener = this,
            multiSelectHelper = multiSelectHelper,
            fragmentManager = childFragmentManager,
            eventHorizon = eventHorizon,
            upNextSource = requiredArgs.source,
            settings = settings,
            playbackManager = playbackManager,
            swipeRowActionsFactory = swipeRowActionsFactory,
            onSwipeAction = { episode, swipeAction ->
                viewLifecycleOwner.lifecycleScope.launch {
                    swipeActionViewModel.handleAction(
                        action = swipeAction,
                        episodeUuid = episode.uuid,
                        podcastUuid = episode.podcastOrSubstituteUuid,
                        fragmentManager = childFragmentManager,
                    )
                }
            },
            showSortTooltip = upNextViewModel.showSortDurationTooltip,
            onSortClick = {
                upNextViewModel.onSortClick()
                showSortDialog()
            },
            onSortTooltipShown = upNextViewModel::onSortTooltipShown,
            onSortTooltipTapped = upNextViewModel::onSortTooltipTapped,
        )
        adapter.theme = overrideTheme
    }

    override fun onResume() {
        super.onResume()
        if (!requiredArgs.isEmbedded) {
            updateStatusAndNavColors()
        }
    }

    private fun updateStatusAndNavColors() {
        activity?.let {
            theme.updateWindowNavigationBarColor(window = it.window, navigationBarColor = NavigationBarColor.UpNext(isFullScreen = true))
            theme.updateWindowStatusBarIcons(window = it.window, statusBarIconColor = StatusBarIconColor.Theme)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.appBarLayout.hideShadow()

        val toolbar = view.findViewById<Toolbar>(R.id.toolbar)
        setupToolbarAndStatusBar(
            toolbar = binding.toolbar,
            title = getString(LR.string.up_next),
            menu = R.menu.upnext,
            navigationIcon = if (requiredArgs.source != UpNextSource.UP_NEXT_TAB) {
                NavigationIcon.Close
            } else {
                NavigationIcon.None
            },
            chromeCastButton = ChromeCastButton.Shown(chromeCastAnalytics),
            onNavigationClick = { close() },
            toolbarColors = null,
        )
        if (requiredArgs.source != UpNextSource.UP_NEXT_TAB) {
            toolbar.setNavigationIcon(IR.drawable.ic_close)
        }
        toolbar.menu.findItem(R.id.media_route_menu_item)?.isVisible = requiredArgs.source == UpNextSource.UP_NEXT_TAB
        toolbar.navigationIcon?.setTint(ThemeColor.secondaryIcon01(overrideTheme))
        toolbar.menu.tintIcons(ThemeColor.secondaryIcon01(overrideTheme))
        toolbar.setOnMenuItemClickListener {
            when (it.itemId) {
                R.id.menu_select -> {
                    multiSelectHelper.isMultiSelecting = true
                    true
                }

                R.id.clear_up_next -> {
                    onClearUpNext()
                    true
                }

                else -> false
            }
        }

        val recyclerView = binding.recyclerView
        recyclerView.adapter = adapter
        // Dismiss the sort tooltip on scroll, since its anchor button can leave the viewport.
        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    upNextViewModel.onUpNextScrolled()
                }
            }
        })
        // The adapter outlives the view, so the first list after a new view would animate from the stale one
        skipNextListAnimation = true
        playerViewModel.upNextLive.observe(viewLifecycleOwner) {
            if (userRearrangingFrom == null && !isWaitingForDroppedEpisode(it)) {
                upNextItems = it
                // A hidden RecyclerView never lays out, so updates would queue up and stall the main thread when shown
                if (!isListHidden) {
                    submitUpNextItems()
                }
            }
        }

        playerViewModel.listDataLive.observe(viewLifecycleOwner) {
            adapter.isPlaying = it.podcastHeader.isPlaying
            adapter.updateUpNextEmptyState(it.upNextEpisodes.isNotEmpty())
            toolbar.menu.findItem(R.id.menu_select)?.isVisible = it.upNextEpisodes.isNotEmpty()
            toolbar.menu.findItem(R.id.clear_up_next)?.isVisible = it.upNextEpisodes.isNotEmpty()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            upNextViewModel.isSignedInAsPaidUser.collect { isSignedInAsPaidUser ->
                adapter.updateUserSignInState(isSignedInAsPaidUser)
                adapter.notifyDataSetChanged()
            }
        }

        view.isClickable = true

        val callback = UpNextTouchCallback(adapter = this)
        itemTouchHelper = ItemTouchHelper(callback).apply {
            attachToRecyclerView(recyclerView)
        }
        setupDragToPlay()

        (recyclerView.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
        (recyclerView.itemAnimator as? SimpleItemAnimator)?.changeDuration = 0

        val multiSelectToolbar = view.findViewById<MultiSelectToolbar>(R.id.multiSelectToolbar)
        multiSelectHelper.isMultiSelectingLive.observe(viewLifecycleOwner) { isMultiSelecting ->
            val wasMultiSelecting = multiSelectToolbar.isVisible
            if (wasMultiSelecting == isMultiSelecting) {
                return@observe
            }

            multiSelectToolbar.isVisible = isMultiSelecting
            toolbar.isVisible = !isMultiSelecting

            /* Track only if not embedded. If it is an embedded fragment, then track only when in expanded state */
            if (!requiredArgs.isEmbedded || isEmbeddedExpanded()) {
                val event = if (isMultiSelecting) {
                    UpNextMultiSelectEnteredEvent(
                        source = requiredArgs.source.analyticsValue,
                    )
                } else {
                    UpNextMultiSelectExitedEvent(
                        source = requiredArgs.source.analyticsValue,
                    )
                }
                eventHorizon.track(event)
            }

            multiSelectToolbar.setNavigationIcon(IR.drawable.ic_arrow_back)

            adapter.notifyItemRangeChanged(0, adapter.itemCount, MULTI_SELECT_TOGGLE_PAYLOAD)
        }
        multiSelectHelper.listener = multiSelectListener

        multiSelectHelper.context = view.context
        multiSelectToolbar.setup(viewLifecycleOwner, multiSelectHelper, menuRes = VR.menu.menu_multiselect_upnext, activity = requireActivity())

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                settings.bottomInset.collect {
                    binding.recyclerView.updatePadding(bottom = it)
                }
            }
        }

        // The sort tooltip is only shown on the Up Next tab, not the mini or full-screen player.
        if (requiredArgs.source == UpNextSource.UP_NEXT_TAB) {
            viewLifecycleOwner.lifecycleScope.launch {
                viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    try {
                        settings.playerOrUpNextBottomSheetState.collect { state ->
                            upNextViewModel.setUpNextVisible(state == BottomSheetBehavior.STATE_COLLAPSED)
                        }
                    } finally {
                        upNextViewModel.setUpNextVisible(false)
                    }
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        if (multiSelectHelper.isMultiSelecting) {
            multiSelectHelper.isMultiSelecting = false
        }
    }

    fun onExpanded() {
        multiSelectHelper.listener = multiSelectListener
    }

    fun onCollapsed() {
        multiSelectHelper.listener = null
    }

    fun onListVisibilityChanged(isVisible: Boolean) {
        val wasHidden = isListHidden
        isListHidden = !isVisible
        if (!isVisible || !wasHidden || realBinding == null) {
            return
        }
        // Show changes made while hidden in place instead of animating them
        skipNextListAnimation = true
        submitUpNextItems()
    }

    private fun setupDragToPlay() {
        dragToPlayOverlay = UpNextDragToPlayOverlay(
            binding = binding.dragToPlayOverlay,
            theme = overrideTheme,
        )
        binding.recyclerView.onDispatchTouchEvent = dragToPlay::onTouchEvent
        binding.recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                dragToPlay.onListScrolled()
            }
        })
        binding.recyclerView.addItemDecoration(object : RecyclerView.ItemDecoration() {
            override fun onDrawOver(c: Canvas, parent: RecyclerView, state: RecyclerView.State) {
                dragToPlayOverlay?.updatePosition()
            }
        })
    }

    private fun findNowPlayingRow(): UpNextDragToPlayOverlay.Row? {
        return (realBinding?.recyclerView?.findViewHolderForAdapterPosition(0) as? UpNextAdapter.PlayingViewHolder)?.dragToPlayRow
    }

    private fun isOverNowPlayingRow(x: Float, y: Float): Boolean {
        val row = findNowPlayingRow()?.root ?: return false
        // The row can be partly scrolled off the top of the list
        return x >= 0 && x < binding.recyclerView.width && y >= 0 && y >= row.top && y < row.bottom
    }

    private fun onDragOverNowPlayingChange(isOver: Boolean) {
        val episode = draggedEpisode
        val draggedRow = draggedViewHolder?.dragToPlayRow
        val nowPlayingRow = if (isOver) findNowPlayingRow() else null
        if (episode != null && draggedRow != null && nowPlayingRow != null) {
            binding.recyclerView.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            dragToPlayOverlay?.show(episode, draggedRow, nowPlayingRow)
        } else {
            dragToPlayOverlay?.hide()
        }
    }

    private fun playDroppedEpisode(episode: BaseEpisode, position: Int) {
        eventHorizon.track(
            UpNextQueueEpisodeDraggedToPlayEvent(
                source = requiredArgs.source.analyticsValue,
                slots = (position - UP_NEXT_ADAPTER_POSITION + 1).toLong(),
            ),
        )
        onEpisodePlayNow(episode.uuid)

        // Show the result right away, as it takes a moment for the queue to change
        droppedEpisodeUuid = episode.uuid
        upNextItems = playerViewModel.upNextLive.value.orEmpty().withNowPlaying(episode)
        skipNextListAnimation = true
        pendingDropCleanup = {
            dragToPlayOverlay?.settle(findNowPlayingRow())
        }
        submitUpNextItems()

        viewLifecycleOwner.lifecycleScope.launch {
            delay(DROPPED_EPISODE_TIMEOUT)
            if (droppedEpisodeUuid == episode.uuid) {
                Timber.w("The episode dropped on the now playing row didn't start playing")
                droppedEpisodeUuid = null
                upNextItems = playerViewModel.upNextLive.value.orEmpty()
                submitUpNextItems()
            }
        }
    }

    /** The queue can still report changes to the episode that was playing before the dropped one replaces it. */
    private fun isWaitingForDroppedEpisode(items: List<Any>): Boolean {
        val uuid = droppedEpisodeUuid ?: return false
        if ((items.firstOrNull() as? UpNextPlaying)?.episode?.uuid == uuid) {
            droppedEpisodeUuid = null
        }
        return droppedEpisodeUuid != null
    }

    private fun runPendingDropCleanup() {
        pendingDropCleanup?.invoke()
        pendingDropCleanup = null
    }

    private fun submitUpNextItems() {
        val recyclerView = realBinding?.recyclerView
        if (recyclerView != null && skipNextListAnimation) {
            skipNextListAnimation = false
            recyclerView.itemAnimator?.let { suppressedItemAnimator = it }
            recyclerView.itemAnimator = null
        }
        if (recyclerView == null || suppressedItemAnimator == null) {
            adapter.submitList(upNextItems)
            return
        }
        val submitNumber = ++listSubmitCount
        adapter.submitList(upNextItems) {
            recyclerView.doOnLayout {
                runPendingDropCleanup()
                // A newer list is still on its way, so leave restoring the animator to its own submit
                if (submitNumber != listSubmitCount) return@doOnLayout
                suppressedItemAnimator?.let { recyclerView.itemAnimator = it }
                suppressedItemAnimator = null
            }
        }
    }

    private fun close() {
        if (!requiredArgs.isEmbedded) {
            (activity as? FragmentHostListener)?.closeBottomSheet()
        } else {
            (parentFragment as? PlayerContainerFragment)?.upNextBottomSheetBehavior?.state = BottomSheetBehavior.STATE_COLLAPSED
        }
    }

    private fun isEmbeddedExpanded() = requiredArgs.isEmbedded &&
        (parentFragment as? PlayerContainerFragment)?.upNextBottomSheetBehavior?.state == BottomSheetBehavior.STATE_EXPANDED

    override fun onClearUpNext() {
        playerViewModel.clearUpNext(context = requireContext(), upNextSource = requiredArgs.source)
            .showClearUpNextConfirmationDialog(parentFragmentManager, tag = "up_next_clear_dialog")
    }

    override fun onDiscoverTapped() {
        if (requiredArgs.source == UpNextSource.NOW_PLAYING) {
            (activity as FragmentHostListener).closePlayer()
        } else if (requiredArgs.source == UpNextSource.MINI_PLAYER) {
            close()
        }
        eventHorizon.track(
            UpNextDiscoverButtonTappedEvent(
                source = requiredArgs.source.analyticsValue,
            ),
        )
        (activity as FragmentHostListener).openTab(VR.id.navigation_discover)
    }

    override fun onUpNextEpisodeStartDrag(viewHolder: RecyclerView.ViewHolder) {
        val itemTouchHelper = itemTouchHelper ?: return
        runPendingDropCleanup()
        itemTouchHelper.startDrag(viewHolder)
        viewHolder.setIsRecyclable(false)
        userDraggingStart = viewHolder.bindingAdapterPosition

        if (FeatureFlag.isEnabled(Feature.UP_NEXT_DRAG_TO_PLAY) && !multiSelectHelper.isMultiSelecting) {
            draggedViewHolder = viewHolder as? UpNextEpisodeViewHolder
            draggedEpisode = upNextItems.getOrNull(viewHolder.bindingAdapterPosition) as? BaseEpisode
            if (draggedEpisode != null) {
                dragToPlay.start()
            }
        }
    }

    override fun onEpisodePlayNow(episodeUuid: String) {
        playerViewModel.playEpisode(uuid = episodeUuid, sourceView = sourceView)
    }

    override fun isUpNextEpisodeDroppedToPlay() = dragToPlay.isDropped

    override fun onEpisodeActionsClick(episodeUuid: String, podcastUuid: String?) {
        if (settings.tapOnUpNextShouldPlay.value) {
            playerViewModel.playEpisode(uuid = episodeUuid, sourceView = sourceView)
        } else {
            (activity as? FragmentHostListener)?.openEpisodeDialog(
                episodeUuid = episodeUuid,
                source = EpisodeViewSource.UP_NEXT,
                podcastUuid = podcastUuid,
                forceDark = true,
                autoPlay = false,
            )
        }
    }

    override fun onEpisodeActionsLongPress(episodeUuid: String, podcastUuid: String?) {
        if (settings.tapOnUpNextShouldPlay.value) {
            (activity as? FragmentHostListener)?.openEpisodeDialog(
                episodeUuid = episodeUuid,
                source = EpisodeViewSource.UP_NEXT,
                podcastUuid = podcastUuid,
                forceDark = true,
                autoPlay = false,
            )
        } else {
            playerViewModel.playEpisode(uuid = episodeUuid, sourceView = sourceView)
        }
    }

    override fun onUpNextEpisodeMove(fromPosition: Int, toPosition: Int) {
        if (userRearrangingFrom == null) {
            userRearrangingFrom = fromPosition
        } else if (userRearrangingFrom != fromPosition) {
            Timber.d("Ignoring drag from $fromPosition because it doesn't match our dragging row")
            return
        }

        playingEpisodeAtStartOfDrag = playbackManager.upNextQueue.currentEpisode?.uuid

        Timber.d("Swapping $fromPosition to $toPosition")
        val listData = upNextItems.toMutableList()

        listData.add(toPosition, listData.removeAt(fromPosition))

        adapter.submitList(listData)
        upNextItems = listData.toList()

        userRearrangingFrom = toPosition
    }

    override fun onUpNextItemTouchHelperFinished(position: Int) {
        val isDroppedToPlay = dragToPlay.finish()
        val episode = draggedEpisode
        val startPosition = userDraggingStart
        draggedEpisode = null
        draggedViewHolder = null
        if (isDroppedToPlay && episode != null && startPosition != null && realBinding != null) {
            userRearrangingFrom = null
            userDraggingStart = null
            playingEpisodeAtStartOfDrag = null
            playDroppedEpisode(episode, startPosition)
            return
        }

        if (playingEpisodeAtStartOfDrag == playbackManager.upNextQueue.currentEpisode?.uuid) {
            playerViewModel.changeUpNextEpisodes(upNextItems.subList(1, upNextItems.size).filterIsInstance<BaseEpisode>())
        } else {
            playerViewModel.upNextLive.value?.let {
                upNextItems = it
                adapter.submitList(upNextItems)
            }
        }

        userDraggingStart?.let { dragStartPosition ->
            if (position != userDraggingStart) {
                eventHorizon.track(
                    UpNextQueueReorderedEvent(
                        slots = abs(position.minus(dragStartPosition)).toLong(),
                        direction = if (position > dragStartPosition) Down else Up,
                        isNext = position == UP_NEXT_ADAPTER_POSITION,
                        source = requiredArgs.source.analyticsValue,
                    ),
                )
            }
        }

        userRearrangingFrom = null
        userDraggingStart = null
        playingEpisodeAtStartOfDrag = null
    }

    override fun onNowPlayingClick() {
        (activity as? FragmentHostListener)?.openPlayer()
        close()
    }

    override fun scrollToTop(): Boolean {
        val canScroll = binding.recyclerView.canScrollVertically(-1)
        binding.recyclerView.quickScrollToTop()
        return canScroll
    }

    private fun showSortDialog() {
        if (childFragmentManager.findFragmentByTag("up-next-sort") != null) {
            return
        }
        UpNextSortFragment().show(childFragmentManager, "up-next-sort")
    }
}
