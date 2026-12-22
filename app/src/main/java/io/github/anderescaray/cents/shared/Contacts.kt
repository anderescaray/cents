package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CategoryBadge
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.theme.CentsDimens

/** Everybody the owner shares anything with, and what stands between them, space by space. */
@Composable
internal fun Contacts(
    book: SharedBook,
    vm: SharedViewModel,
    open: (String) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val people = remember(book) { book.people() }
    val contacts = remember(book) { people.keys.groupBy(book::contact) }
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.sectionSpacing)) {
        if (contacts.isEmpty()) {
            Note(stringResource(R.string.sh_people_empty), Modifier.padding(horizontal = CentsDimens.screenMargin))
        } else {
            CentsListSection {
                contacts.entries.forEachIndexed { index, (id, ids) ->
                    val name = people[id] ?: people.getValue(ids.first())
                    val total = book.balancesWith(id).values.sum()
                    CentsListRow(
                        title = name,
                        subtitle = balanceLabel(total),
                        leading = { CategoryBadge(name, colorOf(id)) },
                        showChevron = true,
                        showSeparator = index != contacts.size - 1,
                        onClick = { selected = id },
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
        NewPerson(book, vm, { adding = false }) {
            adding = false
            open(it)
        }
    }
    selected?.takeIf { it in contacts }?.let { id ->
        Person(book, vm, id, contacts.getValue(id), { selected = null }) {
            selected = null
            open(it)
        }
    }
}

@Composable
private fun NewPerson(
    book: SharedBook,
    vm: SharedViewModel,
    close: () -> Unit,
    open: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    val you = stringResource(R.string.sh_you)
    Form(stringResource(R.string.sh_add_person), close) {
        Note(stringResource(R.string.sh_add_person_note))
        CentsTextField(name, { name = it }, stringResource(R.string.sh_member_name))
        CentsButton(stringResource(R.string.sh_add_person), {
            val space =
                Space(
                    id = newId(),
                    name = name.trim(),
                    members = mapOf(book.selfId to book.settings.name.ifBlank { you }, newId() to name.trim()),
                    local = LocalState(direct = true),
                )
            vm.perform(open) {
                add(space)
                space.id
            }
        }, enabled = name.isNotBlank())
    }
}

@Composable
private fun Person(
    book: SharedBook,
    vm: SharedViewModel,
    id: String,
    ids: List<String>,
    close: () -> Unit,
    open: (String) -> Unit,
) {
    val people = book.people()
    val name = people[id] ?: people.getValue(ids.first())
    val direct = stringResource(R.string.sh_direct)
    val you = stringResource(R.string.sh_you)
    val balances = book.balancesWith(id)
    val spaces = book.ordered.filter { space -> ids.any { it in space.members } }
    Form(name, close) {
        Heading(balanceLabel(balances.values.sum()))
        CentsListSection(footer = stringResource(R.string.sh_people_note)) {
            spaces.forEachIndexed { index, space ->
                CentsListRow(
                    title = if (space.direct) direct else space.name,
                    subtitle = balanceLabel(balances[space.id] ?: 0L),
                    leading = { space.Mark() },
                    showChevron = true,
                    showSeparator = index != spaces.lastIndex,
                    onClick = { open(space.id) },
                )
            }
        }
        if (spaces.none { it.direct }) {
            CentsChip(direct, {
                val space =
                    Space(
                        id = newId(),
                        name = name,
                        members = mapOf(book.selfId to book.settings.name.ifBlank { you }, ids.first() to name),
                        local = LocalState(direct = true),
                    )
                vm.perform(open) {
                    add(space)
                    space.id
                }
            })
        }
        SamePerson(book, vm, id, ids)
    }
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
