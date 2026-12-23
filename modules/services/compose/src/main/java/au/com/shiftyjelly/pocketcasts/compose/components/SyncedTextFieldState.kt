package au.com.shiftyjelly.pocketcasts.compose.components

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.delete
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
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
): SyncedTextFieldState {
    val currentOnTextChange by rememberUpdatedState(onTextChange)
    // Not saveable, that would write passwords to the saved instance state
    val synced = remember { SyncedTextFieldState(text) { currentOnTextChange(it) } }
    LaunchedEffect(text) {
        synced.applyHoistedText(text)
    }
    LaunchedEffect(synced) {
        snapshotFlow { synced.state.text.toString() }.collect { synced.flush() }
    }
    return synced
}

@Stable
class SyncedTextFieldState internal constructor(
    initialText: String,
    private val onTextChange: (String) -> Unit,
) {
    // Matches the initial cursor position of the String-based text fields
    val state = TextFieldState(initialText, initialSelection = TextRange.Zero)
    private val tracker = SyncedTextTracker(initialText)

    /** Reports the latest text now. Call it before a keyboard action, which can run before the last edit is reported. */
    fun flush() {
        val fieldText = state.text.toString()
        if (tracker.shouldReport(fieldText)) onTextChange(fieldText)
    }

    internal fun applyHoistedText(text: String) {
        if (tracker.shouldApply(hoistedText = text, fieldText = state.text.toString())) {
            state.setTextAndPlaceCursorAtEnd(text)
        }
    }
}

/** Drops the end of the text past [maxLength] like `String.take`, where `maxLengthTrim` drops the new input. */
fun InputTransformation.Companion.truncate(maxLength: Int) = InputTransformation {
    if (length > maxLength) delete(maxLength, length)
}

/** Strips surrounding whitespace, for fields whose hoisted text is trimmed. */
fun InputTransformation.Companion.trim() = InputTransformation {
    delete(asCharSequence().trimEnd().length, length)
    delete(0, length - asCharSequence().trimStart().length)
}

/** Strips line breaks, which single line fields only hide. */
internal fun InputTransformation.Companion.removeNewLines() = InputTransformation {
    for (index in length - 1 downTo 0) {
        if (charAt(index) == '\n' || charAt(index) == '\r') delete(index, index + 1)
    }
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
        val isInSync = hoistedText == fieldText
        if (!isInSync && hoistedText in awaitingEcho) return false
        awaitingEcho.clear()
        lastSyncedText = hoistedText
        return !isInSync
    }
}
