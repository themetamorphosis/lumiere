package app.lumiere.ui.shell

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.lumiere.ui.common.liquidGlass
import app.lumiere.ui.common.pressSwell
import app.lumiere.ui.theme.lumiere
import com.kyant.backdrop.Backdrop

/** One place in the bar: its name, its icons (outlined, and filled when chosen) and whether it is chosen. */
data class TabItem(
    val label: String,
    @param:DrawableRes val icon: Int,
    @param:DrawableRes val selectedIcon: Int,
    val selected: Boolean,
    val onClick: () -> Unit,
    /** How many things wait here; shown as a small count over the icon when above zero. */
    val badge: Int = 0,
)

/**
 * The phone's tab bar, after iOS's: a capsule of clear Liquid Glass floating
 * over the page, bending the posters that scroll under it. Each place has its
 * icon and name, and a brighter drop of glass slides under the chosen one.
 */
@Composable
fun TabBar(
    items: List<TabItem>,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
) {
    val k = MaterialTheme.lumiere
    val c = MaterialTheme.colorScheme
    BoxWithConstraints(
        modifier
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            // Tinted with the page, so names stay readable over a bright poster.
            .liquidGlass(backdrop, CircleShape, c.surface.copy(alpha = 0.45f), k.glassLine, lens = 24.dp, blur = 8.dp, fringe = true)
            .height(68.dp)
            .padding(6.dp),
    ) {
        val slot = maxWidth / items.size
        val drop by animateDpAsState(
            slot * items.indexOfFirst { it.selected },
            spring(dampingRatio = 0.72f, stiffness = 380f),
            label = "drop",
        )
        Box(
            Modifier
                .offset { IntOffset(drop.roundToPx(), 0) }
                .width(slot)
                .fillMaxHeight()
                .background(c.onSurface.copy(alpha = 0.12f), CircleShape)
                .border(1.dp, k.glassLine, CircleShape),
        )
        Row(Modifier.fillMaxSize().selectableGroup()) {
            items.forEach { item ->
                val touch = remember { MutableInteractionSource() }
                val swell = pressSwell(touch)
                val ink = if (item.selected) c.onSurface else c.onSurfaceVariant
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .selectable(item.selected, touch, ripple(), role = Role.Tab, onClick = item.onClick)
                        .graphicsLayer {
                            val grow = 1f + swell() * 0.1f
                            scaleX = grow
                            scaleY = grow
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    BadgedBox(badge = { if (item.badge > 0) Badge { Text("${item.badge}") } }) {
                        Icon(painterResource(if (item.selected) item.selectedIcon else item.icon), null, Modifier.size(23.dp), tint = ink)
                    }
                    Text(item.label, style = MaterialTheme.typography.labelSmall, color = ink, maxLines = 1)
                }
            }
        }
    }
}
