package au.com.shiftyjelly.pocketcasts.compose.components

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.AnnotatedString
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

    @Test
    fun `trims surrounding whitespace`() {
        setContent(InputTransformation.trim())

        field.performTextInput(" a b ")

        field.assertTextEquals("a b")
        assertEquals(listOf("a b"), reported)
    }

    @Test
    fun `removes line breaks`() {
        setContent(InputTransformation.removeNewLines())

        field.performTextInput("a\r\nb\n")

        field.assertTextEquals("ab")
        assertEquals(listOf("ab"), reported)
    }

    @Test
    fun `flush reports pending text once`() {
        val synced = SyncedTextFieldState("") { reported += it }
        synced.state.setTextAndPlaceCursorAtEnd("abc")

        synced.flush()
        synced.flush()

        assertEquals(listOf("abc"), reported)
    }

    @Test
    fun `form field reports pending text before the keyboard action`() {
        assertTextReportedBeforeImeAction { onImeAction ->
            FormField(
                value = hoistedText,
                placeholder = "",
                onValueChange = { hoistedText = it },
                onImeAction = onImeAction,
            )
        }
    }

    @Test
    fun `password field reports pending text before the keyboard action`() {
        assertTextReportedBeforeImeAction { onImeAction ->
            PasswordField(
                password = hoistedText,
                enabled = true,
                isError = false,
                isCreatingAccount = false,
                onImeAction = onImeAction,
                onUpdatePassword = { hoistedText = it },
            )
        }
    }

    @Test
    fun `search bar reports pending text before the keyboard action`() {
        assertTextReportedBeforeImeAction { onImeAction ->
            SearchBar(
                text = hoistedText,
                placeholder = "",
                onTextChange = { hoistedText = it },
                onSearch = onImeAction,
            )
        }
    }

    private fun assertTextReportedBeforeImeAction(content: @Composable (onImeAction: () -> Unit) -> Unit) {
        var textAtImeAction: String? = null
        composeTestRule.setContent {
            content { textAtImeAction = hoistedText }
        }
        val semantics = field.fetchSemanticsNode().config

        // performImeAction() waits for idle first, which would report the text even without a flush
        composeTestRule.runOnUiThread {
            assertEquals(true, semantics[SemanticsActions.InsertTextAtCursor].action?.invoke(AnnotatedString("abc")))
            assertEquals(true, semantics[SemanticsActions.OnImeAction].action?.invoke())
        }

        assertEquals("abc", textAtImeAction)
    }

    private fun setContent(inputTransformation: InputTransformation? = null) {
        composeTestRule.setContent {
            BasicTextField(
                state = rememberSyncedTextFieldState(hoistedText) { reported += it }.state,
                inputTransformation = inputTransformation,
            )
        }
    }
}
