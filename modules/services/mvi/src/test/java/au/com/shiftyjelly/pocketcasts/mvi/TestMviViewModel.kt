package au.com.shiftyjelly.pocketcasts.mvi

import kotlinx.coroutines.flow.Flow

internal data class CounterState(
    val count: Int = 0,
)

internal sealed interface CounterAction : MviAction

internal sealed interface CounterUiAction :
    CounterAction,
    MviUiAction {
    data object Increment : CounterUiAction

    data object Save : CounterUiAction

    data object Reload : CounterUiAction

    data object Close : CounterUiAction
}

internal sealed interface CounterInternalAction : CounterAction {
    data class Loaded(val count: Int) : CounterInternalAction
}

internal sealed interface CounterEffect : MviEffect

internal sealed interface CounterInternalEffect : CounterEffect {
    data class Persist(val count: Int) : CounterInternalEffect

    data object Track : CounterInternalEffect

    data object LoadNow : CounterInternalEffect
}

internal sealed interface CounterUiEffect :
    CounterEffect,
    MviUiEffect {
    data object NavigateBack : CounterUiEffect
}

internal object CounterReducer : MviReducer<CounterState, CounterAction, CounterEffect> {
    override fun reduce(state: CounterState, action: CounterAction): ReduceResult<CounterState, CounterEffect> = when (action) {
        CounterUiAction.Increment -> state.copy(count = state.count + 1).asResult()
        CounterUiAction.Save -> state.resultWithEffects(CounterInternalEffect.Persist(state.count), CounterInternalEffect.Track)
        CounterUiAction.Reload -> state.resultWithEffects(CounterInternalEffect.LoadNow, CounterInternalEffect.Track)
        CounterUiAction.Close -> state.resultWithEffects(CounterUiEffect.NavigateBack)
        is CounterInternalAction.Loaded -> state.copy(count = action.count).resultWithEffects(CounterInternalEffect.Persist(action.count))
    }
}

/**
 * A minimal screen used to test [MviViewModel]. It records each internal effect with the state that was published
 * when the effect ran. [CounterInternalEffect.LoadNow] sends an internal action straight from the effect handler, the
 * case the shared action stream must keep in order.
 */
internal class CounterViewModel(
    vararg actionSources: Flow<CounterAction>,
) : MviViewModel<CounterState, CounterState, CounterAction, CounterUiAction, CounterEffect>(
    initialState = CounterState(),
    reducer = CounterReducer,
    uiStateMapper = identityUiStateMapper(),
) {
    val handledEffects = mutableListOf<Pair<CounterEffect, CounterState>>()

    init {
        setupActionFlows(*actionSources)
    }

    fun load(count: Int) = onInternalAction(CounterInternalAction.Loaded(count))

    fun sendUiActionAsInternal() = onInternalAction(CounterUiAction.Increment)

    override fun handleInternalEffect(effect: CounterEffect) {
        when (effect) {
            is CounterInternalEffect -> {
                handledEffects += effect to uiState.value
                if (effect == CounterInternalEffect.LoadNow) {
                    onInternalAction(CounterInternalAction.Loaded(count = 42))
                }
            }

            is CounterUiEffect -> uiEffectInInternalLayerError(effect)
        }
    }
}

internal data class CounterLabel(
    val text: String,
)

internal object CounterLabelMapper : MviUiStateMapper<CounterState, CounterLabel> {
    override fun map(state: CounterState) = CounterLabel(text = "Count: ${state.count}")
}

/**
 * A screen that renders a mapped UI state instead of its reducer state.
 */
internal class CounterLabelViewModel :
    MviViewModel<CounterState, CounterLabel, CounterAction, CounterUiAction, CounterEffect>(
        initialState = CounterState(),
        reducer = CounterReducer,
        uiStateMapper = CounterLabelMapper,
    ) {
    init {
        setupActionFlows()
    }

    override fun handleInternalEffect(effect: CounterEffect) = Unit
}
