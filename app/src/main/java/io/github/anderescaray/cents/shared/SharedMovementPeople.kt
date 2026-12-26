package io.github.anderescaray.cents.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.ButtonStyle
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsSearchField
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.components.IconBadge
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.relativeLabel

private const val SEARCH_FROM = 8

internal const val LOAN_CONCEPT_TAG = "sharedLoanConcept"

/** Who the money went to or came from. Naming them opens what it can be with them, and writes nothing. */
@Composable
internal fun MoneyPeople(
    meeting: Meeting,
    vm: SharedViewModel,
    go: (MovementStep) -> Unit,
    back: () -> Unit,
) {
    var adding by rememberSaveable { mutableStateOf(meeting.contacts.isEmpty()) }
    var query by rememberSaveable { mutableStateOf("") }
    val you = stringResource(R.string.sh_you)
    val title = if (meeting.paying) R.string.sh_movement_gave else R.string.sh_movement_received
    val searching = meeting.contacts.size > SEARCH_FROM
    val shown = meeting.contacts.filter { !searching || it.name.contains(query.trim(), ignoreCase = true) }
    MovementSheet(stringResource(title), back) {
        MovementHeader(meeting)
        PartTitle(
            stringResource(if (meeting.paying) R.string.sh_movement_to_whom else R.string.sh_movement_from_whom),
            Inset,
        )
        if (searching) CentsSearchField(query, { query = it }, stringResource(R.string.sh_editor_search), Inset)
        Column {
            shown.forEachIndexed { index, contact ->
                key(contact.id) {
                    SharedRow(
                        title = contact.name,
                        subtitle = standing(meeting.book.totals.with(contact.id)),
                        leading = { PersonBadge(contact.name, contact.id) },
                        showChevron = true,
                        showSeparator = index != shown.lastIndex,
                        onClick = { go(MovementStep.Person(contact.id)) },
                    )
                }
            }
        }
        Column {
            WideChoices {
                CentsChip(
                    stringResource(R.string.sh_editor_add_person),
                    { adding = !adding },
                    selected = adding,
                    iconRes = R.drawable.ic_plus,
                )
            }
            Expanding(adding) {
                Box(Inset) {
                    // Added to the list and no more: being new makes nobody the one who was paid.
                    AddPerson(null) { name -> vm.perform({ adding = false }) { addDirectPerson(name, you) } }
                }
            }
        }
    }
}

@Composable
private fun standing(pending: Pending): String =
    when {
        pending.bothWays -> {
            listOf(duePhrase(pending.incoming), duePhrase(-pending.outgoing)).joinToString(" · ")
        }

        else -> {
            duePhrase(pending.net)
        }
    }

/**
 * What it can be with one person: the paying of something pending, or a new debt. When it is more
 * than what is pending it is neither, and that is said rather than cutting the movement in two.
 */
@Composable
internal fun MoneyWith(
    meeting: Meeting,
    contactId: String,
    vm: SharedViewModel,
    go: (MovementStep) -> Unit,
    back: () -> Unit,
) {
    val contact = meeting.contact(contactId) ?: return
    val dues = meeting.duesWith(contactId)
    val (enough, small) = dues.partition { it.cents >= meeting.cents }
    val fresh = meeting.canStartDebt(contactId)
    if (dues.isEmpty() && fresh) {
        // One thing it can be, so that is what is reviewed.
        NewObligation(meeting, contactId, vm, back) { go(MovementStep.Closed) }
        return
    }
    MovementSheet(contact.name, back) {
        MovementHeader(meeting)
        if (enough.isNotEmpty()) PayingRows(meeting, contactId, enough, go)
        if (small.isNotEmpty()) TooMuch(meeting, small)
        if (fresh) {
            Way(
                R.drawable.ic_plus,
                if (meeting.paying) R.string.sh_movement_lent else R.string.sh_movement_borrowed,
                R.string.sh_movement_loan_note,
                separator = false,
            ) { go(MovementStep.Loan(contactId)) }
        }
        if (enough.isEmpty() && !fresh) SomethingElse(meeting, go, back)
    }
}

@Composable
private fun PayingRows(
    meeting: Meeting,
    contactId: String,
    dues: List<Due>,
    go: (MovementStep) -> Unit,
) {
    Column {
        PartTitle(
            stringResource(if (meeting.paying) R.string.sh_movement_pays else R.string.sh_movement_paid_back),
            Inset,
        )
        dues.forEachIndexed { index, due ->
            SharedRow(
                title = placeOf(meeting.book, due),
                subtitle = duePhrase(due.signed),
                leading = { PlaceBadge(meeting.book.spaces.getValue(due.spaceId)) },
                showChevron = true,
                showSeparator = index != dues.lastIndex,
                onClick = { go(MovementStep.Pay(contactId, due.key)) },
            )
        }
    }
}

