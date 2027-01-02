package au.com.shiftyjelly.pocketcasts.mvi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Base ViewModel for MVI screens:
 *
 * - the UI sends [MviUiAction]s to [onUiAction] and renders the single [uiState];
 * - a pure [MviReducer], a separate object that is tested without the ViewModel, turns each action into a new state
 *   and a list of [MviEffect]s;
 * - an [MviUiStateMapper], also separate, turns that state into the [uiState] the screen renders;
 * - [MviUiEffect]s go to the UI once, through [uiEffects]; every other effect goes to [handleInternalEffect].
 *
 * Every action goes through one stream: UI actions, internal actions and the external sources passed
 * to [setupActionFlows] are merged, and a single collector reduces each action and runs all of its effects before it
 * takes the next one. Actions are never handled inside another action, even when [handleInternalEffect] sends one.
 * Subclasses must call [setupActionFlows] in their `init` block.
 *
 * Effects never depend on the UI collecting anything: internal effects run in the ViewModel, and UI effects wait in a
 * buffer until the UI collects them.
 *
 * Actions and effects are logged by class name only, so their contents (which can hold user data) never reach the log.
 * Timber only logs in debug builds.
 *
 * This module has no Compose dependency. Compose screens use the `collectUiState()` and `HandleUiEffects {}` extensions
 * from the `compose` module, package `au.com.shiftyjelly.pocketcasts.compose.mvi`.
 *
 * @param State the state the reducer works with. Use a single immutable data class, or a sealed interface for distinct
 * modes.
 * @param UiState the state the screen renders, mapped from [State] by the [MviUiStateMapper]. Use [State] itself, with
 * [identityUiStateMapper], when there is nothing to map.
 * @param Action every action the reducer handles: the UI actions plus any internal actions.
 * @param UiAction the actions the UI may send. Use [Action] itself when there are no internal actions.
 * @param Effect every effect the reducer returns.
 */
abstract class MviViewModel<State, UiState, Action : MviAction, UiAction : Action, Effect : MviEffect>(
    private val initialState: State,
    private val reducer: MviReducer<State, Action, Effect>,
    private val uiStateMapper: MviUiStateMapper<State, UiState>,
) : ViewModel() {
    private val logTag = this::class.java.simpleName

    private val uiActions = MutableSharedFlow<Action>()
    private val internalActions = MutableSharedFlow<Action>()

    private lateinit var uiStateFlow: StateFlow<UiState>

    /**
     * The state the screen renders: the reducer's state, mapped by the [MviUiStateMapper]. Available once the subclass
     * has called [setupActionFlows].
     */
    val uiState: StateFlow<UiState>
        get() {
            check(::uiStateFlow.isInitialized) { "Call setupActionFlows() in the init block of $logTag" }
            return uiStateFlow
        }

    private val uiEffectsChannel = Channel<Effect>(
        capacity = Channel.BUFFERED,
        onBufferOverflow = BufferOverflow.SUSPEND,
    )

    /**
     * One-shot UI effects. Each effect is delivered to one collector and is not replayed. Compose screens use the
     * `HandleUiEffects {}` extension, which only collects while the screen is started.
     */
    val uiEffects: Flow<Effect> = uiEffectsChannel.receiveAsFlow()

    /**
     * Starts handling actions. Call it once, in the subclass's `init` block, after any properties the effects use.
     *
     * @param actionSources streams that feed actions from outside the UI, such as repository flows mapped to internal
     * actions. Keep the mapping to a plain conversion: do the work in an effect.
     *
     * Actions are handled from the start, whether or not the UI is collecting [uiState], so no action is lost and the
     * state is never reset. A screen that should only load data while it is visible delays its own source instead.
     */
    protected fun setupActionFlows(vararg actionSources: Flow<Action>) {
        check(!::uiStateFlow.isInitialized) { "setupActionFlows() was already called in $logTag" }
        uiStateFlow = merge(uiActions, internalActions, *actionSources)
            .onEach { action -> logAction(action) }
            .scan(initialState) { state, action ->
                val result = reducer.reduce(state, action)
                handleEffects(result.effects)
                result.state
            }
            .map(uiStateMapper::map)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = uiStateMapper.map(initialState),
            )
    }

    /**
     * Handles an action from the UI.
     */
    fun onUiAction(action: UiAction) {
        viewModelScope.launch {
            uiActions.emit(action)
        }
    }

    /**
     * Handles an action that does not come from the UI, such as the result of asynchronous work started by an effect.
     * Never call it from the reducer.
     */
    protected fun onInternalAction(action: Action) {
        require(action !is MviUiAction) { "UI action sent as an internal action: ${action::class.java.simpleName}" }
        viewModelScope.launch {
            internalActions.emit(action)
        }
    }

    /**
     * Runs an effect that is not an [MviUiEffect]: saving data, analytics, starting work. Use
     * [uiEffectInInternalLayerError] for the UI effects in the `when`.
     *
     * Take what the effect needs from the effect itself, not from [uiState]: an action's effects run before its new
     * state is published, and an external source that emits straight away runs them before [setupActionFlows] returns,
     * when [uiState] is not available yet.
     */
    protected abstract fun handleInternalEffect(effect: Effect)

    private suspend fun handleEffects(effects: List<Effect>) {
        effects.forEach { effect ->
            if (effect is MviUiEffect) {
                Timber.tag(logTag).d("[UI effect] ${effect::class.java.simpleName}")
                uiEffectsChannel.send(effect)
            } else {
                Timber.tag(logTag).d("[Effect] ${effect::class.java.simpleName}")
                handleInternalEffect(effect)
            }
        }
    }

    private fun logAction(action: Action) {
        val actionType = if (action is MviUiAction) "UI action" else "Action"
        Timber.tag(logTag).d("[$actionType] ${action::class.java.simpleName}")
    }
}
