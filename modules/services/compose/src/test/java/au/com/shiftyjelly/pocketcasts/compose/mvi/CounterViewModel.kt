package au.com.shiftyjelly.pocketcasts.compose.mvi

import au.com.shiftyjelly.pocketcasts.mvi.MviEffect
import au.com.shiftyjelly.pocketcasts.mvi.MviReducer
import au.com.shiftyjelly.pocketcasts.mvi.MviUiAction
import au.com.shiftyjelly.pocketcasts.mvi.MviUiEffect
import au.com.shiftyjelly.pocketcasts.mvi.MviViewModel
import au.com.shiftyjelly.pocketcasts.mvi.asResult
import au.com.shiftyjelly.pocketcasts.mvi.identityUiStateMapper
import au.com.shiftyjelly.pocketcasts.mvi.resultWithEffects
import au.com.shiftyjelly.pocketcasts.mvi.uiEffectInInternalLayerError

internal data class CounterState(
    val count: Int = 0,
)

internal sealed interface CounterUiAction : MviUiAction {
    data object Increment : CounterUiAction

    data object Close : CounterUiAction
}

internal sealed interface CounterEffect : MviEffect

internal sealed interface CounterInternalEffect : CounterEffect {
    data object Track : CounterInternalEffect
}

internal sealed interface CounterUiEffect :
    CounterEffect,
    MviUiEffect {
    data object NavigateBack : CounterUiEffect
}

internal object CounterReducer : MviReducer<CounterState, CounterUiAction, CounterEffect> {
    override fun reduce(state: CounterState, action: CounterUiAction) = when (action) {
        CounterUiAction.Increment -> state.copy(count = state.count + 1).asResult<CounterState, CounterEffect>()
        CounterUiAction.Close -> state.resultWithEffects<CounterState, CounterEffect>(CounterUiEffect.NavigateBack)
    }
}

/**
 * A minimal screen used to test the Compose extensions for [MviViewModel].
 */
internal class CounterViewModel :
    MviViewModel<CounterState, CounterState, CounterUiAction, CounterUiAction, CounterEffect>(
        initialState = CounterState(),
        reducer = CounterReducer,
        uiStateMapper = identityUiStateMapper(),
    ) {
    init {
        setupActionFlows()
    }

    override fun handleInternalEffect(effect: CounterEffect) {
        when (effect) {
            is CounterInternalEffect -> Unit
            is CounterUiEffect -> uiEffectInInternalLayerError(effect)
        }
    }
}
