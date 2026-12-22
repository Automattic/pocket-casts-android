package au.com.shiftyjelly.pocketcasts.compose.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.then
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedSecureTextField
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.material.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import au.com.shiftyjelly.pocketcasts.compose.AppTheme
import au.com.shiftyjelly.pocketcasts.compose.extensions.onEnter
import au.com.shiftyjelly.pocketcasts.compose.extensions.onTabMoveFocus
import au.com.shiftyjelly.pocketcasts.compose.theme
import au.com.shiftyjelly.pocketcasts.ui.theme.Theme

@Composable
fun FormField(
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    onImeAction: () -> Unit = {},
    singleLine: Boolean = true,
    enabled: Boolean = true,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions = FormFieldDefaults.keyboardOptions,
    inputTransformation: InputTransformation? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
) {
    val synced = rememberSyncedTextFieldState(value, onValueChange)
    FormField(
        state = synced.state,
        placeholder = placeholder,
        modifier = modifier,
        onImeAction = {
            synced.flush()
            onImeAction()
        },
        lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(),
        enabled = enabled,
        isError = isError,
        keyboardOptions = keyboardOptions,
        inputTransformation = if (singleLine) InputTransformation.removeNewLines().then(inputTransformation ?: InputTransformation) else inputTransformation,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
    )
}

@Composable
fun FormField(
    state: TextFieldState,
    placeholder: String,
    modifier: Modifier = Modifier,
    onImeAction: () -> Unit = {},
    lineLimits: TextFieldLineLimits = TextFieldLineLimits.SingleLine,
    enabled: Boolean = true,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions = FormFieldDefaults.keyboardOptions,
    inputTransformation: InputTransformation? = null,
    label: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
) {
    OutlinedTextField(
        state = state,
        isError = isError,
        colors = formFieldColors(isError),
        enabled = enabled,
        placeholder = { Text(placeholder) },
        shape = RoundedCornerShape(6.dp),
        keyboardOptions = keyboardOptions,
        onKeyboardAction = KeyboardActionHandler { onImeAction() },
        inputTransformation = inputTransformation,
        label = label,
        lineLimits = lineLimits,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        modifier = modifier
            .fillMaxWidth()
            .onTabMoveFocus()
            .then(
                if (lineLimits is TextFieldLineLimits.SingleLine) {
                    Modifier.onEnter(onImeAction)
                } else {
                    Modifier
                },
            ),
    )
}

@Composable
internal fun SecureFormField(
    state: TextFieldState,
    placeholder: String,
    textObfuscationMode: TextObfuscationMode,
    modifier: Modifier = Modifier,
    onImeAction: () -> Unit = {},
    enabled: Boolean = true,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions = FormFieldDefaults.keyboardOptions,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
) {
    OutlinedSecureTextField(
        state = state,
        isError = isError,
        colors = formFieldColors(isError),
        enabled = enabled,
        placeholder = { Text(placeholder) },
        shape = RoundedCornerShape(6.dp),
        keyboardOptions = keyboardOptions,
        onKeyboardAction = KeyboardActionHandler { onImeAction() },
        inputTransformation = InputTransformation.removeNewLines(),
        textObfuscationMode = textObfuscationMode,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        modifier = modifier
            .fillMaxWidth()
            .onTabMoveFocus()
            .onEnter(onImeAction),
    )
}

@Composable
private fun formFieldColors(isError: Boolean) = TextFieldDefaults.outlinedTextFieldColors(
    textColor = MaterialTheme.theme.colors.primaryText01,
    placeholderColor = MaterialTheme.theme.colors.primaryText02,
    unfocusedBorderColor = if (isError) MaterialTheme.theme.colors.support05 else MaterialTheme.theme.colors.primaryField03,
    errorTrailingIconColor = MaterialTheme.colors.onSurface.copy(alpha = TextFieldDefaults.IconOpacity), // Keep trailing icon the same color in error states
)

@Preview(name = "Light")
@Composable
private fun FormFieldLightPreview() {
    AppTheme(Theme.ThemeType.LIGHT) {
        FormFieldPreview()
    }
}

@Preview(name = "Dark")
@Composable
private fun FormFieldDarkPreview() {
    AppTheme(Theme.ThemeType.DARK) {
        FormFieldPreview()
    }
}

@Composable
private fun FormFieldPreview() {
    Box(Modifier.background(MaterialTheme.theme.colors.primaryUi03).padding(8.dp)) {
        FormField(
            value = "",
            placeholder = "Email",
            onValueChange = {},
        )
    }
}
