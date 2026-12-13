package app.lumiere.ui.admin

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.lumiere.AppGraph
import app.lumiere.core.admin.AdminStats
import app.lumiere.core.admin.Counted
import app.lumiere.core.admin.Day
import app.lumiere.core.admin.SystemInfo
import app.lumiere.core.admin.adminStats
import app.lumiere.core.admin.adminSystem
import app.lumiere.core.admin.uptimeText
import app.lumiere.core.api.ApiResult
import app.lumiere.ui.common.Loaded
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.common.SectionTitle

/** The numbers: people, titles, social and links, with the last 30 days of signups and new titles. */
@Composable
internal fun OverviewSection(graph: AppGraph) {
    var stats by remember { mutableStateOf<AdminStats?>(null) }
    var said by remember { mutableStateOf<String?>(null) }
    var asked by remember { mutableIntStateOf(0) }
    // The server keeps its figures for half a minute; the button asks for new ones.
    LaunchedEffect(asked) {
        when (val answer = graph.api.adminStats(fresh = asked > 0)) {
            is ApiResult.Ok -> {
                stats = answer.value
                said = null
            }

            else -> {
                said = (answer as ApiResult.Problem).message
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PrimaryButton({ asked++ }) { Text("Refresh") }
        said?.let { Text(it) }
        if (said == null) Loaded(stats) { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Figures(it) } }
    }
}

@Composable
private fun Figures(stats: AdminStats) {
    val u = stats.users
    Panel {
        Figure("Total users", "${u.total}")
        Figure("Admins", "${u.admins}")
        Figure("Suspended", "${u.suspended}")
        Figure("New this week", "${u.new7d}")
        Figure("New this month", "${u.new30d}")
        Figure("Active this week", "${u.active7d}")
        Figure("With a handle", "${u.withHandle}")
    }
    SectionTitle("Library")
    Panel {
        Figure("Titles", "${stats.items.total}")
        Figure("Added this week", "${stats.items.new7d}")
        stats.items.byMediaType.forEach { Figure(it.key, "${it.count}") }
        stats.items.byStatus.forEach { Figure(it.key, "${it.count}") }
    }
    SectionTitle("Social")
    Panel {
        Figure("Friendships", "${stats.social.friendships}")
        Figure("Pending requests", "${stats.social.pendingRequests}")
        Figure("Messages", "${stats.social.messages}")
        Figure("Messages this week", "${stats.social.messages7d}")
        Figure("Links shared", "${stats.shareLinks}")
        Figure("Cached lookups", "${stats.mediaCache}")
    }
    SectionTitle("Last 30 days")
    Bars("New signups, last 30 days", stats.signups30d)
    Bars("New titles, last 30 days", stats.items30d)
    SectionTitle("Top genres")
    Panel { stats.topGenres.forEach { Genre(it) } }
}

@Composable
private fun Genre(genre: Counted) = Figure(genre.key, "${genre.count}")

/** A bar for each day, as tall as its count against the busiest. */
@Composable
private fun Bars(
    said: String,
    days: List<Day>,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val total = days.sumOf { it.count }
    Panel(Modifier.semantics { contentDescription = said }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("$said: $total", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Canvas(Modifier.fillMaxWidth().height(64.dp)) {
                val most = (days.maxOfOrNull { it.count } ?: 0).coerceAtLeast(1)
                val step = size.width / days.size
                days.forEachIndexed { i, day ->
                    val tall = size.height * day.count / most
                    drawRoundRect(
                        ink.copy(alpha = 0.7f),
                        Offset(i * step + step * 0.15f, size.height - tall),
                        Size(step * 0.7f, tall.coerceAtLeast(2.dp.toPx())),
                        CornerRadius(2.dp.toPx()),
                    )
                }
            }
        }
    }
}

/** How the server is doing: version, uptime, database, cache, queue and what is set up. */
@Composable
internal fun SystemSection(graph: AppGraph) {
    var system by remember { mutableStateOf<SystemInfo?>(null) }
    var said by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        when (val answer = graph.api.adminSystem()) {
            is ApiResult.Ok -> system = answer.value
            else -> said = (answer as ApiResult.Problem).message
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        said?.let { Text(it) }
        if (said == null) Loaded(system) { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Facts(it) } }
    }
}

private fun ok(good: Boolean) = if (good) "OK" else "Down"

private fun set(done: Boolean) = if (done) "Set up" else "Not set up"

@Composable
private fun Facts(s: SystemInfo) {
    Panel {
        Figure("Version", s.version)
        Figure("Environment", s.environment)
        Figure("Go", s.goVersion)
        Figure("Up for", uptimeText(s.uptimeSeconds))
        Figure("Memory", "${s.memoryMb} MB")
        Figure("Goroutines", "${s.goroutines}")
        Figure("Job queue", "${s.queuePending} of ${s.queueCapacity}")
    }
    SectionTitle("Services")
    Panel {
        Figure("Database", ok(s.databaseOk))
        Figure("Database version", s.databaseVersion)
        Figure("Database size", s.databaseSize)
        Figure("Connections", "${s.pool.inUse} in use, ${s.pool.idle} idle of ${s.pool.max}")
        Figure("Migrations", "${s.migrations.size}")
        HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
        Figure("Redis", ok(s.redisOk))
        Figure("Catalogue", set(s.catalogueConfigured))
        Figure("Mail", set(s.mailConfigured))
    }
}
