package au.com.shiftyjelly.pocketcasts.lint

import com.android.tools.lint.checks.infrastructure.LintDetectorTest
import com.android.tools.lint.checks.infrastructure.TestFile
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Issue

class MviReducerPurityDetectorTest : LintDetectorTest() {
    override fun getDetector(): Detector = MviReducerPurityDetector()

    override fun getIssues(): List<Issue> = listOf(MviReducerPurityDetector.DEPENDENCIES, MviReducerPurityDetector.MUTABLE_STATE)

    fun testObjectReducerIsClean() {
        lint().files(mviStubs, screenTypes, kotlin(CLEAN_REDUCER), cleanViewModel).allowMissingSdk().run().expectClean()
    }

    fun testReducerWithConstructorDependencies() {
        lint().files(
            mviStubs,
            screenTypes,
            kotlin(
                """
                package test

                import au.com.shiftyjelly.pocketcasts.mvi.MviReducer
                import au.com.shiftyjelly.pocketcasts.mvi.ReduceResult

                class Repository

                class CounterReducer(private val repository: Repository) : MviReducer<CounterState, CounterAction, CounterEffect> {
                    override fun reduce(state: CounterState, action: CounterAction) = ReduceResult<CounterState, CounterEffect>(state)
                }
                """,
            ).indented(),
        ).allowMissingSdk().run()
            .expectErrorCount(1)
            .expectContains("A reducer must not take constructor parameters")
            .expectContains("[MviReducerDependencies]")
    }

    fun testReducerWithAVar() {
        lint().files(
            mviStubs,
            screenTypes,
            kotlin(
                """
                package test

                import au.com.shiftyjelly.pocketcasts.mvi.MviReducer
                import au.com.shiftyjelly.pocketcasts.mvi.ReduceResult

                object CounterReducer : MviReducer<CounterState, CounterAction, CounterEffect> {
                    private var calls = 0

                    override fun reduce(state: CounterState, action: CounterAction): ReduceResult<CounterState, CounterEffect> {
                        calls++
                        return ReduceResult(state)
                    }
                }
                """,
            ).indented(),
        ).allowMissingSdk().run()
            .expectErrorCount(1)
            .expectContains("A reducer must not keep state in a var")
            .expectContains("[MviReducerMutableState]")
    }

    fun testReducerWithAMutableCollection() {
        lint().files(
            mviStubs,
            screenTypes,
            kotlin(
                """
                package test

                import au.com.shiftyjelly.pocketcasts.mvi.MviReducer
                import au.com.shiftyjelly.pocketcasts.mvi.ReduceResult

                object CounterReducer : MviReducer<CounterState, CounterAction, CounterEffect> {
                    private val seen = mutableListOf<CounterAction>()

                    override fun reduce(state: CounterState, action: CounterAction): ReduceResult<CounterState, CounterEffect> {
                        seen += action
                        return ReduceResult(state)
                    }
                }
                """,
            ).indented(),
        ).allowMissingSdk().run()
            .expectErrorCount(1)
            .expectContains("mutable collection, flow or atomic")
    }

    fun testReducerWithConstantsIsClean() {
        lint().files(
            mviStubs,
            screenTypes,
            kotlin(
                """
                package test

                import au.com.shiftyjelly.pocketcasts.mvi.MviReducer
                import au.com.shiftyjelly.pocketcasts.mvi.ReduceResult

                object CounterReducer : MviReducer<CounterState, CounterAction, CounterEffect> {
                    private const val MAX = 10
                    private val defaults = listOf(1, 2, 3)

                    override fun reduce(state: CounterState, action: CounterAction): ReduceResult<CounterState, CounterEffect> {
                        return ReduceResult(state.copy(count = minOf(state.count + defaults.size, MAX)))
                    }
                }
                """,
            ).indented(),
        ).allowMissingSdk().run().expectClean()
    }

