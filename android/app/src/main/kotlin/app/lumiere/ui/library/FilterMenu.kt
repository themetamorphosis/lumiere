package app.lumiere.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.lumiere.core.library.MenuRows
import app.lumiere.core.library.Release
import app.lumiere.core.library.ShelfFilter
import app.lumiere.core.library.ShelfView
import app.lumiere.core.library.release
import app.lumiere.core.model.MediaType
import app.lumiere.ui.common.liquidGlass
import app.lumiere.ui.theme.lumiere
import com.kyant.backdrop.Backdrop
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

private val WIDTH = 160.dp
private val ROW = 52.dp
private val INSET = 6.dp
private val GAP = 8.dp
private val MARGIN = 16.dp

/** The menu as it was opened: for which kind, where its rows are, and where its tab's middle is. */
internal class Held(
    val type: MediaType,
    val rows: MenuRows,
    val tabCentre: Float,
)

/**
 * The filters behind a kind's tab. Hold the tab, slide to one and let go, all
 * in one touch; or let go where you are and tap one.
 */
@Stable
internal class FilterMenu(
    val view: MutableState<ShelfView>,
) {
    /** What is drawn; kept while it shrinks away. */
    var held by mutableStateOf<Held?>(null)
    var open by mutableStateOf(false)
        private set

    /** The row under the finger. */
    var hovered by mutableStateOf<Int?>(null)

    /** How far out the menu is: its width and its height spring separately, so it wobbles like a drop. */
    val grow = Animatable(0f)
    val stretch = Animatable(0f)

    var page: LayoutCoordinates? = null
    val tabs = mutableMapOf<MediaType, LayoutCoordinates>()

    fun show(
        type: MediaType,
        density: Density,
    ): Held =
        with(density) {
            val whole = checkNotNull(page)
            val tab = whole.localBoundingBoxOf(checkNotNull(tabs[type]), clipBounds = false)
            val width = WIDTH.toPx()
            val left = (tab.center.x - width / 2).coerceIn(MARGIN.toPx(), whole.size.width - width - MARGIN.toPx())
            val top = tab.bottom + GAP.toPx()
            val rows =
                MenuRows(left + INSET.toPx(), top + INSET.toPx(), width - INSET.toPx() * 2, ROW.toPx(), view.value.filters.size)
            Held(type, rows, tab.center.x).also {
                held = it
                hovered = null
                open = true
            }
        }

    fun pick(row: Int) {
        val type = checkNotNull(held).type
        view.value = view.value.picked(type, view.value.filters[row])
        close()
    }

    fun close() {
        open = false
    }
}

/** On a kind's tab: a long press opens its filters, and the same finger chooses one. */
@Composable
internal fun Modifier.holdFilters(
    menu: FilterMenu,
    type: MediaType,
): Modifier {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    return onGloballyPositioned { menu.tabs[type] = it }
        // The held tab swells with its menu.
        .graphicsLayer {
            val swell = if (menu.held?.type == type) 1f + menu.grow.value * 0.07f else 1f
            scaleX = swell
            scaleY = swell
        }.semantics {
            onLongClick("Show filters") {
                menu.show(type, density)
                true
            }
        }.pointerInput(menu, type) { slideToPick(menu, type, haptics) }
}

private suspend fun PointerInputScope.slideToPick(
    menu: FilterMenu,
    type: MediaType,
    haptics: HapticFeedback,
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val press = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
    val held = menu.show(type, this)
    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    var strayed = false
    do {
        // Seen first and used up, so neither the tab's tap nor the shelf's scroll gets this finger.
        val change = awaitPointerEvent(PointerEventPass.Initial).changes.first { it.id == press.id }
        // Already used up on arrival: the system has taken the touch away.
        val taken = change.isConsumed
        change.consume()
        val at = checkNotNull(menu.page).localPositionOf(checkNotNull(menu.tabs[type]), change.position)
        val row = held.rows.at(at.x, at.y)
        val on = change.position
        val onTab = on.x >= 0 && on.y >= 0 && on.x < size.width && on.y < size.height
        if (!onTab) strayed = true
        if (taken) {
            menu.close()
        } else if (change.changedToUpIgnoreConsumed()) {
            when (val end = release(row, onTab, strayed)) {
                is Release.Pick -> menu.pick(end.row)
                Release.Close -> menu.close()
                Release.Keep -> Unit
            }
            menu.hovered = null
        } else if (row != menu.hovered) {
            menu.hovered = row
            if (row != null) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    } while (change.pressed)
}

/**
 * The menu itself: a pane of liquid glass that grows out of its tab with a
 * wobble, with a drop that slides under the finger. It is drawn over the page
 * it bends, so it is never inside what it samples.
 */
@Composable
internal fun FilterMenuLayer(
    menu: FilterMenu,
    backdrop: Backdrop,
) {
    val held = menu.held ?: return
    LaunchedEffect(menu.open) {
        if (menu.open) {
            coroutineScope {
                launch { menu.grow.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 300f)) }
                launch { menu.stretch.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 220f)) }
            }
        } else {
            coroutineScope {
                launch { menu.grow.animateTo(0f, tween(220)) }
                launch { menu.stretch.animateTo(0f, tween(190)) }
            }
            menu.held = null
        }
    }
    BackHandler(menu.open) { menu.close() }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = menu.grow.value.coerceIn(0f, 1f) }
            .background(Color.Black.copy(alpha = 0.16f))
            .clickable(enabled = menu.open, interactionSource = null, indication = null) { menu.close() }
            .semantics { contentDescription = "Close filters" },
    )
    Pane(menu, held, backdrop)
}

