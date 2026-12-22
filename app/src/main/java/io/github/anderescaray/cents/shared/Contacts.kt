package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsTextField

@Composable
internal fun Contacts(
    book: SharedBook,
    vm: SharedViewModel,
    open: (String) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    val people = book.people()
    val direct = stringResource(R.string.sh_direct)
    val self = stringResource(R.string.sh_your_name)
    Column(Modifier.padding(horizontal = 16.dp)) {
        CentsTextField(name, { name = it }, stringResource(R.string.sh_member_name))
        CentsChip(stringResource(R.string.sh_add_member), {
            if (name.isNotBlank()) {
                val space =
                    Space(newId(), name.trim(), mapOf(book.selfId to self, newId() to name.trim()), direct = true)
                vm.perform({
                    name = ""
                    open(it)
                }) {
                    add(space)
                    space.id
                }
            }
        })
        people.keys.groupBy(book::contact).forEach { (id, ids) ->
            val balances = book.balancesWith(id)
            CentsListRow(
                title = people[id] ?: people.getValue(ids.first()),
                value = personalBalance(balances.values.sum()),
                onClick = { selected = if (selected == id) null else id },
            )
            if (selected == id) {
                val spaces = book.spaces.values.filter { space -> ids.any { it in space.members } }
                spaces.forEach { space ->
                    CentsListRow(
                        title = if (space.direct) direct else space.name,
                        value = personalBalance(balances[space.id] ?: 0L),
                        onClick = { open(space.id) },
                    )
                }
                if (spaces.none { it.direct }) {
                    CentsChip(direct, {
                        val contact = ids.first()
                        val members = mapOf(book.selfId to self, contact to people.getValue(contact))
                        val space = Space(newId(), direct, members, direct = true)
                        vm.perform(open) {
                            add(space)
                            space.id
                        }
                    })
                }
                ContactLinks(book, vm, id, ids)
            }
        }
    }
}

@Composable
private fun ContactLinks(
    book: SharedBook,
    vm: SharedViewModel,
    id: String,
    ids: List<String>,
) {
    val people = book.people()
    ids.filter { it != id }.forEach { alias ->
        CentsListRow(people.getValue(alias), subtitle = stringResource(R.string.sh_unlink), onClick = {
            vm.perform {
                associate(alias, null)
                alias
            }
        })
    }
    people.keys.filter { it != id && book.contact(it) == it }.forEach { to ->
        CentsListRow(people.getValue(to), subtitle = stringResource(R.string.sh_link), onClick = {
            vm.perform {
                associate(id, to)
                to
            }
        })
    }
}
