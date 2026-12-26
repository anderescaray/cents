package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.IconBadge
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.medium
import io.github.anderescaray.cents.ui.util.relativeLabel
import java.time.LocalDate

internal fun Space.lines(
    filter: ExpenseFilter,
    self: String,
): List<RecordLine> {
    val records = filtered(filter)
    return records.mapIndexed { index, record ->
        line(
            record,
            self,
            first = records.getOrNull(index - 1)?.date != record.date,
            last = records.getOrNull(index + 1)?.date != record.date,
        )
    }
}

/** A record as its row says it, worked out once for the whole list and not again on scrolling. */
@Immutable
internal data class RecordLine(
    val record: SharedExpense,
    val payer: String,
    /** Whom a payment between people was for. */
    val receiver: String,
    val byOwner: Boolean,
    val toOwner: Boolean,
    /** The owner's share, or null where they have none. */
    val share: Long?,
    /** The first of its day, which carries the day over it. */
    val first: Boolean,
    val last: Boolean,
) {
    val day: LocalDate get() = record.day
}

internal fun Space.line(
    record: SharedExpense,
    self: String,
    first: Boolean = true,
    last: Boolean = true,
): RecordLine {
    val receiver =
        record.shares.keys
            .first()
            .takeIf { record.settlement }
    return RecordLine(
        record = record,
        payer = members[record.payer].orEmpty(),
        receiver = receiver?.let(members::get).orEmpty(),
        byOwner = record.payer == self,
        toOwner = receiver == self,
        share = record.shares[self].takeUnless { record.settlement },
        first = first,
        last = last,
    )
}

/** One item a record, so that a trip of a thousand expenses lays out the dozen on screen. */
internal fun LazyListScope.recordLines(
    lines: List<RecordLine>,
    space: Space,
    today: LocalDate,
    modifier: Modifier = Modifier,
    open: (SharedExpense) -> Unit,
) {
    items(lines, key = { "record/${it.record.id}" }, contentType = { "record" }) { line ->
        Column(
            sharedPlacement()
                .then(modifier)
                .screenMargin()
                .fillMaxWidth()
                .cardPiece(line.first, line.last),
        ) {
            if (line.first) DayHeading(line.day, today)
            RecordRow(line, space) { open(line.record) }
        }
    }
}

@Composable
private fun DayHeading(
    day: LocalDate,
    today: LocalDate,
) {
    Text(
        day.relativeLabel(today),
        Modifier
            .semantics { heading() }
            .padding(horizontal = CentsDimens.rowHorizontalPadding)
            .padding(top = CentsDimens.spacingM),
        style = CentsTheme.typography.footnote,
        color = CentsTheme.colors.secondaryLabel,
    )
}

@Composable
internal fun RecordRow(
    line: RecordLine,
    space: Space,
    showDate: Boolean = false,
    showSeparator: Boolean = !line.last,
    onClick: () -> Unit,
) {
    val record = line.record
    val title = line.title()
    val amount = displayEuros(if (record.refund) -record.cents else record.cents, signed = record.refund)
    val details = listOfNotNull(line.day.medium().takeIf { showDate }, line.details()).joinToString(" · ")
    val part = line.part()
    SharedRow(
        title = title,
        subtitle = listOfNotNull(details, part).joinToString("\n"),
        amount = amount,
        amountColor = CentsTheme.colors.secondaryLabel.takeIf { record.settlement },
        leading = { RecordMark(space, record) },
        showSeparator = showSeparator,
        spoken = listOfNotNull(title, amount, details.replace("\n", ", "), part).joinToString(", "),
        onClick = onClick,
    )
}

@Composable
internal fun RecordMark(
    space: Space,
    record: SharedExpense,
) {
    when {
        record.settlement -> IconBadge(R.drawable.ic_shared_settle, CentsTheme.colors.secondaryLabel)
        record.category.isBlank() -> IconBadge(R.drawable.ic_shared_split, CentsTheme.colors.secondaryLabel)
        else -> space.CategoryMark(record.category)
    }
}

@Composable
internal fun RecordLine.title(): String =
    when {
        !record.settlement -> record.title
        byOwner -> stringResource(R.string.sh_detail_you_to, receiver)
        toOwner -> stringResource(R.string.sh_detail_to_you, payer)
        else -> stringResource(R.string.sh_direction, payer, receiver)
    }

/** Who put the money down, or who a shop gave it back to. */
@Composable
internal fun RecordLine.paidBy(): String =
    when {
        record.refund && byOwner -> stringResource(R.string.sh_detail_got_back_you)
        record.refund -> stringResource(R.string.sh_detail_got_back, payer)
        byOwner -> stringResource(R.string.sh_detail_paid_you)
        else -> stringResource(R.string.sh_detail_paid, payer)
    }

@Composable
private fun RecordLine.details(): String {
    if (record.settlement) {
        val payment = stringResource(R.string.sh_detail_payment)
        return if (record.title.isBlank()) payment else "${record.title} · $payment"
    }
    val people = record.shares.size
    val shared = pluralStringResource(R.plurals.sh_detail_people, people, people)
    val said = "${paidBy()} · $shared"
    return if (record.refund) "${stringResource(R.string.sh_detail_refund)}\n$said" else said
}

/** What it is to the owner. Nothing, for a payment: there it is the whole of it. */
@Composable
internal fun RecordLine.part(): String? =
    when {
        record.settlement -> {
            null
        }

        share != null -> {
            // A refund takes away from what was theirs.
            val part = displayEuros(if (record.refund) -share else share, signed = record.refund && share != 0L)
            stringResource(R.string.sh_detail_share, part)
        }

        byOwner && !record.refund -> {
            stringResource(R.string.sh_detail_advanced)
        }

        else -> {
            stringResource(R.string.sh_detail_absent)
        }
    }
