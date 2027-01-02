package au.com.shiftyjelly.pocketcasts.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.app.viewModels
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import au.com.shiftyjelly.pocketcasts.compose.AppThemeWithBackground
import au.com.shiftyjelly.pocketcasts.compose.CallOnce
import au.com.shiftyjelly.pocketcasts.compose.extensions.contentWithoutConsumedInsets
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.settings.autoarchive.AutoArchiveMviRoute
import au.com.shiftyjelly.pocketcasts.settings.autoarchive.AutoArchiveMviViewModel
import au.com.shiftyjelly.pocketcasts.settings.viewmodel.AutoArchiveFragmentViewModel
import au.com.shiftyjelly.pocketcasts.utils.extensions.pxToDp
import au.com.shiftyjelly.pocketcasts.utils.featureflag.Feature
import au.com.shiftyjelly.pocketcasts.utils.featureflag.FeatureFlag
import au.com.shiftyjelly.pocketcasts.views.fragments.BaseFragment
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class AutoArchiveFragment : BaseFragment() {

    @Inject
    lateinit var settings: Settings

    // Both ViewModels are created lazily, so only the one for the selected path is ever created.
    private val viewModel: AutoArchiveFragmentViewModel by viewModels()
    private val mviViewModel: AutoArchiveMviViewModel by viewModels()

    // Read once per Fragment entry and kept across recreation, so a flag change applies the next time
    // the screen is opened.
    private var useMvi = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        useMvi = savedInstanceState?.getBoolean(USE_MVI_KEY) ?: FeatureFlag.isEnabled(Feature.MVI_SCREENS)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(USE_MVI_KEY, useMvi)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ) = contentWithoutConsumedInsets {
        val bottomInset = settings.bottomInset.collectAsStateWithLifecycle(initialValue = 0)
        val onBackPress = { activity?.onBackPressedDispatcher?.onBackPressed() }

        AppThemeWithBackground(theme.activeTheme) {
            if (useMvi) {
                AutoArchiveMviRoute(
                    viewModel = mviViewModel,
                    bottomInset = bottomInset.value.pxToDp(LocalContext.current).dp,
                    onNavigateBack = { onBackPress() },
                )
            } else {
                CallOnce {
                    viewModel.trackOnViewShownEvent()
                }
                AutoArchiveSettingsPage(
                    viewModel = viewModel,
                    bottomInset = bottomInset.value.pxToDp(LocalContext.current).dp,
                    onBackPress = { onBackPress() },
                )
            }
        }
    }

    private companion object {
        const val USE_MVI_KEY = "auto_archive_use_mvi"
    }
}
