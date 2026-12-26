package io.github.anderescaray.cents.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.screenMargin

/** The way into [JoinSheet]. A name that looks repeated is pointed out here, and never joined by itself. */
@Composable
internal fun JoinRow(
    book: SharedBook,
    contact: ContactEntry,
    onClick: () -> Unit,
) {
    val joined = contact.memberIds.size > 1
    val alike = remember(book, contact) { book.alikeTo(contact).joinToString { it.name } }
    val alone = remember(book) { book.contacts().size == 1 }
    if (alone && !joined) return
    CentsListSection {
        SharedRow(
            title = stringResource(R.string.sh_contacts_join),
            subtitle =
                when {
                    alike.isNotEmpty() -> stringResource(R.string.sh_contacts_join_alike, alike)
                    joined -> stringResource(R.string.sh_contacts_join_joined)
                    else -> stringResource(R.string.sh_contacts_join_note)
                },
            showChevron = true,
            showSeparator = false,
            onClick = onClick,
        )
    }
}

/** An entry about to be joined to this person, or taken apart from them. */
private data class Joining(
    val id: String,
    val name: String,
    val apart: Boolean,
)

/** Two entries that are one person, on this phone only. It settles nothing and tells nobody. */
@Composable
internal fun JoinSheet(
    book: SharedBook,
    contact: ContactEntry,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    var asking by remember { mutableStateOf<Joining?>(null) }
    val people = remember(book) { book.people() }
    val joined = remember(contact) { (contact.memberIds - contact.id).toList() }
    val alike = remember(book, contact) { book.alikeTo(contact) }
    val others = remember(book, contact) { book.contacts() - contact - alike.toSet() }
    PanelSheet(stringResource(R.string.sh_contacts_join), close, stringResource(R.string.sh_close)) {
        Note(stringResource(R.string.sh_contacts_join_explain, contact.name), Modifier.screenMargin())
        if (joined.isNotEmpty()) {
            Entries(book, R.string.sh_contacts_joined, joined.map { it to people.getValue(it) }) { (id, name) ->
                asking = Joining(id, name, apart = true)
            }
        }
        if (alike.isNotEmpty()) {
            Entries(book, R.string.sh_contacts_alike, alike.map { it.id to it.name }) { (id, name) ->
                asking = Joining(id, name, apart = false)
            }
        }
        if (others.isNotEmpty()) {
            Entries(book, R.string.sh_contacts_others, others.map { it.id to it.name }) { (id, name) ->
                asking = Joining(id, name, apart = false)
            }
        }
    }
    asking?.let { entry ->
        ConfirmJoin(contact, entry, { asking = null }) {
            asking = null
            vm.perform {
                associate(entry.id, contact.id.takeIf { !entry.apart })
                entry.id
            }
        }
    }
}

/** Two entries can carry the same name, so each says where it comes from. */
@Composable
private fun Entries(
    book: SharedBook,
    header: Int,
    entries: List<Pair<String, String>>,
    choose: (Pair<String, String>) -> Unit,
) {
    val individual = stringResource(R.string.sh_contacts_individual)
    CentsListSection(header = stringResource(header)) {
        entries.forEachIndexed { index, entry ->
            val (id, name) = entry
            val places =
                remember(book, id) {
                    book.ordered.filter { id in it.members }.joinToString { if (it.direct) individual else it.name }
                }
            key(id) {
                SharedRow(
                    title = name,
                    subtitle = places,
                    leading = { PersonBadge(name, id) },
                    showChevron = true,
                    showSeparator = index != entries.lastIndex,
                    onClick = { choose(entry) },
                )
            }
        }
    }
}

@Composable
private fun ConfirmJoin(
    contact: ContactEntry,
    entry: Joining,
    close: () -> Unit,
    confirm: () -> Unit,
) {
    val title = if (entry.apart) R.string.sh_contacts_apart_ask else R.string.sh_contacts_join_ask
    val note = if (entry.apart) R.string.sh_contacts_apart_note else R.string.sh_contacts_join_confirm
    CentsAlert(
        title = stringResource(title, entry.name, contact.name),
        message = stringResource(note),
        confirmLabel =
            stringResource(
                if (entry.apart) R.string.sh_contacts_apart_yes else R.string.sh_contacts_join_yes,
            ),
        onConfirm = confirm,
        onDismiss = close,
        dismissLabel = stringResource(R.string.action_cancel),
    )
}
