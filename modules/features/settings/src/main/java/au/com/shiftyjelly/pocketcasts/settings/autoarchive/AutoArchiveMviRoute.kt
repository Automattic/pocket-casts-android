package au.com.shiftyjelly.pocketcasts.settings.autoarchive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import au.com.shiftyjelly.pocketcasts.compose.CallOnce
import au.com.shiftyjelly.pocketcasts.compose.mvi.HandleUiEffects
import au.com.shiftyjelly.pocketcasts.compose.mvi.collectUiState
import au.com.shiftyjelly.pocketcasts.mvi.internalEffectInUiLayerError

/**
 * Connects [AutoArchiveMviViewModel] to the stateless [AutoArchiveScreen].
 *
 * Screen-shown analytics use [CallOnce], like the MVVM screen: the event fires once per Fragment instance and is
 * not sent again after rotation or process death, because the guard is saved with the composition state.
 *
 * Navigation stays with the caller: [onNavigateBack] is invoked for [AutoArchiveUiEffect.NavigateBack].
 */
@Composable
internal fun AutoArchiveMviRoute(
    viewModel: AutoArchiveMviViewModel,
    bottomInset: Dp,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CallOnce {
        viewModel.onUiAction(AutoArchiveUiAction.ScreenShown)
    }

    val uiState by viewModel.collectUiState()

    viewModel.HandleUiEffects { effect ->
        when (effect) {
            AutoArchiveUiEffect.NavigateBack -> onNavigateBack()
            is AutoArchiveInternalEffect -> internalEffectInUiLayerError(effect)
        }
    }

    AutoArchiveScreen(
        uiState = uiState,
        bottomInset = bottomInset,
        onUiAction = viewModel::onUiAction,
        modifier = modifier,
    )
}
