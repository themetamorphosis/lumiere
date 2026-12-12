package app.lumiere.ui.account

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/**
 * A row in a pane, as in the item sheet: the field's name, small, over what is
 * typed, then what is wrong with it.
 */
@Composable
internal fun PaneField(
    label: String,
    value: String,
    problem: String?,
    keyboard: KeyboardType,
    onChange: (String) -> Unit,
) {
    TextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        label = { Text(label) },
        isError = problem != null,
        supportingText = problem?.let { { Text(it) } },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
        keyboardOptions =
            KeyboardOptions(
                keyboardType = keyboard,
                capitalization = if (keyboard == KeyboardType.Text) KeyboardCapitalization.Words else KeyboardCapitalization.None,
                autoCorrectEnabled = keyboard == KeyboardType.Text,
            ),
        colors = paneColors(),
    )
}

/** A password in a pane: never shown, and never saved with the screen's state. */
@Composable
internal fun PaneSecret(
    label: String,
    state: TextFieldState,
    problem: String?,
) {
    SecureTextField(
        state = state,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        label = { Text(label) },
        isError = problem != null,
        supportingText = problem?.let { { Text(it) } },
        textStyle = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
        colors = paneColors(),
    )
}

@Composable
private fun paneColors(): TextFieldColors {
    val clear = Color.Transparent
    return TextFieldDefaults.colors(
        focusedContainerColor = clear,
        unfocusedContainerColor = clear,
        errorContainerColor = clear,
        focusedIndicatorColor = clear,
        unfocusedIndicatorColor = clear,
        errorIndicatorColor = clear,
    )
}
