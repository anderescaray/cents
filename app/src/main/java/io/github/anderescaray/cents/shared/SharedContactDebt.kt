package io.github.anderescaray.cents.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.searchKey
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.CentsSearchField
import io.github.anderescaray.cents.ui.components.screenMargin

/** A new individual debt, starting from who it is with. */
@Composable
internal fun DebtForSomeone(
    book: SharedBook,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val person = remember(book, chosen) { book.contacts().find { it.id == chosen } }
    if (person == null) {
        ChoosePerson(book, vm, close) { chosen = it }
    } else {
        // Its own form for each person: what was typed for one is not said of another.
        key(person.id) { DirectDebtSheet(person.id, person.name, vm, { chosen = null }, close) }
    }
}

/** The list to pick from. A name nobody has yet can be added from the search itself. */
@Composable
private fun ChoosePerson(
    book: SharedBook,
    vm: SharedViewModel,
    close: () -> Unit,
    choose: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val busy by vm.busy.collectAsStateWithLifecycle()
    val you = stringResource(R.string.sh_you)
    val typed = query.trim()
    val lines = remember(book) { book.peopleLines() }
    val shown = remember(lines, typed) { lines.narrowed(typed, PeopleFilter.ALL) }
    val isNew = typed.isNotEmpty() && lines.none { it.contact.name.searchKey() == typed.searchKey() }
    PanelSheet(stringResource(R.string.sh_contacts_who), close) {
        CentsSearchField(
            query,
            { query = it },
            stringResource(if (lines.isEmpty()) R.string.sh_contacts_name else R.string.sh_contacts_search_or_add),
            Modifier.screenMargin(),
        )
        if (lines.isEmpty() && !isNew) {
            Note(stringResource(R.string.sh_add_person_note), Modifier.screenMargin())
            return@PanelSheet
        }
        CentsListSection {
            shown.forEachIndexed { index, line ->
                key(line.contact.id) {
                    PersonRow(line, separated = isNew || index != shown.lastIndex) { choose(line.contact.id) }
                }
            }
            if (isNew) {
                SharedRow(
                    title = stringResource(R.string.sh_contacts_add_named, typed),
                    leading = { PersonBadge(typed, typed) },
                    showSeparator = false,
                    onClick = { if (!busy) vm.perform(choose) { addDirectPerson(typed, you) } },
                )
            }
        }
    }
}
