package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.ButtonStyle
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsCard
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.IconBadge
import io.github.anderescaray.cents.ui.components.UndoBanner
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme

/** What the person sheet has open over it. One at a time. */
private enum class PersonPanel { PAYMENT, DEBT, JOIN }

/** One person: what is pending, where it comes from, and what happened between the two. */
@Composable
internal fun PersonSheet(
    book: SharedBook,
    line: PersonLine,
    vm: SharedViewModel,
    close: () -> Unit,
    open: (String) -> Unit,
) {
    val contact = line.contact
    val dues = remember(book, contact) { book.totals.duesWith(contact.id) }
    val events = remember(book, contact) { book.eventsWith(contact) }
    var panel by rememberSaveable { mutableStateOf<PersonPanel?>(null) }
    var start by rememberSaveable { mutableStateOf<String?>(null) }
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }

    PanelSheet(stringResource(R.string.sh_contacts_person), close, stringResource(R.string.sh_close)) {
        PersonHeader(book, contact)
        PersonPending(line.pending)
        PersonActions(line.pending.settled, {
            start = null
            panel = PersonPanel.PAYMENT
        }) { panel = PersonPanel.DEBT }
        JustDone(vm)
        if (dues.isNotEmpty()) {
            Breakdown(book, contact, dues, open) {
                start = it.key
                panel = PersonPanel.PAYMENT
            }
        }
        PersonActivity(events, contact) { viewing = it.key }
        JoinRow(book, contact) { panel = PersonPanel.JOIN }
        ForgetPerson(book, line, vm, close)
    }
    val shut = { panel = null }
    when (panel) {
        PersonPanel.PAYMENT -> PaymentSheet(book, dues, vm, shut, start = dues.find { it.key == start })
        PersonPanel.DEBT -> DirectDebtSheet(contact.id, contact.name, vm, close = shut)
        PersonPanel.JOIN -> JoinSheet(book, contact, vm, shut)
        null -> Unit
    }
    events.find { it.key == viewing }?.let { RecordDetailSheet(it.space, it.expense, book, vm) { viewing = null } }
}

@Composable
private fun PersonHeader(
    book: SharedBook,
    contact: ContactEntry,
) {
    val spaces = remember(book, contact) { book.spacesWith(contact).joinToString { it.name } }
    Row(
        Modifier.fillMaxWidth().screenMargin(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
    ) {
        PersonBadge(contact.name, contact.id, size = 52.dp)
        Column(Modifier.weight(1f)) {
            Text(contact.name, style = CentsTheme.typography.title2, color = CentsTheme.colors.label)
            if (spaces.isNotEmpty()) Note(stringResource(R.string.sh_contacts_in_spaces, spaces))
        }
    }
}

/** Each side in words. The net is said only when there are two, and never offered as one payment. */
@Composable
private fun PersonPending(pending: Pending) {
    // Lands only for a payment made with this open, not on somebody who was already settled.
    val wasPending = rememberSaveable { !pending.settled }
    CentsCard(Modifier.screenMargin()) {
        Column(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
            verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
        ) {
            when {
                pending.settled -> {
                    Settled(
                        stringResource(R.string.sh_visual_settled),
                        stringResource(R.string.sh_contacts_settled_note),
                        animate = wasPending,
                    )
                }

                pending.bothWays -> {
                    Halves(
                        first = { Side(pending.incoming, CentsTheme.typography.title1) },
                        second = { Side(-pending.outgoing, CentsTheme.typography.title1) },
                    )
                    Text(
                        netPhrase(pending),
                        style = CentsTheme.typography.subhead,
                        color = CentsTheme.colors.secondaryLabel,
                    )
                }

                else -> {
                    Side(pending.net, CentsTheme.typography.display)
                }
            }
        }
    }
}

@Composable
private fun Side(
    signed: Long,
    style: TextStyle,
) {
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingXs)) {
        Note(sideLabel(signed))
        LeadAmount(displayEuros(if (signed < 0L) -signed else signed), style, pendingColor(signed))
    }
}

