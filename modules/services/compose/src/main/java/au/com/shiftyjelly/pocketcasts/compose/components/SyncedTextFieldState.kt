package au.com.shiftyjelly.pocketcasts.compose.components

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.delete
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.TextRange

/** Bridges a hoisted String value to a [TextFieldState] for the state-based text field APIs. */
@Composable
fun rememberSyncedTextFieldState(
    text: String,
    onTextChange: (String) -> Unit,
): TextFieldState {
    // Matches the initial cursor position of the String-based text fields
    val state = rememberTextFieldState(text, initialSelection = TextRange.Zero)
    val currentOnTextChange by rememberUpdatedState(onTextChange)
    val tracker = remember(state) { SyncedTextTracker(text) }
    LaunchedEffect(text) {
        if (tracker.shouldApply(hoistedText = text, fieldText = state.text.toString())) {
            state.setTextAndPlaceCursorAtEnd(text)
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { newText ->
            if (tracker.shouldReport(newText)) currentOnTextChange(newText)
        }
    }
    return state
}

/** Cuts text off at [maxLength], unlike `maxLength` which rejects the whole edit. */
fun InputTransformation.Companion.truncate(maxLength: Int) = InputTransformation {
    if (length > maxLength) delete(maxLength, length)
}

/** Tells late echoes of typed text apart from real external changes, so an echo never overwrites newer typing. */
internal class SyncedTextTracker(initialText: String) {
    private var lastSyncedText = initialText
    private val awaitingEcho = mutableSetOf<String>()

    fun shouldReport(fieldText: String): Boolean {
        if (fieldText == lastSyncedText) return false
        lastSyncedText = fieldText
        awaitingEcho += fieldText
        return true
    }

    fun shouldApply(hoistedText: String, fieldText: String): Boolean {
        if (hoistedText == fieldText) {
            awaitingEcho.clear()
            lastSyncedText = hoistedText
            return false
        }
        if (hoistedText in awaitingEcho) return false
        awaitingEcho.clear()
        lastSyncedText = hoistedText
        return true
    }
}
