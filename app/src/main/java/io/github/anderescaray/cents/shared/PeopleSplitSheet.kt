package io.github.anderescaray.cents.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Transaction
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.ui.components.CategoryBadge
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.CentsTextField

/** People tab inside [ShareMovement] for both expenses and incomes. */
@Composable
internal fun PeopleMovementPanel(
    book: SharedBook,
    movement: Transaction,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    if (movement.kind == TransactionKind.EXPENSE) {
        PeopleExpensePanel(book, movement, vm, close)
    } else {
        PeopleIncomePanel(book, movement, vm, close)
    }
}

@Composable
private fun PeopleExpensePanel(
    book: SharedBook,
    movement: Transaction,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    var mode by rememberSaveable { mutableStateOf(0) }
    Options(listOf(R.string.people_split_mode, R.string.people_gave_mode), mode) { mode = it }
    if (mode == 0) {
        PeopleSplitPanel(book, movement, vm, close)
    } else {
        PeopleGavePanel(book, movement, vm, close)
    }
}

@Composable
private fun PeopleSplitPanel(
    book: SharedBook,
    movement: Transaction,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    val contacts = remember(book) { book.contacts() }
    val cents = movement.amount.minorUnits
    var state by remember(book.selfId) { mutableStateOf(PeopleSplitState(book.selfId)) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val shares = state.shares(cents)
    val you = stringResource(R.string.sh_you)
    val defaultTitle = stringResource(R.string.people_shared_expense_default)

    Heading(displayEuros(cents))
    PeopleMultiSelectList(contacts, book, state, shares) { state = state.togglePerson(it) }
    Choices {
        CentsChip(
            stringResource(R.string.people_include_me),
            { state = state.copy(includeMe = !state.includeMe) },
            selected = state.includeMe,
        )
        CentsChip(
            stringResource(R.string.people_custom_split),
            { state = state.withCustomSplit(!state.customSplit, cents) },
            selected = state.customSplit,
        )
        CentsChip(stringResource(R.string.people_add_inline), { adding = !adding }, selected = adding)
    }
    if (adding || contacts.isEmpty()) {
        InlineAddPerson(vm) { personId ->
            state = state.copy(selectedIds = state.selectedIds + personId)
            adding = false
        }
    }
    if (state.customSplit && state.participants.isNotEmpty()) {
        CustomSplitFields(state, contacts, cents) { state = it }
    } else if (state.selectedIds.isNotEmpty()) {
        Note(stringResource(R.string.sh_share, displayEuros(shares[book.selfId] ?: 0L)))
    }
    CentsButton(
        text = stringResource(R.string.sh_save),
        enabled = state.canSave(cents),
        onClick = {
            val selectedPeople = contacts.filter { it.id in state.selectedIds }.associate { it.id to it.name }
            val finalShares = shares.filterValues { it > 0L }
            val title = movement.note?.takeIf { it.isNotBlank() } ?: defaultTitle
            val direct = DirectMovement(movement.id, cents, title, movement.date)
            vm.record { shareWithPeople(direct, selectedPeople, finalShares, you) }
            close()
        },
    )
}

@Composable
private fun PeopleMultiSelectList(
    contacts: List<ContactEntry>,
    book: SharedBook,
    state: PeopleSplitState,
    shares: Map<String, Long>,
    onToggle: (String) -> Unit,
) {
    if (contacts.isEmpty()) return
    CentsListSection {
        contacts.forEachIndexed { index, contact ->
            val isSelected = contact.id in state.selectedIds
            val share = shares[contact.id]?.takeIf { isSelected && !state.customSplit && it > 0L }
            val total = book.balancesWith(contact.id).values.sum()
            CentsListRow(
                title = contact.name,
                subtitle = share?.let { displayEuros(it) } ?: balanceLabel(total),
                leading = { CategoryBadge(contact.name, colorOf(contact.id)) },
                selected = isSelected,
                showSeparator = index != contacts.lastIndex,
                onClick = { onToggle(contact.id) },
            )
        }
    }
}

@Composable
private fun CustomSplitFields(
    state: PeopleSplitState,
    contacts: List<ContactEntry>,
    cents: Long,
    onChange: (PeopleSplitState) -> Unit,
) {
    val shares = state.shares(cents)
    if (state.includeMe) {
        AmountField(
            value = state.typed[state.selfId].orEmpty(),
            onChange = { onChange(state.copy(typed = state.typed + (state.selfId to it))) },
            label = stringResource(R.string.sh_you),
        )
    }
    contacts.filter { it.id in state.selectedIds }.forEach { contact ->
        AmountField(
            value = state.typed[contact.id].orEmpty(),
            onChange = { onChange(state.copy(typed = state.typed + (contact.id to it))) },
            label = contact.name,
        )
    }
    Note(stringResource(R.string.sh_remaining, displayEuros(cents - shares.values.sum())))
}

@Composable
private fun PeopleGavePanel(
    book: SharedBook,
    movement: Transaction,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    val contacts = remember(book) { book.contacts() }
    var adding by rememberSaveable { mutableStateOf(false) }
    val cents = movement.amount.minorUnits
    val you = stringResource(R.string.sh_you)
    val note = movement.note.orEmpty()
    val context = LocalContext.current

    Note(stringResource(R.string.people_who_received_money))
    PeopleTapList(contacts, book) { contact ->
        val title = note.ifBlank { context.getString(R.string.people_gave_default, contact.name) }
        val direct = DirectMovement(movement.id, cents, title, movement.date)
        vm.record { giveToPerson(direct, contact.id, contact.name, you) }
        close()
    }
    InlineAddToggle(contacts.isEmpty(), adding, { adding = !adding }, vm) { adding = false }
}

@Composable
private fun PeopleIncomePanel(
    book: SharedBook,
    movement: Transaction,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    val contacts = remember(book) { book.contacts() }
    var adding by rememberSaveable { mutableStateOf(false) }
    val cents = movement.amount.minorUnits
    val you = stringResource(R.string.sh_you)

    Note(stringResource(R.string.people_who_gave_money))
    PeopleTapList(contacts, book) { contact ->
        val direct = DirectMovement(movement.id, cents, movement.note.orEmpty(), movement.date)
        vm.record { receiveFromPerson(direct, contact.id, contact.name, you) }
        close()
    }
    InlineAddToggle(contacts.isEmpty(), adding, { adding = !adding }, vm) { adding = false }
}

@Composable
private fun PeopleTapList(
    contacts: List<ContactEntry>,
    book: SharedBook,
    onChoose: (ContactEntry) -> Unit,
) {
    if (contacts.isEmpty()) return
    CentsListSection {
        contacts.forEachIndexed { index, contact ->
            val total = book.balancesWith(contact.id).values.sum()
            CentsListRow(
                title = contact.name,
                subtitle = balanceLabel(total),
                leading = { CategoryBadge(contact.name, colorOf(contact.id)) },
                showChevron = true,
                showSeparator = index != contacts.lastIndex,
                onClick = { onChoose(contact) },
            )
        }
    }
}

@Composable
private fun InlineAddToggle(
    empty: Boolean,
    adding: Boolean,
    onToggle: () -> Unit,
    vm: SharedViewModel,
    onAdded: () -> Unit,
) {
    if (!empty) {
        Choices {
            CentsChip(stringResource(R.string.people_add_inline), onToggle, selected = adding)
        }
    }
    if (adding || empty) {
        InlineAddPerson(vm) { onAdded() }
    }
}

@Composable
private fun InlineAddPerson(
    vm: SharedViewModel,
    onAdded: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    val you = stringResource(R.string.sh_you)
    CentsTextField(name, { name = it }, stringResource(R.string.sh_member_name))
    if (name.isNotBlank()) {
        Choices {
            CentsChip(
                label = stringResource(R.string.sh_add_person),
                onClick = {
                    val clean = name.trim()
                    name = ""
                    vm.perform(onAdded) { addDirectPerson(clean, you) }
                },
                selected = true,
            )
        }
    }
}
