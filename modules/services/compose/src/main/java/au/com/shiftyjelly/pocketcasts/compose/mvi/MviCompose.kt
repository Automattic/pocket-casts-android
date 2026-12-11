package au.com.shiftyjelly.pocketcasts.compose.mvi

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import au.com.shiftyjelly.pocketcasts.mvi.MviEffect
import au.com.shiftyjelly.pocketcasts.mvi.MviUiEffect
import au.com.shiftyjelly.pocketcasts.mvi.MviViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Collects [MviViewModel.uiState] while the screen is at least started.
 */
@Composable
fun <UiState> MviViewModel<*, UiState, *, *, *>.collectUiState(): State<UiState> = uiState.collectAsStateWithLifecycle()

/**
 * Delivers each [MviUiEffect] to [onUiEffect] while the screen is at least started. Effects sent while the screen is
 * stopped wait until it starts again, so a Fragment never navigates after its state is saved. Collecting on
 * [Dispatchers.Main.immediate] means an effect is not lost when the screen stops just as the effect arrives.
 */
@Composable
fun <Effect : MviEffect> MviViewModel<*, *, *, *, Effect>.HandleUiEffects(onUiEffect: (Effect) -> Unit) {
    val currentOnUiEffect by rememberUpdatedState(onUiEffect)
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(this, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            withContext(Dispatchers.Main.immediate) {
                uiEffects.collect { effect -> currentOnUiEffect(effect) }
            }
        }
    }
}
