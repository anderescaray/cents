package io.github.anderescaray.cents.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.model.MoneyFigures
import io.github.anderescaray.cents.domain.model.NetWorth
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import kotlin.math.roundToInt

/**
 * Home's two parts in one card: cash and bank on the left, invested on the right, each with its
 * colour as a dot and its share of the whole, and under them one bar split between the two colours
 * in the same proportion - the balance between them, read at a glance.
 */
@Composable
internal fun SplitPartsCard(
    netWorth: NetWorth,
    figures: MoneyFigures,
    onToggleHideAmounts: (() -> Unit)? = null,
) {
    val both = figures.normal && figures.invested
    val normalShare = if (both) shareOf(netWorth.normal.minorUnits, netWorth.invested.minorUnits) else null
    val cash = CentsTheme.colors.cashPart
    val invested = CentsTheme.colors.investedPart
    val hidden = LocalHideAmounts.current
    val hasToggle = onToggleHideAmounts != null
    CentsCard(
        contentPadding =
            PaddingValues(
                start = CentsDimens.spacingL,
                top = CentsDimens.spacingL,
                end = if (hasToggle) CentsDimens.spacingXs else CentsDimens.spacingL,
                bottom = CentsDimens.spacingL,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SplitPartsRow(
                netWorth = netWorth,
                figures = figures,
                normalShare = normalShare,
                cash = cash,
                invested = invested,
                compactDivider = hasToggle,
                modifier = Modifier.weight(1f),
            )
            if (onToggleHideAmounts != null) {
                AmountPrivacyButton(
                    hidden = hidden,
                    onToggle = onToggleHideAmounts,
                    tint = CentsTheme.colors.secondaryLabel,
                )
            }
        }
        if (normalShare != null) {
            Spacer(Modifier.height(CentsDimens.spacingM))
            SplitBar(
                share = normalShare,
                left = cash,
                right = invested,
                modifier = if (hasToggle) Modifier.padding(end = CentsDimens.spacingM) else Modifier,
            )
        }
    }
}

@Composable
private fun SplitPartsRow(
    netWorth: NetWorth,
    figures: MoneyFigures,
    normalShare: Float?,
    cash: Color,
    invested: Color,
    compactDivider: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier.height(IntrinsicSize.Min)) {
        if (figures.normal) {
            SplitPart(
                color = cash,
                label = stringResource(R.string.money_normal),
                money = netWorth.normal,
                share = normalShare,
                modifier = Modifier.weight(1f).testTag(NORMAL_FIGURE_TAG),
            )
        }
        if (figures.normal && figures.invested) {
            Box(
                Modifier
                    .padding(horizontal = if (compactDivider) CentsDimens.spacingM else CentsDimens.spacingL)
                    .fillMaxHeight()
                    .width(CentsDimens.separatorThickness * 2)
                    .background(CentsTheme.colors.separator),
            )
        }
        if (figures.invested) {
            SplitPart(
                color = invested,
                label = stringResource(R.string.net_worth_invested),
                money = netWorth.invested,
                share = normalShare?.let { 1f - it },
                modifier = Modifier.weight(1f).testTag(INVESTED_FIGURE_TAG),
            )
        }
    }
}

/** One side of the split card: a dot of its colour, its name and share, then the figure. */
@Composable
private fun SplitPart(
    color: Color,
    label: String,
    money: Money,
    share: Float?,
    modifier: Modifier = Modifier,
) {
    val valueColor = if (money.isNegative) CentsTheme.colors.destructiveText else CentsTheme.colors.label
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(SPLIT_DOT.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(CentsDimens.spacingS))
            Text(
                text = label,
                style = CentsTheme.typography.footnote,
                color = CentsTheme.colors.secondaryLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (share != null) {
                Spacer(Modifier.width(CentsDimens.spacingXs))
                Text(
                    text = stringResource(R.string.reports_share, (share * PERCENT).roundToInt()),
                    style = CentsTheme.typography.footnote,
                    color = CentsTheme.colors.tertiaryLabel,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(CentsDimens.spacingXs))
        val text = displayMoney(money)
        Text(
            text = headlineMoney(text, CentsTheme.typography.title3.fontSize, valueColor),
            style = CentsTheme.typography.title3,
            color = valueColor,
            maxLines = 1,
        )
    }
}

/**
 * One bar in two colours, [left] for [share] of its width and [right] for the rest, with a small
 * gap between them. It grows from the left the first time it is seen.
 */
@Composable
private fun SplitBar(
    share: Float,
    left: Color,
    right: Color,
    modifier: Modifier = Modifier,
) {
    val drawn by rememberDrawOn()
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(SPLIT_BAR_HEIGHT.dp)
                .drawBehind {
                    val gap = SPLIT_GAP.dp.toPx()
                    val radius = CornerRadius(size.height / 2)
                    val shown = size.width * drawn
                    val leftWidth = ((size.width - gap) * share).coerceAtLeast(0f)
                    val leftShown = leftWidth.coerceAtMost(shown)
                    if (leftShown > 0f) {
                        drawRoundRect(color = left, size = size.copy(width = leftShown), cornerRadius = radius)
                    }
                    val rightStart = leftWidth + if (share > 0f) gap else 0f
                    val rightShown = (shown - rightStart).coerceAtMost(size.width - rightStart)
                    if (rightShown > 0f && share < 1f) {
                        drawRoundRect(
                            color = right,
                            topLeft = Offset(rightStart, 0f),
                            size = size.copy(width = rightShown),
                            cornerRadius = radius,
                        )
                    }
                },
    )
}

private const val PERCENT = 100
private const val SPLIT_DOT = 8
private const val SPLIT_GAP = 3
private const val SPLIT_BAR_HEIGHT = 6
