package io.github.anderescaray.cents.shared

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsCard
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.components.tappable
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.formatLocale
import io.github.anderescaray.cents.ui.util.medium
import io.github.anderescaray.cents.ui.util.relativeLabel
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/**
 * One space: what it is, who is in it, when it last moved, and what is pending there for the
 * owner. A joint account's money is everybody's, so it is named and stands apart from that.
 */
@Composable
internal fun SpaceCard(
    space: Space,
    self: String,
    unreachable: Boolean,
    more: (() -> Unit)? = null,
    open: () -> Unit,
) {
    val pending = remember(space, self) { SharedBook(self, mapOf(space.id to space)).totals.inSpace(space.id) }
    val fund = space.household.accounts.isNotEmpty()
    CentsCard(Modifier.screenMargin(), onClick = open) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
        ) {
            SpaceBadge(space, size = 44.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    space.name.ifBlank { stringResource(R.string.sh_loading) },
                    style = CentsTheme.typography.title3,
                    color = CentsTheme.colors.label,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Note(space.lastWords())
            }
            SyncMark(space, unreachable)
            if (more != null) MoreButton(space, more)
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(top = CentsDimens.spacingL),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingS),
            itemVerticalAlignment = Alignment.Bottom,
        ) {
            when {
                fund -> Fund(space.household.balanceCents)

                // Nothing has been shared there yet, which is not the same as having settled it.
                space.expenses.isNotEmpty() -> Standing(pending)
            }
            AvatarStack(space.members)
        }
        if (fund && !pending.settled) {
            Text(
                pendingWords(pending),
                Modifier.padding(top = CentsDimens.spacingM),
                style = CentsTheme.typography.headline,
                color = if (pending.bothWays) CentsTheme.colors.label else pendingColor(pending.net),
            )
        }
    }
}

@Composable
private fun MoreButton(
    space: Space,
    more: () -> Unit,
) {
    val label = stringResource(R.string.sh_overview_more, space.name)
    // Its dots line up with the card's edge; the rest of what can be touched reaches past them.
    Box(Modifier.offset(x = 14.dp).tappable(more), contentAlignment = Alignment.Center) {
        Icon(
            painterResource(R.drawable.ic_shared_more),
            contentDescription = label,
            tint = CentsTheme.colors.secondaryLabel,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun Fund(cents: Long) =
    Figure(
        stringResource(R.string.sh_overview_fund),
        cents,
        if (cents < 0) CentsTheme.colors.destructiveText else CentsTheme.colors.label,
    )

@Composable
private fun Standing(pending: Pending) {
    when {
        pending.settled -> {
            Text(
                stringResource(R.string.sh_visual_settled),
                style = CentsTheme.typography.headline,
                color = CentsTheme.colors.secondaryLabel,
            )
        }

        // Neither side is hidden behind the other: what comes in does not pay what goes out.
        pending.bothWays -> {
            Row(horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingXl)) {
                Figure(pendingLabel(1L), pending.incoming, pendingColor(1L))
                Figure(pendingLabel(-1L), pending.outgoing, pendingColor(-1L))
            }
        }

        else -> {
            Figure(pendingLabel(pending.net), abs(pending.net), pendingColor(pending.net))
        }
    }
}

@Composable
private fun Figure(
    label: String,
    cents: Long,
    color: Color,
) = Column {
    Note(label)
    LeadAmount(displayEuros(cents), CentsTheme.typography.title2, color)
}

/** What is pending, as a phrase with its amounts, for where there is no room for figures. */
@Composable
internal fun pendingWords(pending: Pending): String {
    val incoming = stringResource(R.string.sh_owed, displayEuros(pending.incoming))
    val outgoing = stringResource(R.string.sh_owe, displayEuros(pending.outgoing))
    return when {
        pending.settled -> stringResource(R.string.sh_visual_settled)
        pending.bothWays -> "$incoming · $outgoing"
        pending.incoming > 0L -> incoming
        else -> outgoing
    }
}

/** The last thing that happened there and its own day, never the day it reached this phone. */
@Composable
internal fun Space.lastWords(): String {
    val activity = remember(this) { lastActivity() } ?: return stringResource(R.string.sh_overview_quiet)
    val what =
        when (activity.kind) {
            ActivityKind.EXPENSE -> R.string.sh_overview_did_expense
            ActivityKind.REFUND -> R.string.sh_overview_did_refund
            ActivityKind.PAYMENT -> R.string.sh_overview_did_payment
            ActivityKind.JOINT -> R.string.sh_overview_did_joint
        }
    return "${stringResource(what)} · ${activity.date.short()}"
}

/** "12 sept", with the year only when it is another one. */
@Composable
private fun LocalDate.short(today: LocalDate = LocalDate.now()): String {
    val locale = formatLocale()
    return when {
        !isBefore(today.minusDays(1)) && !isAfter(today) -> {
            relativeLabel(today)
        }

        year == today.year -> {
            format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMM"), locale))
        }

        else -> {
            medium()
        }
    }
}
