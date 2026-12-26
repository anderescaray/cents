package io.github.anderescaray.cents.ui.feature.groups

import android.icu.text.DateIntervalFormat
import android.icu.util.DateInterval
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.GroupSummary
import io.github.anderescaray.cents.ui.components.displayMoney
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.formatLocale
import io.github.anderescaray.cents.ui.util.medium
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * What a group came to, in words: *Cost you 840 €* or *Earned you 1 150 €* (D27).
 *
 * The sign is the answer, so it is turned into the verb rather than shown as a minus in front of
 * a number — "−840 €" next to a trip reads as a debt, not as what the trip cost.
 */
@Composable
internal fun GroupSummary.netSentence(): String =
    when {
        net.isNegative -> stringResource(R.string.group_cost, displayMoney(-net))
        net.isZero && isEmpty -> stringResource(R.string.group_row_empty)
        net.isZero -> stringResource(R.string.group_even)
        else -> stringResource(R.string.group_earned, displayMoney(net))
    }

/** Just the figure, for the list: what it cost, or with a plus what it earned. */
@Composable
internal fun GroupSummary.netAmount(): String =
    if (net.isNegative) displayMoney(-net) else displayMoney(net, withSign = !net.isZero)

/** Red for what cost, green for what earned, and plain for nothing either way. */
@Composable
internal fun GroupSummary.netColor(): Color =
    when {
        net.isNegative -> CentsTheme.colors.destructiveText
        net.isZero -> CentsTheme.colors.secondaryLabel
        else -> CentsTheme.colors.positiveText
    }

/** "2 Oct 2026 – 6 Oct 2026", or one date when everything happened on one day. */
@Composable
internal fun spanLabel(
    first: LocalDate,
    last: LocalDate,
): String =
    if (first == last) {
        first.medium()
    } else {
        stringResource(R.string.group_span, first.medium(), last.medium())
    }

/** The line under a group's name on the list: when it was, in as few words as the locale allows. */
internal fun GroupSummary.subtitle(): String? {
    val first = firstDate ?: group.startDate ?: group.endDate ?: return null
    val last = lastDate ?: group.endDate ?: first
    return DateIntervalFormat.getInstance(DAY_SKELETON, formatLocale()).format(DateInterval(first.noon(), last.noon()))
}

private fun LocalDate.noon(): Long = atTime(LocalTime.NOON).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

private const val DAY_SKELETON = "yMMMd"
