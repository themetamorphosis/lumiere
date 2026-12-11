package app.lumiere.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.lumiere.core.dash.Heatmap
import app.lumiere.core.dash.Slice
import app.lumiere.core.library.ShelfView
import app.lumiere.core.model.MediaType
import app.lumiere.ui.common.Panel

// The app has no accent colour, so a chart's steps are shades of its ink.
private val SHADES = listOf(0.1f, 0.35f, 0.65f, 0.95f)
private val KINDS = listOf(0.95f, 0.6f, 0.3f)

private val CELL = 11.dp
private val GAP = 3.dp

/** A square for each of the last 365 days, a week to a column, darker the busier. It opens at today. */
@Composable
internal fun HeatmapChart(map: Heatmap) {
    val ink = MaterialTheme.colorScheme.onSurface
    val days = map.activeDays
    val said = "Active on $days ${if (days == 1) "day" else "days"} in the past year"
    val weeks = map.weeks
    Panel(Modifier.saidAs(said)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.horizontalScroll(rememberScrollState(Int.MAX_VALUE))) {
                Canvas(Modifier.size((CELL + GAP) * weeks.size - GAP, (CELL + GAP) * 7 - GAP)) {
                    val cell = CELL.toPx()
                    val step = cell + GAP.toPx()
                    weeks.forEachIndexed { x, week ->
                        week.forEachIndexed { y, day ->
                            if (day != null) {
                                drawRoundRect(
                                    ink.copy(alpha = SHADES[day.level]),
                                    Offset(x * step, y * step),
                                    Size(cell, cell),
                                    CornerRadius(3.dp.toPx()),
                                )
                            }
                        }
                    }
                }
            }
            Text(said, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The commonest genres, each with a bar as long as its share of the first, and its count. */
@Composable
internal fun GenreBars(
    genres: List<Slice<String>>,
    onShow: (ShelfView) -> Unit,
) {
    val most = genres.first().count
    Panel {
        Column(Modifier.padding(vertical = 6.dp)) {
            genres.forEach { genre ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onShow(genre.shelf) }
                        .saidAs("${genre.of}: ${genre.count}")
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row {
                        Text(genre.of, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text(genre.count.toString(), style = MaterialTheme.typography.titleSmall)
                    }
                    Bar(listOf(genre.count.toFloat() / most to MaterialTheme.colorScheme.onSurface))
                }
            }
        }
    }
}

/** How the library splits into films, series and anime: one bar, then each with its count. */
@Composable
internal fun TypeSplit(
    types: List<Slice<MediaType>>,
    total: Int,
    onShow: (ShelfView) -> Unit,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    Panel {
        Column(Modifier.padding(top = 16.dp, bottom = 6.dp)) {
            Box(Modifier.padding(horizontal = 16.dp)) {
                Bar(types.mapIndexed { i, type -> type.count.toFloat() / total to ink.copy(alpha = KINDS[i]) })
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
                types.forEachIndexed { i, type ->
                    Row(
                        Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .clickable { onShow(type.shelf) }
                            .saidAs("${type.of.label}: ${type.count}")
                            .padding(horizontal = 8.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Dot(ink.copy(alpha = KINDS[i]))
                        Text(type.of.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        Text(type.count.toString(), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun Dot(color: Color) = Canvas(Modifier.size(8.dp)) { drawCircle(color) }

/** A rounded track with [parts] of it filled, one after another: each a fraction and its colour. */
@Composable
private fun Bar(parts: List<Pair<Float, Color>>) {
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = SHADES.first())
    Canvas(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape)) {
        drawRect(track)
        var from = 0f
        parts.forEach { (share, color) ->
            val width = size.width * share
            drawRect(color, Offset(from, 0f), Size(width, size.height))
            from += width
        }
    }
}
