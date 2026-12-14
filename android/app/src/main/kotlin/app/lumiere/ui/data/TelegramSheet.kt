package app.lumiere.ui.data

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lumiere.AppGraph
import app.lumiere.core.backup.BackupEvery
import app.lumiere.core.backup.WRONG_PASSPHRASE
import app.lumiere.core.media.agoText
import app.lumiere.core.telegram.Linked
import app.lumiere.core.telegram.NEEDS_PASSPHRASE
import app.lumiere.core.telegram.TelegramState
import app.lumiere.ui.account.PaneSecret
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.common.Segments
import kotlinx.coroutines.launch

/** The line about Telegram on Your data. */
internal fun telegramLine(state: TelegramState?): String =
    when {
        state == null -> "Not connected"
        state.held -> "Waiting for you: the library here is much smaller"
        state.error != null -> state.error.orEmpty()
        else -> "Connected to @${state.bot}"
    }

/** Connecting a bot, and, once connected, how the library is sent to it. */
@Composable
fun TelegramSheet(
    graph: AppGraph,
    onClose: () -> Unit,
) {
    val state by graph.telegram.states.collectAsStateWithLifecycle(null)
    val locked by graph.telegram.locked.collectAsStateWithLifecycle(false)
    var sending by remember { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }

    fun send(anyway: Boolean = false) {
        sending = true
        graph.scope.launch {
            graph.telegramSync.send(manual = true, anyway = anyway)
            sending = false
        }
    }

    // A choice is saved, and what it changes about the files is sent.
    fun choose(change: TelegramState.() -> TelegramState) {
        graph.scope.launch {
            graph.telegram.update { it?.change() }
            graph.telegramSync.send()
        }
    }

    fun lock(passphrase: String?) {
        graph.scope.launch {
            graph.telegram.setPassphrase(passphrase)
            graph.telegramSync.send()
        }
    }

    DataSheet("Telegram backup", "telegram-sheet", onClose) {
        val chat = state
        if (chat == null) {
            item(key = "connect") { ConnectForm(graph) { send() } }
        } else {
            item(key = "status") { Status(chat, sending, ::send) }
            if (sending) item(key = "sending") { Working("Sending…") }
            item(key = "copies") {
                Text("Dated copies", style = MaterialTheme.typography.titleSmall)
                Segments(BackupEvery.entries, chat.every, { it.label }, { every -> choose { copy(every = every) } })
                Small("A new file now and then, never edited, to go back to.")
            }
            item(key = "options") {
                Panel {
                    Option(
                        "Readable list",
                        if (locked) "Off while the backup is locked" else "Every title as text, to read in Telegram",
                        chat.readableList && !locked,
                        enabled = !locked,
                    ) { on -> choose { copy(readableList = on) } }
                    Option("Post each change", "A short message when you add or finish a title", chat.postChanges) { on ->
                        choose { copy(postChanges = on) }
                    }
                }
            }
            item(key = "lock") { Lock(locked, ::lock) }
            item(key = "disconnect") { TextButton(onClick = { leaving = true }) { Text("Disconnect") } }
        }
    }

    if (leaving) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text("Disconnect Telegram?") },
            text = { Text("Nothing more is sent. What is already in the chat stays there.") },
            confirmButton = {
                TextButton(onClick = {
                    leaving = false
                    graph.scope.launch { graph.telegramLink.disconnect() }
                }) { Text("Disconnect") }
            },
            dismissButton = { TextButton(onClick = { leaving = false }) { Text("Cancel") } },
        )
    }
}

/** The steps to make a bot, and the token it gives. What is typed is never saved with the screen. */
@Composable
internal fun ConnectForm(
    graph: AppGraph,
    onConnected: () -> Unit,
) {
    val links = LocalUriHandler.current
    val token = remember { TextFieldState() }
    val passphrase = remember { TextFieldState() }
    var said by remember { mutableStateOf<Linked?>(null) }
    var busy by remember { mutableStateOf(false) }
    val refused = (said as? Linked.Refused)?.reason
    val locked = refused == NEEDS_PASSPHRASE || refused == WRONG_PASSPHRASE || passphrase.text.isNotEmpty()

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            "1. In Telegram, open @BotFather, send /newbot and follow it.\n" +
                "2. Copy the token it gives you and paste it here.\n" +
                "3. Open your new bot and press Start.",
            style = MaterialTheme.typography.bodyMedium,
        )
        TextButton(onClick = { links.openUri("https://t.me/BotFather") }) { Text("Open @BotFather") }
        Panel {
            PaneSecret("Bot token", token, null)
            if (locked) PaneSecret("Passphrase", passphrase, null)
        }
        val answer = said
        if (answer is Linked.Refused) Text(answer.reason, color = MaterialTheme.colorScheme.error)
        if (answer is Linked.PressStart) {
            Text("Open @${answer.bot}, press Start (or send it any message), then tap Connect again.")
            TextButton(onClick = { links.openUri("https://t.me/${answer.bot}") }) { Text("Open @${answer.bot}") }
        }
        PrimaryButton(
            onClick = {
                busy = true
                graph.scope.launch {
                    said = graph.telegramLink.connect(token.text.toString(), passphrase.text.toString())
                    busy = false
                    if (said is Linked.Done) {
                        token.clearText()
                        passphrase.clearText()
                        onConnected()
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy && token.text.isNotBlank(),
        ) { Text("Connect") }
        if (busy) Working("Connecting…")
        Small("The token is kept sealed on this phone. Telegram can read bot chats unless you lock the backup.")
    }
}

@Composable
private fun Status(
    chat: TelegramState,
    sending: Boolean,
    send: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Connected to @${chat.bot}", style = MaterialTheme.typography.titleMedium)
        Text(chat.sentAt?.let { "Last sent: ${agoText(it, System.currentTimeMillis())}." } ?: "Not sent yet.")
        chat.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (chat.held) {
            Text(
                "The library on this phone is much smaller than the one in the chat (${chat.titles} titles), " +
                    "so nothing was sent. Restore it, or send this one anyway.",
                color = MaterialTheme.colorScheme.error,
            )
            TextButton(onClick = { send(true) }, enabled = !sending) { Text("Send anyway") }
        }
        PrimaryButton(onClick = { send(false) }, modifier = Modifier.fillMaxWidth(), enabled = !sending) { Text("Send now") }
    }
}

@Composable
private fun Option(
    title: String,
    line: String,
    on: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(
                value = on,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onChange,
            ).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Small(line)
        }
        Switch(on, onCheckedChange = null, enabled = enabled)
    }
}

/** The passphrase lock: off until one is typed. */
@Composable
private fun Lock(
    locked: Boolean,
    lock: (String?) -> Unit,
) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val passphrase = remember { TextFieldState() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Panel {
            Option("Lock with a passphrase", "Telegram cannot read a locked backup", locked || asking) { on ->
                asking = on
                if (!on) {
                    passphrase.clearText()
                    if (locked) lock(null)
                }
            }
            if (asking && !locked) PaneSecret("Passphrase", passphrase, null)
        }
        if (asking && !locked) {
            Small("Write it down: without it the backup cannot be opened. Dated copies already in the chat stay unlocked.")
            PrimaryButton(
                onClick = {
                    lock(passphrase.text.toString())
                    passphrase.clearText()
                    asking = false
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = passphrase.text.isNotEmpty(),
            ) { Text("Lock") }
        }
    }
}

@Composable
private fun Small(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
