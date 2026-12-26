package io.github.anderescaray.cents.shared

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.MultiContentMeasurePolicy
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.rememberReduceMotion
import kotlin.math.max

/**
 * One row of a card in Shared: who or what, a line about it, and an amount at the end with its
 * words over it. The amount is never broken and never squeezes the title into a sliver: when both
 * do not fit, it takes a line of its own under the title.
 *
 * [showChevron] is for a row that opens something, [selected] for one choice of several: its tick
 * has a place kept for it, so picking one moves nothing. [role] tells one choice (the default)
 * from many. [spoken] is the whole row as one phrase, for the ones whose parts read badly in order.
 */
@Composable
internal fun SharedRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    amount: String? = null,
    amountLabel: String? = null,
    amountColor: Color? = null,
    leading: (@Composable () -> Unit)? = null,
    showChevron: Boolean = false,
    showSeparator: Boolean = true,
    selected: Boolean? = null,
    role: Role? = null,
    spoken: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val kind = role ?: if (selected != null) Role.RadioButton else Role.Button
    Box(
        modifier
            .rowSemantics(selected, kind)
            .then(
                if (onClick !=
                    null
                ) {
                    Modifier.clickable(interactionSource, null, role = kind, onClick = onClick)
                } else {
                    Modifier
                },
            ).fillMaxWidth()
            .background(if (pressed) CentsTheme.colors.rowPressed else CentsTheme.colors.groupedCard),
    ) {
        Layout(
            contents =
                listOf(
                    { if (leading != null) leading() },
                    { RowText(title, subtitle) },
                    { if (amountLabel != null) Note(amountLabel) },
                    { if (amount != null) RowAmount(amount, amountColor) },
                    { if (selected != null || showChevron) RowEnd(selected, showChevron) },
                    { if (showSeparator) Box(Modifier.background(CentsTheme.colors.separator)) },
                ),
            modifier =
                if (spoken == null) {
                    Modifier
                } else {
                    Modifier.clearAndSetSemantics { contentDescription = spoken }
                },
            measurePolicy = SharedRowPolicy,
        )
    }
}

private fun Modifier.rowSemantics(
    selected: Boolean?,
    role: Role,
) = semantics(mergeDescendants = true) {
    when {
        selected == null -> Unit
        role == Role.Checkbox -> toggleableState = ToggleableState(selected)
        else -> this.selected = selected
    }
}

@Composable
private fun RowText(
    title: String,
    subtitle: String?,
) {
    Column {
        Text(title, style = CentsTheme.typography.headline, color = CentsTheme.colors.label)
        if (subtitle != null) Note(subtitle)
    }
}

@Composable
private fun RowAmount(
    amount: String,
    color: Color?,
) {
    WholeAmount(AnnotatedString(amount), CentsTheme.typography.headline, color ?: CentsTheme.colors.label)
}

@Composable
private fun RowEnd(
    selected: Boolean?,
    showChevron: Boolean,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingS),
    ) {
        if (selected != null) {
            val shown by animateFloatAsState(
                targetValue = if (selected) 1f else 0f,
                animationSpec = if (rememberReduceMotion()) snap() else tween(SHARED_SELECT_MS),
                label = "sharedCheck",
            )
            Icon(
                painterResource(R.drawable.ic_check),
                // Already said as selected or not.
                contentDescription = null,
                tint = CentsTheme.colors.accent,
                modifier = Modifier.size(20.dp).graphicsLayer { alpha = shown },
            )
        }
        if (showChevron) Chevron()
    }
}

/** What a row holds, in the order it is given to [SharedRowPolicy]. */
private enum class Part { LEADING, TEXT, LABEL, AMOUNT, END, LINE }

private fun List<List<Measurable>>.of(part: Part): Measurable? = this[part.ordinal].firstOrNull()

private fun Measurable?.wanted(): Int = this?.maxIntrinsicWidth(Constraints.Infinity) ?: 0

/** The least of the row's width a title is left with before the amount moves down. */
private const val TITLE_PERCENT = 40
private const val WHOLE_PERCENT = 100

