package au.com.shiftyjelly.pocketcasts.playlists.smart

import android.os.Bundle
import android.os.Parcelable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.fragment.app.viewModels
import androidx.fragment.compose.content
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import au.com.shiftyjelly.pocketcasts.compose.components.AnimatedNonNullVisibility
import au.com.shiftyjelly.pocketcasts.models.type.SmartRules.DownloadStatusRule
import au.com.shiftyjelly.pocketcasts.models.type.SmartRules.MediaTypeRule
import au.com.shiftyjelly.pocketcasts.models.type.SmartRules.ReleaseDateRule
import au.com.shiftyjelly.pocketcasts.utils.extensions.requireParcelable
import au.com.shiftyjelly.pocketcasts.views.fragments.BaseDialogFragment
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.withCreationCallback
import kotlinx.parcelize.Parcelize

@AndroidEntryPoint
internal class EditRulesFragment : BaseDialogFragment() {
    private val args get() = requireArguments().requireParcelable<Args>(NEW_INSTANCE_ARGS)

    private val viewModel by viewModels<EditRulesViewModel>(
        extrasProducer = {
            defaultViewModelCreationExtras.withCreationCallback<EditRulesViewModel.Factory> { factory ->
                factory.create(playlistUuid = args.playlistUuid)
            }
        },
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ) = content {
        DialogBox(
            modifier = Modifier.nestedScroll(rememberNestedScrollInteropConnection()),
        ) {
            val navController = rememberNavController()
            val listener = rememberNavigationListener()

            ClearTransientStateEffect(navController)

            AnimatedNonNullVisibility(
                item = viewModel.uiState.collectAsState().value,
                enter = fadeIn,
                exit = fadeOut,
            ) { uiState ->
                ManageSmartRulesPage(
                    playlistName = uiState.playlistTitle,
                    appliedRules = uiState.appliedRules,
                    rulesBuilder = uiState.rulesBuilder,
                    smartEpisodes = uiState.smartEpisodes,
                    smartStarredEpisodes = uiState.smartStarredEpisodes,
                    followedPodcasts = uiState.followedPodcasts,
                    followedPodcastUuids = uiState.followedPodcastUuids,
                    selectedPodcastCount = uiState.selectedPodcastCount,
                    starredEpisodeCount = uiState.starredEpisodeCount,
                    useEpisodeArtwork = uiState.useEpisodeArtwork,
                    podcastSearchState = viewModel.podcastSearchState.textState,
                    isPlaylistPreviewShown = uiState.areSmartRulesEdited,
                    navController = navController,
                    listener = listener,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    @Composable
    private fun rememberNavigationListener() = remember {
        object : ManageSmartRulesListener {
            override fun onChangeUseAllPodcasts(shouldUse: Boolean) = viewModel.useAllPodcasts(shouldUse)

            override fun onSelectPodcast(uuid: String) = viewModel.selectPodcast(uuid)

            override fun onDeselectPodcast(uuid: String) = viewModel.deselectPodcast(uuid)

            override fun onSelectAllPodcasts() = viewModel.selectAllPodcasts()

            override fun onDeselectAllPodcasts() = viewModel.deselectAllPodcasts()

            override fun onChangeUnplayedStatus(shouldUse: Boolean) = viewModel.useUnplayedEpisodes(shouldUse)

            override fun onChangeInProgressStatus(shouldUse: Boolean) = viewModel.useInProgressEpisodes(shouldUse)

            override fun onChangeCompletedStatus(shouldUse: Boolean) = viewModel.useCompletedEpisodes(shouldUse)

            override fun onUseReleaseDate(releaseDate: ReleaseDateRule) = viewModel.useReleaseDate(releaseDate)

            override fun onUseConstrainedDuration(shouldUse: Boolean) = viewModel.useConstrainedDuration(shouldUse)

            override fun onDecrementMinDuration() = viewModel.decrementMinDuration()

            override fun onIncrementMinDuration() = viewModel.incrementMinDuration()

            override fun onDecrementMaxDuration() = viewModel.decrementMaxDuration()

            override fun onIncrementMaxDuration() = viewModel.incrementMaxDuration()

            override fun onUseDownloadStatus(downloadStatus: DownloadStatusRule) = viewModel.useDownloadStatus(downloadStatus)

            override fun onUseMediaType(mediaType: MediaTypeRule) = viewModel.useMediaType(mediaType)

            override fun onUseStarredEpisodes(shouldUse: Boolean) = viewModel.useStarredEpisodes(shouldUse)

            override fun onApplyRule(rule: RuleType) = viewModel.applyRule(rule)

            override fun createPlaylistCallback() = null

            override fun onClose() = dismiss()
        }
    }

    @Composable
    private fun ClearTransientStateEffect(navController: NavController) {
        var currentRoute by rememberSaveable { mutableStateOf<String?>(null) }
        LaunchedEffect(navController) {
            navController.currentBackStackEntryFlow.collect { entry ->
                val newRoute = entry.destination.route
                if (currentRoute != newRoute) {
                    currentRoute = newRoute
                    viewModel.clearTransientRules()
                    viewModel.podcastSearchState.textState.clearText()
                }
            }
        }
    }

    @Parcelize
    private class Args(
        val playlistUuid: String,
    ) : Parcelable

    companion object {
        private const val NEW_INSTANCE_ARGS = "SmartRulesEditFragmentArgs"

        fun newInstance(playlistUuid: String) = EditRulesFragment().apply {
            arguments = Bundle().apply {
                putParcelable(NEW_INSTANCE_ARGS, Args(playlistUuid))
            }
        }
    }
}

private val fadeIn = fadeIn()
private val fadeOut = fadeOut()
