package app.lumiere.ui.shell

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.lumiere.ui.common.liquidGlass
import app.lumiere.ui.common.pressSwell
import app.lumiere.ui.theme.lumiere
import com.kyant.backdrop.Backdrop

/** One place in the bar: its name, its icons (outlined, and filled when chosen) and whether it is chosen. */
data class PillItem(
    val label: String,
    @param:DrawableRes val icon: Int,
    @param:DrawableRes val selectedIcon: Int,
    val selected: Boolean,
    val onClick: () -> Unit,
)

/**
 * The phone's bottom navigation: a capsule of dark liquid glass floating over
 * the page, bending the posters that scroll under it. The chosen place opens
 * into an amber glass capsule with its name that squishes when touched; the
 * others are icons.
 */
@Composable
fun FloatingPillBar(
    items: List<PillItem>,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
) {
    val k = MaterialTheme.lumiere
    Row(
        modifier
            .fillMaxWidth()
            .widthIn(max = 480.dp)
            .liquidGlass(backdrop, CircleShape, k.hero.copy(alpha = 0.86f), lens = 24.dp, blur = 4.dp)
            .height(68.dp)
            .padding(8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            val touch = remember { MutableInteractionSource() }
            val swell = pressSwell(touch)
            val drop =
                if (item.selected) {
                    Modifier.liquidGlass(backdrop, CircleShape, k.accent.copy(alpha = 0.92f), lens = 14.dp, blur = 2.dp, swell = swell)
                } else {
                    Modifier
                }
            Row(
                Modifier
                    .height(52.dp)
                    .then(drop)
                    .clip(CircleShape)
                    .selectable(item.selected, touch, ripple(), role = Role.Tab, onClick = item.onClick)
                    .semantics { contentDescription = item.label }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(if (item.selected) item.selectedIcon else item.icon),
                    null,
                    Modifier.size(24.dp),
                    tint = if (item.selected) k.onAccent else k.onHeroMuted,
                )
                AnimatedVisibility(item.selected, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
                    Text(
                        item.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = k.onAccent,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}
