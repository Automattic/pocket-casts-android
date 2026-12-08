package au.com.shiftyjelly.pocketcasts.mvi

/**
 * Turns the state the reducer works with into the state the screen renders, so display decisions such as which label
 * or option to show are made, and tested, outside the composable.
 *
 * Implement it as a named `object` or class, separate from the ViewModel, and keep [map] a pure function of the
 * state: [MviViewModel] calls it for every new state. Return equal UI states for equal states, so the screen only
 * recomposes when something it shows has changed.
 *
 * A screen whose state is already what it renders uses [identityUiStateMapper].
 */
interface MviUiStateMapper<State, UiState> {
    fun map(state: State): UiState
}

/**
 * A mapper that returns the state unchanged, for a screen whose state is already what it renders.
 */
fun <State> identityUiStateMapper(): MviUiStateMapper<State, State> = IdentityUiStateMapper()

private class IdentityUiStateMapper<State> : MviUiStateMapper<State, State> {
    override fun map(state: State): State = state
}
