package io.github.anderescaray.cents.shared

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.rememberReduceMotion

/** Something that can be put in another place of its list. */
internal class Movable(
    val id: String,
    val name: String,
    val mark: @Composable () -> Unit,
)

/** Rows that can only change places among themselves. */
internal class MovableGroup(
    val title: Int?,
    val items: List<Movable>,
)

/** Puts [groups] in order. Each move is kept as it is made, so closing it is being done and not giving up. */
@Composable
internal fun OrderSheet(
    title: String,
    groups: List<MovableGroup>,
    save: (List<String>) -> Unit,
    close: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val still = rememberReduceMotion()
    val haptics = LocalHapticFeedback.current
    val states =
        groups.map { group ->
            key(group.title) {
                val ids = group.items.map { it.id }
                val state =
                    remember {
                        SharedReorder(ids, scope, still) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                        }
                    }
                LaunchedEffect(ids) { state.keepTo(ids) }
                state
            }
        }
    val keep by rememberUpdatedState { save(states.flatMap { it.order }) }
    val scroll = rememberScrollState()
    SharedSheet(title, close, stringResource(R.string.sh_overview_order_done)) {
        Column(
            Modifier
                .verticalScroll(scroll)
                .padding(horizontal = CentsDimens.spacingS, vertical = CentsDimens.spacingM),
        ) {
            groups.zip(states).forEach { (group, state) ->
                key(group.title) {
                    group.title?.let {
                        Note(stringResource(it), Modifier.padding(CentsDimens.spacingM))
                    }
                    val items = group.items.associateBy { it.id }
                    ReorderColumn(state) { id -> items[id]?.let { MovableRow(it, state) { keep() } } }
                    ScrollAtEdges(state, scroll)
                }
            }
        }
    }
}

@Composable
private fun MovableRow(
    item: Movable,
    state: SharedReorder,
    save: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val held by remember(state, item.id) { derivedStateOf { state.held == item.id } }
    val lift by animateFloatAsState(if (held) 1f else 0f, label = "rowLift")
    val resting = CentsTheme.colors.groupedCard
    val lifted = CentsTheme.colors.fill
    Row(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                shadowElevation = LIFT.dp.toPx() * lift
                shape = RoundedCornerShape(ROW_CORNER.dp)
                clip = true
            }.drawBehind { drawRect(lerp(resting, lifted, lift)) }
            .heightIn(min = ROW_HEIGHT.dp)
            .padding(start = CentsDimens.spacingM),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
    ) {
        item.mark()
        Text(
            item.name,
            Modifier.weight(1f).padding(vertical = CentsDimens.spacingS),
            style = CentsTheme.typography.body,
            color = CentsTheme.colors.label,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Grip(
            item,
            state,
            Modifier.reorderGrip(
                state,
                item.id,
                { haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) },
                save,
            ),
            save,
        )
    }
}

@Composable
private fun Grip(
    item: Movable,
    state: SharedReorder,
    modifier: Modifier,
    save: () -> Unit,
) {
    val label = "${stringResource(R.string.sh_overview_reorder)}, ${item.name}"
    val up = stringResource(R.string.sh_overview_move_up)
    val down = stringResource(R.string.sh_overview_move_down)

    fun step(by: Int): Boolean {
        state.step(item.id, by)
        save()
        return true
    }
    val index = state.order.indexOf(item.id)
    // Dragging is not for everybody, so a screen reader is offered the two steps instead.
    val steps =
        listOfNotNull(
            CustomAccessibilityAction(up) { step(-1) }.takeIf { index > 0 },
            CustomAccessibilityAction(down) { step(1) }.takeIf { index < state.order.lastIndex },
        )
    Box(
        modifier
            .semantics {
                contentDescription = label
                customActions = steps
            }.size(GRIP.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.ic_reorder_handle),
            null,
            Modifier.size(GLYPH.dp),
            CentsTheme.colors.tertiaryLabel,
        )
    }
}

/** A row held against the top or the bottom brings the rest of a long list in, faster the further in it is. */
@Composable
private fun ScrollAtEdges(
    state: SharedReorder,
    scroll: ScrollState,
) {
    val edge = with(LocalDensity.current) { EDGE.dp.toPx() }
    val held = state.held
    LaunchedEffect(held) {
        if (held == null) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val top = state.start + state.drawnAt(held) - scroll.value
            val past = top + state.height(held) - (scroll.viewportSize - edge)
            // Only the way the finger goes: picking up the last row in sight must not move the list.
            val over =
                when {
                    state.pulled < 0f && top < edge -> top - edge
                    state.pulled > 0f && past > 0f -> past
                    else -> 0f
                }
            if (over != 0f) {
                val seconds = (now - last) / NANOS
                state.pull(scroll.scrollBy(over.coerceIn(-edge, edge) * EDGE_SPEED * seconds))
            }
            last = now
        }
    }
}

private const val LIFT = 8
private const val ROW_CORNER = 14
private const val ROW_HEIGHT = 60
private const val GRIP = 48
private const val GLYPH = 24
private const val EDGE = 56
private const val EDGE_SPEED = 12f
private const val NANOS = 1_000_000_000f
