package au.com.shiftyjelly.pocketcasts.compose.components

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SyncedTextFieldStateTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private val field get() = composeTestRule.onNode(hasSetTextAction())
    private val reported = mutableListOf<String>()
    private var hoistedText by mutableStateOf("")

    @Test
    fun `keeps newer typing when an older value arrives late`() {
        setContent()
        field.performTextInput("a")
        composeTestRule.waitForIdle()
        field.performTextInput("b")
        composeTestRule.waitForIdle()

        hoistedText = "a"
        field.assertTextEquals("ab")

        hoistedText = "ab"
        field.assertTextEquals("ab")
        assertEquals(listOf("a", "ab"), reported)
    }

    @Test
    fun `applies external changes without reporting them`() {
        setContent()
        field.performTextInput("abc")
        composeTestRule.waitForIdle()
        hoistedText = "abc"
        composeTestRule.waitForIdle()

        hoistedText = ""

        field.assertTextEquals("")
        assertEquals(listOf("abc"), reported)
    }

    @Test
    fun `truncates text over the limit`() {
        setContent(InputTransformation.truncate(3))

        field.performTextInput("abcdef")

        field.assertTextEquals("abc")
        assertEquals(listOf("abc"), reported)
    }

    private fun setContent(inputTransformation: InputTransformation? = null) {
        composeTestRule.setContent {
            BasicTextField(
                state = rememberSyncedTextFieldState(hoistedText) { reported += it },
                inputTransformation = inputTransformation,
            )
        }
    }
}
