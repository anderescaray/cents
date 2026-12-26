package io.github.anderescaray.cents.shared

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsRing
import io.github.anderescaray.cents.ui.components.RingSlice
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot

private const val RING = 200
private const val INSIDE = 136

/** How much of a slice's colour is left while another one is picked. */
private const val FADED = 0.3f

/** What the arcs are drawn from. Only what was spent: a refund has no arc to be. */
internal fun Map<String, Long>.slices(): Map<String, Long> = filterValues { it > 0L }

/** Where the money went, with the total inside. A tap on an arc picks its category, on the middle none. */
@Composable
internal fun ReportRing(
    space: Space,
    slices: Map<String, Long>,
    total: Long,
    picked: String?,
    pick: (String?) -> Unit,
) {
    val none = CentsTheme.colors.inactiveIcon
    // Of what the arcs add up to and not of the total, which a refund elsewhere can make smaller.
    val sum = remember(slices) { slices.values.sum() }
    val arcs =
        slices.map { (id, cents) ->
            val color = space.categories[id]?.let { Color(it.shade) } ?: none
            RingSlice(
                id,
                cents.toFloat() / sum,
                if (picked == null || picked == id) color else color.copy(alpha = FADED),
            )
        }
    val tapped by rememberUpdatedState { x: Float, y: Float, across: Float ->
        pick(sliceAt(x / across, y / across, slices.entries.map { it.key to it.value })?.takeIf { it != picked })
    }
    Box(Modifier.fillMaxWidth().padding(CentsDimens.spacingL), contentAlignment = Alignment.Center) {
        CentsRing(
            slices = arcs,
            modifier =
                Modifier.size(RING.dp).pointerInput(Unit) {
                    detectTapGestures { tapped(it.x, it.y, size.width.toFloat()) }
                },
        ) {
            Column(
                Modifier.width(INSIDE.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingXs),
            ) {
                Note(stringResource(R.string.sh_payments_total))
                LeadAmount(displayEuros(total), CentsTheme.typography.title2, CentsTheme.colors.label)
            }
        }
    }
}

private const val HOLE = 0.34f
private const val EDGE = 0.54f
private const val TURN = 2 * PI
private const val HALF = 0.5f

/**
 * Whose arc is at [x] and [y], both from 0 to 1 across the ring: clockwise from twelve, in order.
 * Null in the hole and outside. A little wider than the stroke, which is thinner than a finger.
 */
internal fun sliceAt(
    x: Float,
    y: Float,
    slices: List<Pair<String, Long>>,
): String? {
    val dx = x - HALF
    val dy = y - HALF
    if (slices.isEmpty() || hypot(dx, dy) !in HOLE..EDGE) return null
    val turned = (atan2(dx.toDouble(), -dy.toDouble()) + TURN) % TURN / TURN
    val sum = slices.sumOf { it.second }
    var until = 0L
    return slices
        .firstOrNull { (_, cents) ->
            until += cents
            turned * sum < until
        }?.first ?: slices.last().first
}
