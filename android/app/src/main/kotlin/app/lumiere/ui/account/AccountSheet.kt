package app.lumiere.ui.account

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lumiere.AppGraph
import app.lumiere.core.api.ApiResult
import app.lumiere.core.auth.AccountField
import app.lumiere.core.auth.AccountForm
import app.lumiere.core.auth.FormKind
import app.lumiere.core.auth.fieldsOf
import app.lumiere.core.auth.problems
import app.lumiere.core.backup.movedText
import app.lumiere.core.backup.titles
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.common.Segments
import app.lumiere.ui.common.rememberClosingSheet
import app.lumiere.ui.data.DataSheet
import app.lumiere.ui.data.Working
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/** Where the sheet is: the form, then (with titles on the phone) the offer to move them, then the move. */
private enum class Step { FORM, OFFER, MOVING }

private val FormKind.title
    get() =
        when (this) {
            FormKind.SIGN_IN -> "Sign in"
            FormKind.CREATE -> "Create account"
            else -> "Forgot password"
        }

/**
 * Signing in to a Lumière server, creating an account or asking for a reset
 * link. Once signed in, titles already on the phone can move to the account.
 * [onDone] is told when the account is ready to use. The password is never
 * saved with the screen's state.
 */
@Composable
fun AccountSheet(
    graph: AppGraph,
    onDone: () -> Unit,
    onClose: () -> Unit,
) {
    var kind by rememberSaveable { mutableStateOf(FormKind.SIGN_IN) }
    var email by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var server by rememberSaveable { mutableStateOf<String?>(null) }
    val password = remember { TextFieldState() }
    var step by rememberSaveable { mutableStateOf(Step.FORM) }
    var onPhone by rememberSaveable { mutableIntStateOf(0) }
    var problems by remember { mutableStateOf(emptyMap<AccountField, String>()) }
    var said by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val moving by graph.moving.collectAsStateWithLifecycle()
    val screen = rememberCoroutineScope()
    LaunchedEffect(Unit) { if (server == null) server = graph.server() }

    fun choose(next: FormKind) {
        kind = next
        problems = emptyMap()
        said = null
    }

    val sheet = rememberClosingSheet()

    fun submit() {
        val form = AccountForm(kind, email, password.text.toString(), name, server.orEmpty())
        problems = form.problems()
        said = null
        if (problems.isNotEmpty()) return
        busy = true
        screen.launch {
            graph.scope.async { graph.prefs.setServer(form.server) }.await()
            val answer =
                when (kind) {
                    FormKind.SIGN_IN -> graph.session.signIn(form.email, form.password)
                    FormKind.CREATE -> graph.session.register(form.email, form.password, form.name)
                    else -> graph.api.requestReset(form.email)
                }
            busy = false
            if (answer is ApiResult.Ok) {
                password.clearText()
                if (kind == FormKind.FORGOT) {
                    said = "If an account uses that address, a link to choose a new password is on its way. Open it on this phone."
                    return@launch
                }
                graph.account.sync()
                onPhone = graph.phoneTitles()
                if (onPhone == 0) sheet.leave(onDone) else step = Step.OFFER
            } else {
                val problem = answer as ApiResult.Problem
                problems = if (problem is ApiResult.Failure) fieldsOf(problem) else emptyMap()
                said = problem.message.takeIf { problems.isEmpty() }
            }
        }
    }

    DataSheet(if (step == Step.FORM) kind.title else "Your titles", "account", if (step == Step.FORM) onClose else onDone, sheet) {
        when (step) {
            Step.FORM -> {
                if (kind != FormKind.FORGOT) {
                    item(key = "kind") { Segments(listOf(FormKind.SIGN_IN, FormKind.CREATE), kind, { it.title }, ::choose) }
                }
                item(key = "fields") {
                    Panel {
                        PaneField("Email", email, problems[AccountField.EMAIL], KeyboardType.Email, { email = it })
                        if (kind != FormKind.FORGOT) {
                            Line()
                            PaneSecret("Password", password, problems[AccountField.PASSWORD])
                        }
                        if (kind == FormKind.CREATE) {
                            Line()
                            PaneField("Name (optional)", name, problems[AccountField.NAME], KeyboardType.Text, { name = it })
                        }
                        Line()
                        PaneField("Server", server.orEmpty(), problems[AccountField.SERVER], KeyboardType.Uri, { server = it })
                    }
                }
                said?.let { item(key = "said") { Said(it) } }
                item(key = "go") {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        PrimaryButton(::submit, Modifier.fillMaxWidth().testTag("submit"), enabled = !busy) {
                            Text(if (kind == FormKind.FORGOT) "Send link" else kind.title)
                        }
                        if (kind == FormKind.FORGOT) {
                            TextButton(onClick = { choose(FormKind.SIGN_IN) }) { Text("Back to sign in") }
                        } else {
                            TextButton(onClick = { choose(FormKind.FORGOT) }) { Text("Forgot password?") }
                        }
                    }
                }
            }

            Step.OFFER -> {
                item(key = "offer") {
                    Said(
                        "You have ${titles(onPhone)} on this phone. Move them to your account? " +
                            "They stay on the phone too, and any already in your account are left as they are.",
                    )
                }
                item(key = "go") {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        PrimaryButton(
                            {
                                graph.moveToAccount()
                                step = Step.MOVING
                            },
                            Modifier.fillMaxWidth(),
                        ) { Text("Move them") }
                        TextButton(onClick = { sheet.leave(onDone) }) { Text("Not now") }
                    }
                }
            }

            else -> {
                val done = moving?.done
                item(key = "moving") {
                    if (done == null) {
                        Working("Moving ${moving?.sent ?: 0} of ${moving?.of ?: onPhone}…")
                    } else {
                        Said("Moved to your account: ${movedText(done)}")
                    }
                }
                item(key = "go") {
                    PrimaryButton({ sheet.leave(onDone) }, Modifier.fillMaxWidth()) {
                        Text(
                            if (done ==
                                null
                            ) {
                                "Carry on while it moves"
                            } else {
                                "Done"
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Line() = HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)

@Composable
internal fun Said(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 6.dp))
}
