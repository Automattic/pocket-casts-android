package au.com.shiftyjelly.pocketcasts.compose.mvi

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.testing.TestLifecycleOwner
import au.com.shiftyjelly.pocketcasts.mvi.internalEffectInUiLayerError
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HandleUiEffectsTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private val viewModel = CounterViewModel()
    private val received = mutableListOf<CounterEffect>()

    @Test
    fun `delivers ui effects while the screen is started`() {
        val lifecycleOwner = TestLifecycleOwner(Lifecycle.State.RESUMED)
        setContent(lifecycleOwner)

        composeTestRule.runOnIdle { viewModel.onUiAction(CounterUiAction.Close) }
        composeTestRule.waitForIdle()

        assertEquals(listOf(CounterUiEffect.NavigateBack), received)
    }

    @Test
    fun `holds ui effects while the screen is stopped and delivers them when it starts`() {
        val lifecycleOwner = TestLifecycleOwner(Lifecycle.State.CREATED)
        setContent(lifecycleOwner)

        composeTestRule.runOnIdle { viewModel.onUiAction(CounterUiAction.Close) }
        composeTestRule.waitForIdle()
        assertEquals(emptyList<CounterEffect>(), received)

        composeTestRule.runOnIdle { lifecycleOwner.currentState = Lifecycle.State.STARTED }
        composeTestRule.waitForIdle()

        assertEquals(listOf(CounterUiEffect.NavigateBack), received)
    }

    @Test
    fun `collects the state`() {
        val lifecycleOwner = TestLifecycleOwner(Lifecycle.State.RESUMED)
        var count = -1
        composeTestRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                count = viewModel.collectUiState().value.count
            }
        }

        composeTestRule.runOnIdle { viewModel.onUiAction(CounterUiAction.Increment) }
        composeTestRule.waitForIdle()

        assertEquals(1, count)
    }

    private fun setContent(lifecycleOwner: TestLifecycleOwner) {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                viewModel.HandleUiEffects { effect ->
                    when (effect) {
                        is CounterUiEffect -> received += effect
                        is CounterInternalEffect -> internalEffectInUiLayerError(effect)
                    }
                }
            }
        }
    }
}
