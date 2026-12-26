package io.github.anderescaray.cents.shared

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.searchKey
import io.github.anderescaray.cents.ui.components.ButtonStyle
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsCard
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.CentsSearchField
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.theme.CentsDimens

/** Everybody the owner shares anything with, and what is still to be paid between them. */
@Composable
internal fun Contacts(
    book: SharedBook,
    vm: SharedViewModel,
    adding: Boolean = false,
    onAdding: (Boolean) -> Unit = {},
    /** Whose sheet is open, when something outside the list opens it too. */
    person: MutableState<String?> = rememberSaveable { mutableStateOf(null) },
    open: (String) -> Unit,
) {
    var selected by person
    val lines = remember(book) { book.peopleLines() }
    if (lines.isEmpty()) {
        NobodyYet { onAdding(true) }
    } else {
        People(lines, vm, { onAdding(true) }) { selected = it }
    }
    if (adding) {
        NewPerson(book, vm, { onAdding(false) }) { personId ->
            onAdding(false)
            selected = personId
        }
    }
    val shown = remember(lines, selected) { lines.find { it.contact.id == selected } }
    shown?.let {
        PersonSheet(book, it, vm, { selected = null }) { spaceId ->
            selected = null
            open(spaceId)
        }
    }
}

@Composable
private fun NobodyYet(add: () -> Unit) {
    CentsCard(Modifier.screenMargin()) {
        Heading(stringResource(R.string.sh_contacts_empty_title))
        CentsButton(stringResource(R.string.sh_add_person), add, Modifier.padding(top = CentsDimens.spacingM))
    }
}

@Composable
private fun People(
    lines: List<PersonLine>,
    vm: SharedViewModel,
    add: () -> Unit,
    choose: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(PeopleFilter.ALL) }
    val shown = remember(lines, query, filter) { lines.narrowed(query, filter) }
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.sectionSpacing)) {
        Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingS)) {
            Row(
                Modifier.screenMargin(),
                horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingS),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CentsSearchField(
                    query,
                    { query = it },
                    stringResource(R.string.sh_contacts_search),
                    Modifier.weight(1f),
                )
                if (lines.size > 1) PeopleOrderButton(lines, vm)
            }
            // Scrolls from edge to edge, and rests on the margin like everything else.
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = CentsDimens.screenMargin),
                horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingS),
            ) {
                PeopleFilter.entries.forEach {
                    CentsChip(stringResource(it.label), { filter = it }, selected = filter == it)
                }
            }
        }
        if (shown.isEmpty()) {
            CentsCard(Modifier.screenMargin()) {
                val typed = query.trim()
                Note(
                    if (typed.isEmpty()) {
                        stringResource(filter.nobody)
                    } else {
                        stringResource(R.string.sh_contacts_no_match, typed)
                    },
                )
            }
        } else {
            CentsListSection {
                shown.forEachIndexed { index, line ->
                    key(line.contact.id) {
                        PersonRow(line, separated = index != shown.lastIndex) { choose(line.contact.id) }
                    }
                }
            }
        }
        CentsButton(stringResource(R.string.sh_add_person), add, Modifier.screenMargin(), style = ButtonStyle.TINTED)
    }
}

/** One side has its amount at the end. Both sides are both said, and what they net to is not. */
@Composable
internal fun PersonRow(
    line: PersonLine,
    separated: Boolean,
    selected: Boolean? = null,
    onClick: () -> Unit,
) {
    val (contact, pending) = line
    val oneWay = !pending.settled && !pending.bothWays
    SharedRow(
        title = contact.name,
        subtitle =
            when {
                pending.settled -> {
                    stringResource(R.string.sh_visual_settled)
                }

                pending.bothWays -> {
                    listOf(duePhrase(pending.incoming), duePhrase(-pending.outgoing)).joinToString("\n")
                }

                else -> {
                    null
                }
            },
        amount = if (oneWay) displayEuros(maxOf(pending.incoming, pending.outgoing)) else null,
        amountLabel = if (oneWay) sideLabel(pending.net) else null,
        amountColor = pendingColor(pending.net),
        leading = { PersonBadge(contact.name, contact.id) },
        showChevron = selected == null,
        showSeparator = separated,
        selected = selected,
        onClick = onClick,
    )
}

/** Which way it goes with one person, without the figure. */
@Composable
internal fun sideLabel(signed: Long): String =
    stringResource(if (signed < 0L) R.string.sh_contacts_you_owe else R.string.sh_contacts_owes_you)

@Composable
private fun NewPerson(
    book: SharedBook,
    vm: SharedViewModel,
    close: () -> Unit,
    added: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    val busy by vm.busy.collectAsStateWithLifecycle()
    val you = stringResource(R.string.sh_you)
    val known = remember(book, name) { book.contacts().find { it.name.searchKey() == name.searchKey() } }
    PanelSheet(stringResource(R.string.sh_contacts_new), close) {
        CentsListSection {
            CentsTextField(name, { name = it }, stringResource(R.string.sh_contacts_name))
        }
        // Two people can share a name, so it is said and not refused.
        known?.let { Note(stringResource(R.string.sh_contacts_known, it.name), Modifier.screenMargin()) }
        CentsButton(stringResource(R.string.sh_add_person), {
            vm.perform(added) { addDirectPerson(name, you) }
        }, Modifier.screenMargin(), enabled = name.isNotBlank() && !busy)
    }
}