@Composable
internal fun PlaceBadge(space: Space) {
    if (space.direct) IconBadge(R.drawable.ic_shared_person, CentsTheme.colors.accent) else SpaceBadge(space)
}

@Composable
internal fun placeOf(
    book: SharedBook,
    due: Due,
): String = if (due.direct) stringResource(R.string.sh_editor_individual) else book.spaces.getValue(due.spaceId).name

/** Why it cannot pay what is pending: a movement of the bank's is one record, and is never two. */
@Composable
private fun TooMuch(
    meeting: Meeting,
    dues: List<Due>,
) {
    Column(Inset, verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingXs)) {
        PartTitle(stringResource(R.string.sh_movement_too_much))
        dues.forEach { Note("${placeOf(meeting.book, it)} · ${duePhrase(it.signed)}") }
        Note(stringResource(R.string.sh_movement_too_much_note, displayEuros(meeting.cents)))
    }
}

@Composable
private fun SomethingElse(
    meeting: Meeting,
    go: (MovementStep) -> Unit,
    back: () -> Unit,
) {
    Column(Inset, verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingS)) {
        CentsButton(stringResource(R.string.sh_movement_someone_else), back, style = ButtonStyle.TINTED)
        CentsButton(
            stringResource(R.string.sh_movement_something_else),
            { go(MovementStep.Menu) },
            style = ButtonStyle.TINTED,
        )
        if (meeting.paying) Note(stringResource(R.string.sh_movement_too_much_split))
    }
}

/** Money lent or borrowed: what stands with them before and after, and where it is written. */
@Composable
internal fun NewObligation(
    meeting: Meeting,
    contactId: String,
    vm: SharedViewModel,
    back: () -> Unit,
    done: () -> Unit,
) {
    val contact = meeting.contact(contactId) ?: return
    val saving by vm.saving.collectAsStateWithLifecycle()
    var concept by rememberSaveable { mutableStateOf(meeting.note) }
    val you = stringResource(R.string.sh_you)
    val paying = meeting.paying
    val before = meeting.book.directBalanceWith(contactId)
    val named =
        stringResource(if (paying) R.string.sh_movement_loan_to else R.string.sh_movement_loan_from, contact.name)
    EditorSheet(
        title = stringResource(if (paying) R.string.sh_movement_lent else R.string.sh_movement_borrowed),
        changed = concept != meeting.note,
        close = back,
        footer = {
            Note(stringResource(if (paying) R.string.sh_movement_lent_books else R.string.sh_movement_borrowed_books))
            CentsButton(
                stringResource(R.string.sh_movement_link),
                {
                    val title = concept.trim().ifEmpty { named }
                    val loan = DirectMovement(meeting.movement.id, meeting.cents, title, meeting.movement.date)
                    vm.settle(done) { newObligation(loan, contactId, contact.name, before, you) }
                },
                enabled = !saving,
            )
        },
    ) {
        BankAmount(meeting.cents, named)
        StepLine(before, if (paying) before + meeting.cents else before - meeting.cents, Inset)
        Column {
            RowLine()
            DetailRow(
                stringResource(R.string.sh_editor_destination),
                stringResource(R.string.sh_editor_individual),
                onClick = null,
            )
            DetailRow(
                stringResource(R.string.sh_editor_date),
                meeting.movement.date.relativeLabel(),
                separator = false,
                onClick = null,
            )
        }
        Column(Inset, verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingS)) {
            Box(Modifier.clip(RoundedCornerShape(14.dp)).background(CentsTheme.colors.fill)) {
                CentsTextField(
                    concept,
                    { concept = it },
                    stringResource(R.string.sh_editor_concept_optional),
                    Modifier.testTag(LOAN_CONCEPT_TAG),
                )
            }
            Note(stringResource(R.string.sh_editor_only_here))
        }
    }
}

/** The payment sheet over the bank's movement, starting from the one that was picked. */
@Composable
internal fun PayDue(
    meeting: Meeting,
    step: MovementStep.Pay,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    val dues = meeting.duesWith(step.contact).filter { it.cents >= meeting.cents }
    PaymentSheet(meeting.book, dues, vm, close, meeting.movement, dues.find { it.key == step.due })
}
