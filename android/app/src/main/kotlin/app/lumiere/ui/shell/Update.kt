package app.lumiere.ui.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lumiere.R
import app.lumiere.core.update.Update
import app.lumiere.core.update.Updater
import app.lumiere.data.Installer
import kotlinx.coroutines.launch

/** Offers a newer app, downloads it, and hands it to Android to install. */
@Composable
fun UpdatePrompt(
    updater: Updater,
    installer: Installer,
) {
    val state by updater.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    fun install(u: Update.Ready) {
        scope.launch { if (!installer.install(u.file)) updater.installFailed() }
    }
    when (val u = state) {
        is Update.Available -> {
            if (!u.dismissed) {
                UpdateDialog(
                    title = "Update available",
                    text =
                        "Version ${u.latest.versionName} of Lumière is ready. " +
                            "It downloads here, then Android asks you to install it.",
                    confirm = "Update",
                    onConfirm = updater::download,
                    dismiss = "Later",
                    onDismiss = updater::later,
                )
            }
        }

        is Update.Downloading -> {
            UpdateDialog(
                title = "Downloading update",
                text = "Version ${u.latest.versionName}",
                dismiss = "Cancel",
                onDismiss = updater::cancel,
            ) {
                val progress = u.progress
                if (progress == null) {
                    LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    LinearWavyProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                }
            }
        }

        is Update.Ready -> {
            // Android's own confirmation opens straight away; the button opens it again.
            LaunchedEffect(u.file) { install(u) }
            UpdateDialog(
                title = "Install the update",
                text = "Android asks you to confirm. Your library stays as it is.",
                confirm = "Install",
                onConfirm = { install(u) },
                dismiss = "Later",
                onDismiss = updater::later,
            )
        }

        is Update.Failed -> {
            UpdateDialog(
                title = "Update not finished",
                text = u.message,
                confirm = "Try again",
                onConfirm = updater::download,
                dismiss = "Later",
                onDismiss = updater::later,
            )
        }

        else -> {}
    }
}

/** Under About: brings back an offer that was put off with Later. */
@Composable
fun UpdateRow(updater: Updater) {
    val state by updater.state.collectAsStateWithLifecycle()
    val offer = state as? Update.Available ?: return
    TextButton(onClick = updater::show) { Text("Update to ${offer.latest.versionName}") }
}

@Composable
private fun UpdateDialog(
    title: String,
    text: String,
    dismiss: String,
    onDismiss: () -> Unit,
    confirm: String? = null,
    onConfirm: () -> Unit = {},
    extra: @Composable () -> Unit = {},
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = false),
        icon = { Icon(painterResource(R.drawable.ic_download), null) },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
                extra()
            }
        },
        confirmButton = { if (confirm != null) Button(onClick = onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismiss) } },
    )
}
