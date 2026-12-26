package io.github.anderescaray.cents.shared

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import io.github.anderescaray.cents.ui.components.headlineMoney
import io.github.anderescaray.cents.ui.theme.CentsDimens
import kotlin.math.max
import kotlin.math.roundToInt

/** Draws a line smaller rather than cutting it, once it is wider than all the room there is. */
internal fun Modifier.shrinkToFit(): Modifier =
    layout { measurable, constraints ->
        val placed = measurable.measure(Constraints())
        val scale =
            if (constraints.hasBoundedWidth && placed.width > constraints.maxWidth) {
                constraints.maxWidth.toFloat() / placed.width
            } else {
                1f
            }
        layout((placed.width * scale).roundToInt(), (placed.height * scale).roundToInt()) {
            placed.placeWithLayer(0, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }

/** An amount, on one line whatever happens: its digits are never split between two. */
@Composable
internal fun WholeAmount(
    text: AnnotatedString,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Text(text, modifier.shrinkToFit(), style = style, color = color, maxLines = 1, softWrap = false)
}

/** The figure a card leads with: its whole units large, its cents and currency quieter. */
@Composable
internal fun LeadAmount(
    text: String,
    style: TextStyle,
    color: Color,
) {
    WholeAmount(headlineMoney(text, style.fontSize, color), style, color)
}

/** Two things side by side in halves, or one under the other when either does not fit in its half. */
@Composable
internal fun Halves(
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(contents = listOf(first, second), modifier = modifier) { (firsts, seconds), constraints ->
        val gap = CentsDimens.spacingM.roundToPx()
        val left = firsts.single()
        val right = seconds.single()
        val widest = max(left.maxIntrinsicWidth(Constraints.Infinity), right.maxIntrinsicWidth(Constraints.Infinity))
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else 2 * widest + gap
        val half = (width - gap) / 2
        val beside = widest <= half
        val room = Constraints(maxWidth = if (beside) half else width)
        val one = left.measure(room)
        val other = right.measure(room)
        val height = if (beside) max(one.height, other.height) else one.height + gap + other.height
        layout(width, height) {
            one.placeRelative(0, 0)
            if (beside) other.placeRelative(half + gap, 0) else other.placeRelative(0, one.height + gap)
        }
    }
}
