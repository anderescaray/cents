package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.ButtonStyle
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.IconBadge
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.relativeLabel

/**
 * One expense or payment of [space], and what can be done with it. It always shows the record as
 * it stands in [book]: one that somebody else changes changes here, and one that goes closes this.
 */
@Composable
internal fun RecordDetailSheet(
    space: Space,
    expense: SharedExpense,
    book: SharedBook,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    val here = book.spaces[space.id]
    val record = here?.expenses?.get(expense.id)
    val leave by rememberUpdatedState(close)
    LaunchedEffect(record == null) { if (record == null) leave() }
    if (here == null || record == null) return
    val links by vm.links.collectAsStateWithLifecycle()
    val linked = links[record.id]
    var editing by rememberSaveable { mutableStateOf(false) }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    val line = remember(here, record, book.selfId) { here.line(record, book.selfId) }
    val resting = remember(here, record) { here.settledBy(record) }
    OnboardingSheet(stringResource(record.kindLabel), close, closeLabel = stringResource(R.string.sh_close)) {
        RecordSummary(here, line, book.selfId)
        if (!record.settlement) SplitRows(here, record, book.selfId)
        if (linked != null) LinkedNote()
        if (resting.isNotEmpty()) Resting(here, resting, book.selfId) { opened = it.id }
        if (!record.settlement) {
            CentsButton(
                stringResource(R.string.sh_edit_expense),
                { editing = true },
                Modifier.screenMargin(),
                style = ButtonStyle.TINTED,
            )
        }
        RecordActions(here, line, linked, resting.isEmpty(), book.selfId, vm)
    }
    if (editing) EditExpense(here, record, linked != null, book.selfId, vm) { editing = false }
    opened?.let { id ->
        val payment = here.expenses[id]
        if (payment == null) opened = null else RecordDetailSheet(here, payment, book, vm) { opened = null }
    }
}

private val SharedExpense.kindLabel: Int
    get() =
        when (type) {
            RecordType.EXPENSE -> R.string.sh_detail_expense
            RecordType.REFUND -> R.string.sh_detail_refund
            RecordType.PAYMENT -> R.string.sh_detail_payment
        }

/** What it cost, when and by whom, and in words what it does to the owner. */
@Composable
private fun RecordSummary(
    space: Space,
    line: RecordLine,
    self: String,
) {
    val record = line.record
    Column(Modifier.screenMargin().fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingXs)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
        ) {
            RecordMark(space, record)
            Heading(line.title(), Modifier.weight(1f))
        }
        LeadAmount(
            displayEuros(if (record.refund) -record.cents else record.cents, signed = record.refund),
            CentsTheme.typography.display,
            CentsTheme.colors.label,
        )
        val who = line.paidBy().takeUnless { record.settlement }
        Text(
            listOfNotNull(line.day.relativeLabel(), who).joinToString(" · "),
            style = CentsTheme.typography.subhead,
            color = CentsTheme.colors.secondaryLabel,
        )
        if (record.settlement && record.title.isNotBlank()) {
            Text(record.title, style = CentsTheme.typography.subhead, color = CentsTheme.colors.label)
        }
        if (!record.settlement) {
            val category =
                space
                    .categoryName(
                        record.category,
                    ).ifBlank { stringResource(R.string.sh_detail_no_category) }
            Text(category, style = CentsTheme.typography.subhead, color = CentsTheme.colors.secondaryLabel)
            Column(Modifier.padding(top = CentsDimens.spacingS)) { EffectLine(line, record.effectOn(self)) }
        }
    }
}

/** Two facts and never one sum: what was the owner's, and what will change hands because of it. */
@Composable
private fun EffectLine(
    line: RecordLine,
    effect: Effect,
) {
    line.part()?.let {
        Text(it, style = CentsTheme.typography.headline, color = CentsTheme.colors.label)
    }
    val change = effect.change
    Text(
        when {
            change > 0L && line.record.refund -> stringResource(R.string.sh_detail_effect_less, displayEuros(change))
            change > 0L -> stringResource(R.string.sh_detail_effect_in, displayEuros(change))
            change < 0L && line.record.refund -> stringResource(R.string.sh_detail_effect_share, displayEuros(-change))
            change < 0L -> stringResource(R.string.sh_detail_effect_out, displayEuros(-change))
            else -> stringResource(R.string.sh_detail_effect_none)
        },
        style = CentsTheme.typography.headline,
        color = pendingColor(change),
    )
}

@Composable
private fun SplitRows(
    space: Space,
    record: SharedExpense,
    self: String,
) = SheetSection(stringResource(R.string.sh_detail_split)) {
    val people = record.shares.entries.sortedByDescending { it.key == self }
    people.forEachIndexed { index, (id, cents) ->
        val name = space.members[id].orEmpty()
        SharedRow(
            if (id == self) stringResource(R.string.sh_detail_you) else name,
            amount = displayEuros(cents),
            leading = { PersonBadge(name, id) },
            showSeparator = index != people.lastIndex,
        )
    }
}

/** Only this phone knows it, and it says so. */
@Composable
private fun LinkedNote() =
    SharedRow(
        stringResource(R.string.sh_detail_linked),
        subtitle = stringResource(R.string.sh_detail_linked_note),
        leading = { IconBadge(R.drawable.ic_shared_link, CentsTheme.colors.accent) },
        showSeparator = false,
    )

/** Why it cannot be deleted yet, and the payments to look at first. */
@Composable
private fun Resting(
    space: Space,
    payments: List<SharedExpense>,
    self: String,
    open: (SharedExpense) -> Unit,
) = Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingS)) {
    SheetSection(stringResource(R.string.sh_detail_resting)) {
        Explanation(stringResource(R.string.sh_detail_resting_note))
        payments.forEachIndexed { index, payment ->
            RecordRow(
                space.line(payment, self),
                space,
                showDate = true,
                showSeparator = index != payments.lastIndex,
            ) { open(payment) }
        }
    }
}

/**
 * The expense's form over its detail. If somebody else changes the expense meanwhile, the form says
 * so and confirming stops once to ask again, with everything typed still there.
 */
@Composable
private fun EditExpense(
    space: Space,
    current: SharedExpense,
    linked: Boolean,
    self: String,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    var seen by remember { mutableStateOf(current) }
    val now by rememberUpdatedState(current)
    ExpenseForm(space, self, vm, close, current, paid = linked, onLatest = { seen = now }) { draft ->
        if (seen == now) {
            vm.submit(close) { edit(space.id, now, draft.expense) }
        } else {
            vm.error.value = R.string.sh_core_changed
            seen = now
        }
    }
}