    fun testAnonymousObjectReducer() {
        lint().files(
            mviStubs,
            screenTypes,
            kotlin(
                """
                package test

                import au.com.shiftyjelly.pocketcasts.mvi.MviReducer
                import au.com.shiftyjelly.pocketcasts.mvi.ReduceResult

                val counterReducer = object : MviReducer<CounterState, CounterAction, CounterEffect> {
                    override fun reduce(state: CounterState, action: CounterAction) = ReduceResult<CounterState, CounterEffect>(state)
                }
                """,
            ).indented(),
        ).allowMissingSdk().run()
            .expectErrorCount(1)
            .expectContains("An anonymous reducer")
    }

    fun testViewModelThatIsItsOwnReducer() {
        lint().files(
            mviStubs,
            screenTypes,
            kotlin(
                """
                package test

                import au.com.shiftyjelly.pocketcasts.mvi.MviReducer
                import au.com.shiftyjelly.pocketcasts.mvi.MviViewModel
                import au.com.shiftyjelly.pocketcasts.mvi.ReduceResult
                import au.com.shiftyjelly.pocketcasts.mvi.identityUiStateMapper

                class CounterViewModel :
                    MviViewModel<CounterState, CounterState, CounterAction, CounterAction, CounterEffect>(
                        CounterState(),
                        CounterReducer,
                        identityUiStateMapper(),
                    ),
                    MviReducer<CounterState, CounterAction, CounterEffect> {
                    override fun reduce(state: CounterState, action: CounterAction) = ReduceResult<CounterState, CounterEffect>(state)
                }
                """,
            ).indented(),
            kotlin(CLEAN_REDUCER).indented(),
        ).allowMissingSdk().run()
            .expectErrorCount(1)
            .expectContains("This ViewModel is its own reducer")
    }

    private companion object {
        val CLEAN_REDUCER = """
            package test

            import au.com.shiftyjelly.pocketcasts.mvi.MviReducer
            import au.com.shiftyjelly.pocketcasts.mvi.ReduceResult

            object CounterReducer : MviReducer<CounterState, CounterAction, CounterEffect> {
                override fun reduce(state: CounterState, action: CounterAction): ReduceResult<CounterState, CounterEffect> {
                    return ReduceResult(state.copy(count = state.count + 1))
                }
            }
        """.trimIndent()

        val mviStubs: TestFile = kotlin(
            """
            package au.com.shiftyjelly.pocketcasts.mvi

            interface MviAction

            interface MviEffect

            data class ReduceResult<State, Effect : MviEffect>(val state: State, val effects: List<Effect> = emptyList())

            interface MviReducer<State, Action : MviAction, Effect : MviEffect> {
                fun reduce(state: State, action: Action): ReduceResult<State, Effect>
            }

            interface MviUiStateMapper<State, UiState> {
                fun map(state: State): UiState
            }

            fun <State> identityUiStateMapper(): MviUiStateMapper<State, State> = object : MviUiStateMapper<State, State> {
                override fun map(state: State): State = state
            }

            abstract class MviViewModel<State, UiState, Action : MviAction, UiAction : Action, Effect : MviEffect>(
                initialState: State,
                reducer: MviReducer<State, Action, Effect>,
                uiStateMapper: MviUiStateMapper<State, UiState>,
            )
            """,
        ).indented()

        val screenTypes: TestFile = kotlin(
            """
            package test

            import au.com.shiftyjelly.pocketcasts.mvi.MviAction
            import au.com.shiftyjelly.pocketcasts.mvi.MviEffect

            data class CounterState(val count: Int = 0)

            sealed interface CounterAction : MviAction

            sealed interface CounterEffect : MviEffect
            """,
        ).indented()

        val cleanViewModel: TestFile = kotlin(
            """
            package test

            import au.com.shiftyjelly.pocketcasts.mvi.MviViewModel
            import au.com.shiftyjelly.pocketcasts.mvi.identityUiStateMapper

            class CounterViewModel : MviViewModel<CounterState, CounterState, CounterAction, CounterAction, CounterEffect>(
                initialState = CounterState(),
                reducer = CounterReducer,
                uiStateMapper = identityUiStateMapper(),
            )
            """,
        ).indented()
    }
}