/** Measures the words and the amount as they are, and only then decides whether they share a line. */
private object SharedRowPolicy : MultiContentMeasurePolicy {
    override fun MeasureScope.measure(
        measurables: List<List<Measurable>>,
        constraints: Constraints,
    ): MeasureResult {
        val margin = CentsDimens.rowHorizontalPadding.roundToPx()
        val gap = CentsDimens.spacingM.roundToPx()
        val badge = measurables.of(Part.LEADING)?.measure(Constraints())
        val end = measurables.of(Part.END)?.measure(Constraints())
        val start = margin + if (badge == null) 0 else badge.width + gap
        val around = start + margin + if (end == null) 0 else end.width + gap
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else around + naturalWidth(measurables)
        val body = body(measurables, (width - around).coerceAtLeast(0))
        val tallest = maxOf(body.height, badge?.height ?: 0, end?.height ?: 0)
        val height =
            max(CentsDimens.minRowHeight.roundToPx(), tallest + 2 * CentsDimens.rowVerticalPadding.roundToPx())
        val thickness = CentsDimens.separatorThickness.roundToPx().coerceAtLeast(1)
        val line =
            measurables
                .of(Part.LINE)
                ?.measure(Constraints.fixed((width - start - margin).coerceAtLeast(0), thickness))
        return layout(width, height) {
            body.place(this, start, (height - body.height) / 2)
            badge?.placeRelative(margin, (height - badge.height) / 2)
            end?.placeRelative(width - margin - end.width, (height - end.height) / 2)
            line?.placeRelative(start, height - thickness)
        }
    }

    private fun MeasureScope.naturalWidth(measurables: List<List<Measurable>>): Int =
        measurables.of(Part.TEXT).wanted() + CentsDimens.spacingM.roundToPx() +
            max(measurables.of(Part.LABEL).wanted(), measurables.of(Part.AMOUNT).wanted())

    private fun MeasureScope.body(
        measurables: List<List<Measurable>>,
        room: Int,
    ): Body {
        val text = measurables[Part.TEXT.ordinal].single()
        val label = measurables.of(Part.LABEL)
        val amount = measurables.of(Part.AMOUNT)
        if (label == null && amount == null) {
            val alone = text.measure(Constraints(maxWidth = room))
            return Body(alone.height) { x, y -> alone.placeRelative(x, y) }
        }
        val left = room - CentsDimens.spacingM.roundToPx() - max(label.wanted(), amount.wanted())
        // A word longer than the title's share counts too, or it would be cut in the middle.
        val needed = max(minOf(text.wanted(), room * TITLE_PERCENT / WHOLE_PERCENT), text.minIntrinsicWidth(0))
        return if (left >= needed) beside(text, label, amount, room, left) else under(text, label, amount, room)
    }

    private fun beside(
        text: Measurable,
        label: Measurable?,
        amount: Measurable?,
        room: Int,
        left: Int,
    ): Body {
        val words = text.measure(Constraints(maxWidth = left))
        val said = label?.measure(Constraints())
        val figure = amount?.measure(Constraints())
        val figures = (said?.height ?: 0) + (figure?.height ?: 0)
        val height = max(words.height, figures)
        return Body(height) { x, y ->
            words.placeRelative(x, y + (height - words.height) / 2)
            val top = y + (height - figures) / 2
            said?.placeRelative(x + room - said.width, top)
            figure?.placeRelative(x + room - figure.width, top + (said?.height ?: 0))
        }
    }

    /** The amount at the end of a line of its own, its words at the start of that line, or over it. */
    private fun MeasureScope.under(
        text: Measurable,
        label: Measurable?,
        amount: Measurable?,
        room: Int,
    ): Body {
        val words = text.measure(Constraints(maxWidth = room))
        val said = label?.measure(Constraints(maxWidth = room))
        val figure = amount?.measure(Constraints(maxWidth = room))
        val top = words.height + CentsDimens.spacingXs.roundToPx()
        val saidHeight = said?.height ?: 0
        val figureHeight = figure?.height ?: 0
        val together = (said?.width ?: 0) + CentsDimens.spacingM.roundToPx() + (figure?.width ?: 0) <= room
        val line = if (together) max(saidHeight, figureHeight) else saidHeight + figureHeight
        return Body(top + line) { x, y ->
            words.placeRelative(x, y)
            if (together) {
                said?.placeRelative(x, y + top + (line - saidHeight) / 2)
            } else {
                said?.placeRelative(x + room - said.width, y + top)
            }
            figure?.placeRelative(x + room - figure.width, y + top + line - figureHeight)
        }
    }
}

/** The words and the amount, already measured: how tall they came out, and how to put them down. */
private class Body(
    val height: Int,
    private val put: Placeable.PlacementScope.(x: Int, y: Int) -> Unit,
) {
    fun place(
        scope: Placeable.PlacementScope,
        x: Int,
        y: Int,
    ) = scope.put(x, y)
}