/** Off the list of people. Not while something is pending: it would go on counting out of sight. */
@Composable
private fun ForgetPerson(
    book: SharedBook,
    line: PersonLine,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    val contact = line.contact
    val busy by vm.busy.collectAsStateWithLifecycle()
    var asking by rememberSaveable { mutableStateOf(false) }
    val settled = line.pending.settled
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingS)) {
        TextLink(
            stringResource(R.string.sh_contacts_forget),
            { asking = true },
            enabled = settled && !busy,
            destructive = true,
        )
        if (!settled) Note(stringResource(R.string.sh_contacts_forget_pending), Modifier.screenMargin())
    }
    if (!asking) return
    val spaces =
        remember(book, contact) {
            book.spacesWith(contact).filter { space -> contact.memberIds.any { it in space.present } }
        }
    CentsAlert(
        title = stringResource(R.string.sh_contacts_forget_ask, contact.name),
        message =
            listOfNotNull(
                stringResource(R.string.sh_contacts_forget_note),
                spaces
                    .takeIf { it.isNotEmpty() }
                    ?.let { all -> stringResource(R.string.sh_contacts_forget_spaces, all.joinToString { it.name }) },
            ).joinToString(" "),
        confirmLabel = stringResource(R.string.action_delete),
        onConfirm = {
            asking = false
            vm.perform({ close() }) {
                forget(contact)
                contact.id
            }
        },
        onDismiss = { asking = false },
        dismissLabel = stringResource(R.string.action_cancel),
        destructive = true,
    )
}

/** The tick, and what it means here. */
@Composable
internal fun Settled(
    title: String,
    note: String,
    animate: Boolean,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
    ) {
        SettledMark(animate = animate)
        Column(Modifier.weight(1f)) {
            Text(title, style = CentsTheme.typography.headline, color = CentsTheme.colors.label)
            Note(note)
        }
    }
}

@Composable
private fun PersonActions(
    settled: Boolean,
    pay: () -> Unit,
    addDebt: () -> Unit,
) {
    Column(Modifier.screenMargin(), verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingM)) {
        if (!settled) CentsButton(stringResource(R.string.sh_payments_pay), pay)
        CentsButton(
            stringResource(R.string.people_add_debt),
            addDebt,
            style = if (settled) ButtonStyle.PRIMARY else ButtonStyle.TINTED,
        )
    }
}

/** What was just written or deleted, taken back from here: this sheet covers the screen's own banner. */
@Composable
private fun JustDone(vm: SharedViewModel) {
    val recorded by vm.recorded.collectAsStateWithLifecycle()
    val erased by vm.erased.collectAsStateWithLifecycle()
    when {
        recorded != null -> {
            UndoBanner(stringResource(R.string.sh_contacts_recorded), vm::undoRecorded, Modifier.screenMargin())
        }

        erased != null -> {
            UndoBanner(stringResource(R.string.sh_removed), vm::undo, Modifier.screenMargin())
        }
    }
}

/** One row per payment and where it comes from. They are paid apart, never as one. */
@Composable
private fun Breakdown(
    book: SharedBook,
    contact: ContactEntry,
    dues: List<Due>,
    open: (String) -> Unit,
    pay: (Due) -> Unit,
) {
    val grouped = remember(dues) { dues.filter { book.spaces.getValue(it.spaceId).simplifies(it) } }
    CentsListSection(
        header = stringResource(R.string.sh_contacts_breakdown),
        footer =
            stringResource(R.string.sh_payments_simplified).takeIf { grouped.isNotEmpty() },
    ) {
        dues.forEachIndexed { index, due ->
            val space = book.spaces.getValue(due.spaceId)
            val alias = space.members[due.other].takeIf { it != contact.name }
            val archived = stringResource(R.string.sh_contacts_archived).takeIf { due.archived }
            SharedRow(
                title = origin(space),
                subtitle = listOfNotNull(alias, archived).joinToString(" · ").ifEmpty { null },
                amount = displayEuros(due.cents),
                amountLabel = sideLabel(due.signed),
                amountColor = pendingColor(due.signed),
                leading = { OriginBadge(space) },
                showChevron = true,
                showSeparator = index != dues.lastIndex,
                onClick = { if (space.direct) pay(due) else open(space.id) },
            )
        }
    }
}

/** Where something between two people comes from: the space, or nothing but the two of them. */
@Composable
internal fun origin(space: Space): String =
    if (space.direct) stringResource(R.string.sh_contacts_individual) else space.name

@Composable
internal fun OriginBadge(space: Space) {
    if (space.direct) IconBadge(R.drawable.ic_shared_person, CentsTheme.colors.accent) else SpaceBadge(space)
}
