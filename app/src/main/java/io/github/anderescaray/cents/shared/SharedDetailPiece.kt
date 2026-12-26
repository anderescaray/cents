package io.github.anderescaray.cents.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme

/**
 * One row's part of a card that is drawn row by row, so that a card of a thousand rows only ever
 * lays out the ones in sight. Together they look like [io.github.anderescaray.cents.ui.components.cardSurface].
 */
@Composable
internal fun Modifier.cardPiece(
    first: Boolean,
    last: Boolean,
): Modifier {
    val colors = CentsTheme.colors
    val top = if (first) CentsDimens.cardCornerRadius else 0.dp
    val bottom = if (last) CentsDimens.cardCornerRadius else 0.dp
    val whole = this.closeGap(last)
    val lifted =
        if (colors.isDark) {
            whole
        } else {
            val above = if (first) 0.dp else REACH
            val below = if (last) 0.dp else REACH
            val shape = RoundedCornerShape(CentsDimens.cardCornerRadius)
            whole
                .drawWithContent {
                    // Its shadow stops where the next piece begins, or it would fall on it.
                    val reach = REACH.toPx()
                    clipRect(
                        left = -reach,
                        top = if (first) -reach else 0f,
                        right = size.width + reach,
                        bottom = if (last) size.height + reach else size.height,
                    ) { this@drawWithContent.drawContent() }
                }.trimmed(above, below)
                .dropShadow(shape, Shadow(radius = 2.dp, color = colors.cardShadow, offset = DpOffset(0.dp, 1.dp)))
                .dropShadow(shape, Shadow(radius = 24.dp, color = colors.cardShadow, offset = DpOffset(0.dp, 8.dp)))
                .extended(above, below)
        }
    return lifted.clip(RoundedCornerShape(top, top, bottom, bottom)).background(colors.groupedCard)
}

/** Every screen puts a gap between its items. The pieces of one card reach over it to the next. */
private fun Modifier.closeGap(last: Boolean): Modifier =
    if (last) {
        this
    } else {
        layout { measurable, constraints ->
            val piece = measurable.measure(constraints)
            layout(piece.width, piece.height - CentsDimens.sectionSpacing.roundToPx()) { piece.place(0, 0) }
        }
    }

/** Past the furthest a shadow is seen. */
private val REACH: Dp = 48.dp

/** Makes room over and under what is inside, for a shadow that carries on past the piece. */
private fun Modifier.extended(
    above: Dp,
    below: Dp,
): Modifier =
    layout { measurable, constraints ->
        val piece = measurable.measure(constraints)
        val top = above.roundToPx()
        layout(piece.width, top + piece.height + below.roundToPx()) { piece.place(0, top) }
    }

/** Undoes [extended], so that the room is drawn on but takes up none. */
private fun Modifier.trimmed(
    above: Dp,
    below: Dp,
): Modifier =
    layout { measurable, constraints ->
        val piece = measurable.measure(constraints)
        val top = above.roundToPx()
        layout(piece.width, piece.height - top - below.roundToPx()) { piece.place(0, -top) }
    }
