package au.com.shiftyjelly.pocketcasts.mvi

/**
 * The pure state transitions of a screen: given the current state and an action, return the new state and the effects
 * to run.
 *
 * A reducer has no dependencies. It never calls repositories, settings, analytics or navigation, and never sends
 * actions. Anything with a side effect is returned as an [MviEffect] instead.
 *
 * Implement it as a named `object`, separate from the ViewModel, so it can be unit tested on its own without building
 * the ViewModel or mocking its dependencies. It is a plain interface rather than a `fun interface` on purpose: a lambda
 * reducer could capture the ViewModel's dependencies, so it does not compile.
 */
interface MviReducer<State, Action : MviAction, Effect : MviEffect> {
    fun reduce(state: State, action: Action): ReduceResult<State, Effect>
}

/**
 * The new state and the effects to run, in order. The effects run before the new state is published.
 */
data class ReduceResult<State, Effect : MviEffect>(
    val state: State,
    val effects: List<Effect> = emptyList(),
)

/**
 * This state with no effects.
 */
fun <State, Effect : MviEffect> State.asResult(): ReduceResult<State, Effect> = ReduceResult(this)

/**
 * This state with [effects], run in the given order.
 */
fun <State, Effect : MviEffect> State.resultWithEffects(vararg effects: Effect): ReduceResult<State, Effect> {
    return ReduceResult(this, effects.toList())
}
