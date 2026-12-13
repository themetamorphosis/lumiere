package app.lumiere.ui.account

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import app.lumiere.AppGraph
import app.lumiere.core.api.ApiResult
import app.lumiere.core.auth.AccountField
import app.lumiere.core.auth.AccountForm
import app.lumiere.core.auth.FormKind
import app.lumiere.core.auth.problems
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.common.rememberClosingSheet
import app.lumiere.ui.data.DataSheet
import kotlinx.coroutines.launch

/**
 * Choosing a new password from a reset link (the [token] it carries). Once it
 * is changed, [onSignIn] opens the sign-in form.
 */
@Composable
fun ResetSheet(
    graph: AppGraph,
    token: String,
    onSignIn: () -> Unit,
    onClose: () -> Unit,
) {
    val password = remember { TextFieldState() }
    var problem by remember { mutableStateOf<String?>(null) }
    var said by rememberSaveable { mutableStateOf<String?>(null) }
    var changed by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val screen = rememberCoroutineScope()

    fun submit() {
        problem = AccountForm(FormKind.RESET, password = password.text.toString()).problems()[AccountField.PASSWORD]
        said = null
        if (problem != null) return
        busy = true
        screen.launch {
            val answer = graph.api.confirmReset(token, password.text.toString())
            busy = false
            changed = answer is ApiResult.Ok
            said = (answer as? ApiResult.Problem)?.message
        }
    }

    val sheet = rememberClosingSheet()
    DataSheet("New password", "reset", onClose, sheet) {
        if (changed) {
            item(key = "done") { Said("Your password is changed. Sign in with it.") }
            item(key = "go") { PrimaryButton({ sheet.leave(onSignIn) }, Modifier.fillMaxWidth().testTag("submit")) { Text("Sign in") } }
        } else {
            item(key = "field") {
                Panel { PaneSecret("New password", password, problem) }
            }
            said?.let { item(key = "said") { Said(it) } }
            item(key = "go") { PrimaryButton(::submit, Modifier.fillMaxWidth(), enabled = !busy) { Text("Set password") } }
        }
    }
}
