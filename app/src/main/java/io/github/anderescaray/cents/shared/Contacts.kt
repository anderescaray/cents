package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CategoryBadge
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.components.UndoBanner
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.medium

/** Everybody the owner shares anything with, and what stands between them, combined and space by space. */
@Composable
internal fun Contacts(
    book: SharedBook,
    vm: SharedViewModel,
    open: (String) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val contacts = remember(book) { book.contacts() }
    val byId = remember(contacts) { contacts.associateBy { it.id } }
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.sectionSpacing)) {
        if (contacts.isEmpty()) {
            Note(stringResource(R.string.sh_people_empty), Modifier.padding(horizontal = CentsDimens.screenMargin))
        } else {
            CentsListSection {
                contacts.forEachIndexed { index, contact ->
                    val total = book.balancesWith(contact.id).values.sum()
                    CentsListRow(
                        title = contact.name,
                        subtitle =
                            when {
                                total > 0L -> stringResource(R.string.people_owes_me)
                                total < 0L -> stringResource(R.string.people_i_owe)
                                else -> stringResource(R.string.sh_square)
                            },
                        trailing =
                            if (total != 0L) {
                                {
                                    Text(
                                        text = displayEuros(if (total > 0L) total else -total),
                                        style = CentsTheme.typography.title3,
                                        color = balanceColor(total),
                                        maxLines = 1,
                                    )
                                }
                            } else {
                                null
                            },
                        leading = { CategoryBadge(contact.name, colorOf(contact.id)) },
                        showChevron = true,
                        showSeparator = index != contacts.lastIndex,
                        onClick = { selected = contact.id },
                    )
                }
            }
        }
        CentsButton(
            stringResource(R.string.sh_add_person),
            { adding = true },
            Modifier.padding(horizontal = CentsDimens.screenMargin),
        )
    }
    if (adding) {
        NewPerson(vm, { adding = false }) { personId ->
            adding = false
            selected = personId
        }
    }
    selected?.let(byId::get)?.let { contact ->
        Person(book, vm, contact, { selected = null }) { spaceId ->
            selected = null
            open(spaceId)
        }
    }
}

@Composable
private fun NewPerson(
    vm: SharedViewModel,
    close: () -> Unit,
    added: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    val you = stringResource(R.string.sh_you)
    Form(stringResource(R.string.sh_add_person), close) {
        Note(stringResource(R.string.sh_add_person_note))
        CentsTextField(name, { name = it }, stringResource(R.string.sh_member_name))
        CentsButton(stringResource(R.string.sh_add_person), {
            vm.perform(added) { addDirectPerson(name, you) }
        }, enabled = name.isNotBlank())
    }
}

@Composable
private fun Person(
    book: SharedBook,
    vm: SharedViewModel,
    contact: ContactEntry,
    close: () -> Unit,
    open: (String) -> Unit,
) {
    var addingDebt by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<DirectItem?>(null) }
    val balances = book.balancesWith(contact.id)
    val total = balances.values.sum()
    val sharedSpaces =
        book.ordered.filter { space -> !space.direct && contact.memberIds.any { it in space.members } }
    val directTotal = book.directBalanceWith(contact.id)
    val directItems = book.directItemsFor(contact.memberIds)
    val erased by vm.erased.collectAsStateWithLifecycle()

    Form(contact.name, close) {
        Heading(balanceLabel(total))
        CentsButton(stringResource(R.string.people_add_debt), { addingDebt = true })
        if (erased != null && book.spaces[erased?.spaceId]?.direct == true) {
            UndoBanner(stringResource(R.string.sh_removed), vm::undo)
        }
        if (sharedSpaces.isNotEmpty()) {
            PersonSpacesSection(sharedSpaces, balances, open)
        }
        PersonDirectSection(directTotal, directItems, contact.memberIds) { deleting = it }
        SamePerson(book, vm, contact.id, contact.memberIds.toList())
    }
    if (addingDebt) {
        DirectDebtSheet(contact.id, contact.name, vm) { addingDebt = false }
    }
    deleting?.let { item -> DeleteDirectItemAlert(item, vm) { deleting = null } }
}

@Composable
private fun PersonSpacesSection(
    spaces: List<Space>,
    balances: Map<String, Long>,
    open: (String) -> Unit,
) {
    CentsListSection(
        header = stringResource(R.string.sh_spaces),
        footer = stringResource(R.string.sh_people_note),
    ) {
        spaces.forEachIndexed { index, space ->
            CentsListRow(
                title = space.name,
                subtitle = balanceLabel(balances[space.id] ?: 0L),
                leading = { space.Mark() },
                showChevron = true,
                showSeparator = index != spaces.lastIndex,
                onClick = { open(space.id) },
            )
        }
    }
}

@Composable
private fun PersonDirectSection(
    directTotal: Long,
    items: List<DirectItem>,
    memberIds: Set<String>,
    onDelete: (DirectItem) -> Unit,
) {
    CentsListSection(
        header = stringResource(R.string.people_outside_spaces),
        footer = stringResource(R.string.people_outside_empty).takeIf { items.isEmpty() },
    ) {
        CentsListRow(
            title = stringResource(R.string.people_outside_balance),
            subtitle = balanceLabel(directTotal),
            value = displayEuros(directTotal, signed = directTotal != 0L),
            valueColor = balanceColor(directTotal),
            showSeparator = items.isNotEmpty(),
        )
        items.forEachIndexed { index, item ->
            val impact = item.expense.impactWith(memberIds)
            val title = item.expense.title.ifBlank { stringResource(R.string.sh_paid) }
            val totalNote =
                stringResource(R.string.sh_total, displayEuros(item.expense.cents))
                    .takeIf { item.expense.shares.size > 1 }
            CentsListRow(
                title = title,
                subtitle = listOfNotNull(item.expense.day.medium(), totalNote).joinToString(" · "),
                value = displayEuros(impact, signed = impact != 0L),
                valueColor = balanceColor(impact),
                showSeparator = index != items.lastIndex,
                onClick = { onDelete(item) },
            )
        }
    }
}

@Composable
private fun DeleteDirectItemAlert(
    item: DirectItem,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    val title = item.expense.title.ifBlank { stringResource(R.string.sh_paid) }
    CentsAlert(
        title = stringResource(R.string.sh_delete),
        message = "$title · ${displayEuros(item.expense.cents)}",
        confirmLabel = stringResource(R.string.sh_delete),
        onConfirm = {
            close()
            vm.erase(item.space, item.expense.id)
        },
        onDismiss = close,
        dismissLabel = stringResource(R.string.sh_close),
        destructive = true,
    )
}

/** Two entries that are one person, on this phone only. It settles nothing and tells nobody. */
@Composable
private fun SamePerson(
    book: SharedBook,
    vm: SharedViewModel,
    id: String,
    ids: List<String>,
) {
    val people = book.people()
    val linked = ids.filter { it != id }
    val others = people.keys.filter { it != id && it !in ids && book.contact(it) == it }
    if (linked.isEmpty() && others.isEmpty()) return
    Note(stringResource(R.string.sh_same_person))
    Choices {
        linked.forEach { alias ->
            CentsChip(people.getValue(alias), {
                vm.perform {
                    associate(alias, null)
                    alias
                }
            }, selected = true)
        }
        others.forEach { other ->
            CentsChip(people.getValue(other), {
                vm.perform {
                    associate(other, id)
                    other
                }
            }, colorArgb = colorOf(other))
        }
    }
}