@Composable
private fun Pane(
    menu: FilterMenu,
    held: Held,
    backdrop: Backdrop,
) {
    val c = MaterialTheme.colorScheme
    val k = MaterialTheme.lumiere
    val density = LocalDensity.current
    val inset = with(density) { INSET.toPx() }
    val corner = Offset(held.rows.left - inset, held.rows.top - inset)
    val width = with(density) { WIDTH.toPx() }
    Box(
        Modifier
            .offset { IntOffset(corner.x.toInt(), corner.y.toInt()) }
            .width(WIDTH)
            .testTag("filters")
            .semantics { paneTitle = "${held.type.label} filters" }
            .liquidGlass(
                backdrop,
                RoundedCornerShape(ROW / 2 + INSET),
                c.surfaceContainerLowest.copy(alpha = 0.62f),
                k.glassLine,
                lens = 22.dp,
                blur = 10.dp,
            ) {
                // Out of the tab: from a small drop under its middle to the whole pane.
                transformOrigin = TransformOrigin((held.tabCentre - corner.x) / width, 0f)
                scaleX = 0.3f + 0.7f * menu.grow.value
                scaleY = 0.15f + 0.85f * menu.stretch.value
                alpha = (menu.grow.value * 2.5f).coerceIn(0f, 1f)
            }.padding(INSET),
    ) {
        Bubble(menu)
        Column {
            menu.view.value.filters
                .forEachIndexed { row, filter -> Choice(menu, row, filter) }
        }
    }
}

/**
 * The bubble under the finger. It swells up where the finger lands and flows
 * from row to row like a drop of water: its front reaches ahead and its back
 * follows, so it stretches on the way and rounds up again as it arrives.
 */
@Composable
private fun Bubble(menu: FilterMenu) {
    val c = MaterialTheme.colorScheme
    val k = MaterialTheme.lumiere
    val row = menu.hovered
    val front = remember { Animatable(0f) }
    val back = remember { Animatable(0f) }
    var out by remember { mutableStateOf(false) }
    val shown by animateFloatAsState(if (row == null) 0f else 1f, spring(dampingRatio = 0.6f, stiffness = 240f), label = "bubble")
    LaunchedEffect(row) {
        val slides = out
        out = row != null
        if (row == null) return@LaunchedEffect
        // It appears where the finger first lands, and flows from there.
        if (slides) {
            launch { front.animateTo(row.toFloat(), spring(dampingRatio = 0.68f, stiffness = 280f)) }
            launch { back.animateTo(row.toFloat(), spring(dampingRatio = 0.76f, stiffness = 150f)) }
        } else {
            front.snapTo(row.toFloat())
            back.snapTo(row.toFloat())
        }
    }
    // Bright where the light catches it, above and a little below.
    val rim = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.6f), k.glassLine, Color.White.copy(alpha = 0.25f)))
    Box(
        Modifier
            .fillMaxWidth()
            .height(ROW)
            .graphicsLayer {
                translationY = (front.value + back.value) / 2 * size.height
                val drawn = abs(front.value - back.value).coerceAtMost(1f)
                val full = 0.6f + 0.4f * shown
                scaleX = full * (1f - drawn * 0.14f)
                scaleY = full * (1f + drawn * 0.55f)
                alpha = shown.coerceIn(0f, 1f)
            }.background(Brush.verticalGradient(listOf(c.onSurface.copy(alpha = 0.18f), c.onSurface.copy(alpha = 0.08f))), CircleShape)
            .border(1.dp, rim, CircleShape)
            // The soft glint a bubble carries near its top.
            .drawBehind {
                val at = Offset(size.width * 0.28f, size.height * 0.15f)
                val glint = listOf(Color.White.copy(alpha = 0.2f), Color.Transparent)
                drawRoundRect(Brush.radialGradient(glint, at, size.height), cornerRadius = CornerRadius(size.height / 2))
            },
    )
}

@Composable
private fun Choice(
    menu: FilterMenu,
    row: Int,
    filter: ShelfFilter,
) {
    val on = menu.view.value.has(filter)
    val hovered = menu.hovered
    val bouncy = spring<Float>(dampingRatio = 0.58f, stiffness = 260f)
    val lift by animateFloatAsState(if (hovered == row) 1f else 0f, bouncy, label = "lift")
    // The rows beside the finger's make room for its bubble.
    val aside by animateFloatAsState(if (hovered == null) 0f else (row - hovered).sign.toFloat(), bouncy, label = "aside")
    val touch =
        // Only the wishlist's one filter is a switch; the library's three are one choice.
        if (menu.view.value.filters.size == 1) {
            Modifier.toggleable(on, role = Role.Checkbox) { menu.pick(row) }
        } else {
            Modifier.selectable(on, role = Role.RadioButton) { menu.pick(row) }
        }
    Box(
        Modifier
            .fillMaxWidth()
            .height(ROW)
            .clip(CircleShape)
            .then(touch)
            .graphicsLayer {
                // The rows follow the pane out, the lower ones a little behind.
                translationY = (menu.stretch.value - 1f) * (row + 1) * 9.dp.toPx() + aside * 3.dp.toPx()
                val swell = 1f + lift * 0.13f
                scaleX = swell
                scaleY = swell
            },
        contentAlignment = Alignment.Center,
    ) {
        // What is on already is written heavier.
        Text(filter.label, style = MaterialTheme.typography.titleSmall, fontWeight = if (on) FontWeight.ExtraBold else FontWeight.Medium)
    }
}
