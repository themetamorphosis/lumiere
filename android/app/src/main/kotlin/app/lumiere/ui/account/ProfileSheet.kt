package app.lumiere.ui.account

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lumiere.AppGraph
import app.lumiere.core.api.ApiResult
import app.lumiere.core.api.ProfileChange
import app.lumiere.core.auth.ProfileField
import app.lumiere.core.auth.imageAddress
import app.lumiere.core.auth.profileProblems
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.common.rememberClosingSheet
import app.lumiere.ui.common.rememberPreview
import app.lumiere.ui.data.DataSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The signed-in account's name, handle and picture. A new picture goes up as soon as it is chosen. */
@Composable
fun ProfileSheet(
    graph: AppGraph,
    onClose: () -> Unit,
) {
    val account by graph.session.account.collectAsStateWithLifecycle()
    // Null until filled from the account, so what is typed survives the screen turning.
    var name by rememberSaveable { mutableStateOf<String?>(null) }
    var handle by rememberSaveable { mutableStateOf<String?>(null) }
    var problems by remember { mutableStateOf(emptyMap<ProfileField, String>()) }
    var said by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val server by produceState("") { value = graph.server() }
    val picture = rememberPreview(imageAddress(account?.image, server))
    val context = LocalContext.current
    val screen = rememberCoroutineScope()
    LaunchedEffect(account) {
        if (name == null) {
            name = account?.name.orEmpty()
            handle = account?.handle.orEmpty()
        }
    }

    fun <T> answered(answer: ApiResult<T>): Boolean {
        busy = false
        val problem = answer as? ApiResult.Problem ?: return true
        // A taken handle is the one refusal that belongs to a field.
        if (problem is ApiResult.Failure &&
            problem.status == 409
        ) {
            problems = mapOf(ProfileField.HANDLE to problem.message)
        } else {
            said = problem.message
        }
        return false
    }

    val photos =
        rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            busy = true
            said = null
            screen.launch {
                val resolver = context.contentResolver
                val bytes = withContext(Dispatchers.IO) { resolver.openInputStream(uri)?.use { it.readBytes() } }
                answered(graph.session.uploadAvatar(bytes ?: ByteArray(0), resolver.getType(uri) ?: "image/jpeg"))
            }
        }

    val sheet = rememberClosingSheet()

    fun save() {
        val typedName = name.orEmpty()
        val typedHandle = handle.orEmpty()
        problems = profileProblems(typedName, typedHandle)
        said = null
        if (problems.isNotEmpty()) return
        busy = true
        screen.launch { if (answered(graph.session.saveProfile(ProfileChange(typedName, typedHandle)))) sheet.leave(onClose) }
    }

    DataSheet("Profile", "profile", onClose, sheet) {
        item(key = "picture") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Avatar(account, picture, 72.dp)
                TextButton(onClick = { photos.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }, enabled = !busy) {
                    Text("Change photo")
                }
            }
        }
        item(key = "fields") {
            Panel {
                PaneField("Name", name.orEmpty(), problems[ProfileField.NAME], KeyboardType.Text, { name = it })
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
                PaneField("Handle", handle.orEmpty(), problems[ProfileField.HANDLE], KeyboardType.Ascii, { handle = it })
            }
        }
        item(key = "email") { Said("Signed in as ${account?.email.orEmpty()}. Friends find you by your handle.") }
        said?.let { item(key = "said") { Said(it) } }
        item(key = "go") { PrimaryButton(::save, Modifier.fillMaxWidth(), enabled = !busy) { Text("Save") } }
    }
}
