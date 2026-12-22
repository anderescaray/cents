package io.github.anderescaray.cents.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CategoryBadge
import io.github.anderescaray.cents.ui.components.CentsActionSheet
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.CentsSheetAction
import io.github.anderescaray.cents.ui.components.CentsTextField

@Composable
internal fun Members(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
) {
    var selected by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf("") }
    CentsListSection(header = stringResource(R.string.sh_members)) {
        space.members.entries.forEachIndexed { index, (id, name) ->
            val asks =
                space.claims.entries
                    .filter { it.value == id }
                    .mapNotNull { space.members[it.key] }
            CentsListRow(
                title = name,
                subtitle =
                    when {
                        asks.isNotEmpty() -> stringResource(R.string.sh_claimed_by, asks.joinToString())
                        id == book.selfId -> stringResource(R.string.sh_you)
                        space.local.peers.any { it.person == id && it.admin } -> stringResource(R.string.sh_admin)
                        space.linked && id !in space.connected -> stringResource(R.string.sh_no_phone)
                        else -> null
                    },
                leading = { CategoryBadge(name, colorOf(id)) },
                showChevron = true,
                showSeparator = index != space.members.size - 1,
                onClick = { selected = id },
            )
        }
    }
    if (!space.direct) {
        CentsTextField(adding, { adding = it }, stringResource(R.string.sh_member_name))
        Choices {
            if (adding.isNotBlank()) {
                CentsChip(stringResource(R.string.sh_add_member), {
                    val name = adding.trim()
                    vm.change(space) { it.copy(members = it.members + (newId() to name)) }
                    adding = ""
                }, selected = true)
            }
            book.people().filterKeys { it !in space.members && it !in space.merges }.forEach { (id, name) ->
                CentsChip(
                    name,
                    { vm.change(space) { it.copy(members = it.members + (id to name)) } },
                    colorArgb = colorOf(id),
                )
            }
        }
    }
    selected?.let { id -> MemberActions(space, id, book.selfId, vm) { selected = null } }
}

@Composable
private fun MemberActions(
    space: Space,
    person: String,
    self: String,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    var renaming by remember { mutableStateOf(false) }
    if (renaming) {
        RenameForm(space, person, vm, close)
        return
    }
    val chosen = Chosen(space, person, self, vm, close)
    CentsActionSheet(
        title = space.members[person].orEmpty(),
        message = if (chosen.managed) stringResource(R.string.sh_disconnect_note) else "",
        actions = chosen.actions { renaming = true },
        cancelLabel = stringResource(R.string.sh_close),
        onDismiss = close,
    )
}

@Composable
private fun RenameForm(
    space: Space,
    person: String,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    var name by remember { mutableStateOf(space.members[person].orEmpty()) }
    Form(stringResource(R.string.sh_rename), close) {
        CentsTextField(name, { name = it }, stringResource(R.string.sh_member_name))
        CentsButton(stringResource(R.string.sh_save), {
            vm.change(space) { it.copy(members = it.members + (person to name.trim())) }
            close()
        }, enabled = name.isNotBlank())
    }
}

/** Somebody in a space, and what can be done about them. Each action closes the sheet. */
private class Chosen(
    private val space: Space,
    private val person: String,
    private val self: String,
    private val vm: SharedViewModel,
    private val close: () -> Unit,
) {
    private val other = person != self

    /** Without a phone of their own yet: a name somebody typed. */
    private val typed = person !in space.connected

    /** Somebody else's phone, which an administrator may let in, promote or turn away. */
    val managed = space.admin && space.linked && other && !typed

    @Composable
    fun actions(rename: () -> Unit): List<CentsSheetAction> =
        buildList {
            if (!other || typed) add(CentsSheetAction(stringResource(R.string.sh_rename), rename))
            if (space.linked && other && typed) add(claiming())
            if (space.admin) addAll(identity())
            if (managed) addAll(access())
            if (other && space.isUnused(person)) add(removal())
        }

    private fun change(edit: (Space) -> Space): () -> Unit =
        {
            vm.change(space) { edit(it) }
            close()
        }

    private fun onPhones(action: suspend SharedStore.(String) -> Unit): () -> Unit =
        {
            val phones = space.local.peers.filter { it.person == person }
            vm.perform {
                phones.forEach { action(it.user) }
                space.id
            }
            close()
        }

    /** An entry somebody typed in for the owner before they had the app. */
    @Composable
    private fun claiming(): CentsSheetAction {
        val asked = space.claims[self] == person
        val label = if (asked) R.string.sh_unclaim else R.string.sh_claim
        return CentsSheetAction(stringResource(label), change { it.claim(self, person.takeIf { !asked }) })
    }

    @Composable
    private fun identity(): List<CentsSheetAction> {
        val claims =
            space.claims.filterValues { it == person }.keys.map { who ->
                CentsSheetAction(
                    stringResource(R.string.sh_confirm_claim, space.members[who].orEmpty()),
                    change { it.confirm(person, who) },
                )
            }
        if (person !in space.merges.values) return claims
        val separate = change { it.copy(merges = it.merges.filterValues { who -> who != person }) }
        return claims + CentsSheetAction(stringResource(R.string.sh_separate), separate)
    }

    @Composable
    private fun access(): List<CentsSheetAction> {
        val admin = space.local.peers.any { it.person == person && it.admin }
        return listOf(
            CentsSheetAction(
                stringResource(if (admin) R.string.sh_unmake_admin else R.string.sh_make_admin),
                onPhones { setAdmin(space.id, it, !admin) },
            ),
            CentsSheetAction(
                stringResource(R.string.sh_disconnect),
                onPhones { disconnect(space.id, it) },
                destructive = true,
            ),
        )
    }

    @Composable
    private fun removal() =
        CentsSheetAction(
            stringResource(R.string.sh_remove_member),
            change { it.copy(members = it.members - person, claims = it.claims.filterValues { id -> id != person }) },
            destructive = true,
        )
}

/** Says that [self] is the entry [person], or takes it back. An administrator needs nobody's word. */
internal fun Space.claim(
    self: String,
    person: String?,
): Space =
    when {
        person == null -> copy(claims = claims - self)
        admin -> confirm(person, self)
        else -> copy(claims = claims + (self to person))
    }

/** From here on, everything under [entry] counts as [who]'s. Undone by taking the merge out. */
internal fun Space.confirm(
    entry: String,
    who: String,
): Space {
    require(admin && entry !in connected && entry != who && merges[who] == null)
    return copy(merges = merges + (entry to who), claims = claims.filter { it.key != who && it.value != entry })
}
