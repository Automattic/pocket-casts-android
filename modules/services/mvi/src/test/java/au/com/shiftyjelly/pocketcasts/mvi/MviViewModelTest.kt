package au.com.shiftyjelly.pocketcasts.mvi

import app.cash.turbine.test
import au.com.shiftyjelly.pocketcasts.sharedtest.MainCoroutineRule
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MviViewModelTest {
    @get:Rule
    val coroutineRule = MainCoroutineRule()

    // Created lazily, after the rule has replaced the main dispatcher that viewModelScope uses.
    private val viewModel by lazy { CounterViewModel() }

    @Test
    fun `exposes the initial state`() {
        assertEquals(CounterState(count = 0), viewModel.uiState.value)
    }

    @Test
    fun `ui action publishes the reduced state`() {
        viewModel.onUiAction(CounterUiAction.Increment)
        viewModel.onUiAction(CounterUiAction.Increment)

        assertEquals(CounterState(count = 2), viewModel.uiState.value)
    }

    @Test
    fun `ui state is the mapped reducer state`() {
        val viewModel = CounterLabelViewModel()
        assertEquals(CounterLabel(text = "Count: 0"), viewModel.uiState.value)

        viewModel.onUiAction(CounterUiAction.Increment)

        assertEquals(CounterLabel(text = "Count: 1"), viewModel.uiState.value)
    }

    @Test
    fun `identity mapper returns the state unchanged`() {
        val state = CounterState(count = 3)

        assertEquals(state, identityUiStateMapper<CounterState>().map(state))
    }

    @Test
    fun `internal effects run in order`() {
        viewModel.onUiAction(CounterUiAction.Increment)
        viewModel.onUiAction(CounterUiAction.Save)

        assertEquals(
            listOf(
                CounterInternalEffect.Persist(count = 1) to CounterState(count = 1),
                CounterInternalEffect.Track to CounterState(count = 1),
            ),
            viewModel.handledEffects,
        )
    }

    @Test
    fun `effects run before the new state is published`() {
        viewModel.load(count = 7)

        assertEquals(listOf(CounterInternalEffect.Persist(count = 7) to CounterState(count = 0)), viewModel.handledEffects)
        assertEquals(CounterState(count = 7), viewModel.uiState.value)
    }

    @Test
    fun `an action sent from an effect handler waits until the current action's effects have run`() {
        viewModel.onUiAction(CounterUiAction.Reload)

        assertEquals(
            listOf(
                CounterInternalEffect.LoadNow,
                CounterInternalEffect.Track,
                CounterInternalEffect.Persist(count = 42),
            ),
            viewModel.handledEffects.map { (effect, _) -> effect },
        )
        assertEquals(CounterState(count = 42), viewModel.uiState.value)
    }

    @Test
    fun `external action sources are reduced like other actions`() = runTest {
        val source = MutableSharedFlow<CounterAction>()
        val viewModel = CounterViewModel(source)

        source.emit(CounterInternalAction.Loaded(count = 5))

        assertEquals(CounterState(count = 5), viewModel.uiState.value)
    }

    @Test
    fun `ui effects go to the ui and not to the internal handler`() = runTest {
        viewModel.onUiAction(CounterUiAction.Close)

        assertTrue(viewModel.handledEffects.isEmpty())
        viewModel.uiEffects.test {
            assertEquals(CounterUiEffect.NavigateBack, awaitItem())
            expectNoEvents()
        }
    }

    @Test
    fun `ui effects wait for a collector and are not replayed`() = runTest {
        viewModel.onUiAction(CounterUiAction.Close)
        viewModel.onUiAction(CounterUiAction.Close)

        viewModel.uiEffects.test {
            assertEquals(CounterUiEffect.NavigateBack, awaitItem())
            assertEquals(CounterUiEffect.NavigateBack, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        viewModel.uiEffects.test {
            expectNoEvents()
        }
    }

    @Test
    fun `internal action rejects a ui action`() {
        assertThrows(IllegalArgumentException::class.java) {
            viewModel.sendUiActionAsInternal()
        }
        assertEquals(CounterState(count = 0), viewModel.uiState.value)
    }

    @Test
    fun `state is not available until setupActionFlows is called`() {
        val viewModel = object : MviViewModel<CounterState, CounterState, CounterAction, CounterUiAction, CounterEffect>(
            initialState = CounterState(),
            reducer = CounterReducer,
            uiStateMapper = identityUiStateMapper(),
        ) {
            override fun handleInternalEffect(effect: CounterEffect) = Unit
        }

        assertThrows(IllegalStateException::class.java) {
            viewModel.uiState
        }
    }

    @Test
    fun `result helpers build the state and ordered effects`() {
        val state = CounterState(count = 3)

        assertEquals(ReduceResult<CounterState, CounterEffect>(state), state.asResult<CounterState, CounterEffect>())
        assertEquals(
            ReduceResult<CounterState, CounterEffect>(state, listOf(CounterInternalEffect.Track, CounterUiEffect.NavigateBack)),
            state.resultWithEffects<CounterState, CounterEffect>(CounterInternalEffect.Track, CounterUiEffect.NavigateBack),
        )
    }
}
