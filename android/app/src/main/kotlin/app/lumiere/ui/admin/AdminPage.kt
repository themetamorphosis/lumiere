package app.lumiere.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.lumiere.AppGraph
import app.lumiere.ui.common.OfflineBanner
import app.lumiere.ui.common.PillChip
import app.lumiere.ui.shell.Page

private enum class Section(
    val label: String,
) {
    Overview("Overview"),
    Users("Users"),
    Links("Share links"),
    Cache("Media cache"),
    Audit("Audit log"),
    System("System"),
}

/**
 * Admin, under More for an admin's account: the web's admin pages one after another. The server answers
 * 404 to anyone else, so a demoted admin is told there is no access and the section shows nothing.
 */
@Composable
fun AdminPage(
    graph: AppGraph,
    online: () -> Boolean,
    onBack: (() -> Unit)?,
) {
    var chosen by rememberSaveable { mutableStateOf(Section.Overview.name) }
    val section = Section.valueOf(chosen)
    Page("Admin", onBack) {
        item(key = "sections") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Section.entries.forEach { PillChip(it.label, it == section) { chosen = it.name } }
            }
        }
        item(key = "body") {
            if (!online()) {
                OfflineBanner(line = "Admin figures show when you're back online.")
            } else {
                when (section) {
                    Section.Overview -> OverviewSection(graph)
                    Section.Users -> UsersSection(graph)
                    Section.Links -> LinksSection(graph)
                    Section.Cache -> CacheSection(graph)
                    Section.Audit -> AuditSection(graph)
                    Section.System -> SystemSection(graph)
                }
            }
        }
    }
}

/** A label and its value, read as one thing. */
@Composable
internal fun Figure(
    label: String,
    value: String,
) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label)
        Text(value)
    }
}
