package io.github.anderescaray.cents.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsActionRow
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.util.medium

/** Enough to recognise the last few weeks. The rest is one tap away. */
private const val SHOWN = 8

/** What happened between the two, newest first. A row opens the record, and only that. */
@Composable
internal fun PersonActivity(
    events: List<SharedEvent>,
    contact: ContactEntry,
    view: (SharedEvent) -> Unit,
) {
    var all by rememberSaveable { mutableStateOf(false) }
    val shown = if (all) events else events.take(SHOWN)
    val more = shown.size < events.size
    CentsListSection(
        header = stringResource(R.string.sh_contacts_activity),
        footer = stringResource(R.string.sh_contacts_no_activity).takeIf { events.isEmpty() },
    ) {
        shown.forEachIndexed { index, event ->
            key(event.key) { EventRow(event, contact, separated = more || index != shown.lastIndex) { view(event) } }
        }
        if (more) CentsActionRow(stringResource(R.string.sh_contacts_all_activity, events.size), { all = true })
    }
}

/**
 * Between two, what it changed and whose way. In a bigger group only what it was: there is no debt
 * of these two alone to have changed.
 */
@Composable
private fun EventRow(
    event: SharedEvent,
    contact: ContactEntry,
    separated: Boolean,
    onClick: () -> Unit,
) {
    val expense = event.expense
    val change = event.change
    val split = change == null || (!expense.settlement && change != expense.cents && change != -expense.cents)
    val total =
        stringResource(
            R.string.sh_contacts_total,
            displayEuros(expense.cents),
        ).takeIf { split && change != null }
    SharedRow(
        title = eventTitle(event, contact),
        subtitle = listOfNotNull(expense.day.medium(), origin(event.space), total).joinToString(" · "),
        amount = displayEuros(change ?: expense.cents, signed = change != null && change != 0L),
        amountLabel =
            when {
                change == null -> stringResource(R.string.sh_refund).takeIf { expense.refund }
                change > 0L -> stringResource(R.string.sh_contacts_for_you)
                change < 0L -> stringResource(R.string.sh_contacts_for_them)
                else -> stringResource(R.string.sh_contacts_no_change)
            },
        amountColor = change?.let { pendingColor(it) },
        showChevron = true,
        showSeparator = separated,
        onClick = onClick,
    )
}

@Composable
private fun eventTitle(
    event: SharedEvent,
    contact: ContactEntry,
): String {
    val expense = event.expense
    return when {
        expense.title.isNotBlank() -> {
            expense.title
        }

        !expense.settlement -> {
            stringResource(if (event.space.direct) R.string.sh_contacts_debt else R.string.sh_contacts_untitled)
        }

        expense.payer in contact.memberIds -> {
            stringResource(R.string.sh_contacts_paid_you, contact.name)
        }

        else -> {
            stringResource(R.string.sh_contacts_you_paid, contact.name)
        }
    }
}
