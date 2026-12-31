package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CategoryBadge
import io.github.anderescaray.cents.ui.components.CentsActionSheet
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsSheetAction
import io.github.anderescaray.cents.ui.components.IconBadge
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.theme.CentsTheme

/** Who is in the space, what each of them can do, and the two ways to bring in one more. */
@Composable
internal fun MembersSheet(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var inviting by rememberSaveable { mutableStateOf(false) }
    val people = remember(space, book.selfId) { space.listed(book.selfId) }
    OnboardingSheet(stringResource(R.string.sh_members), close) {
        Column {
            people.forEachIndexed { index, (id, name) ->
                val chosen = Chosen(space, id, book.selfId, vm) {}
                CentsListRow(
                    title = name,
                    subtitle = space.status(id, book.selfId),
                    leading = { CategoryBadge(name, colorOf(id), Modifier.clearAndSetSemantics {}) },
                    showChevron = chosen.any,
                    showSeparator = index != people.lastIndex,
                    onClick = { selected = id }.takeIf { chosen.any },
                )
            }
        }
        if (!space.direct) {
            AddByName(space, vm)
            when {
                space.local.lost && vm.configured -> {
                    Explanation(stringResource(R.string.sh_sync_lost))
                }

                vm.configured -> {
                    InviteRow({ IconBadge(R.drawable.ic_plus, CentsTheme.colors.accent) }) { inviting = true }
                }
            }
        }
    }
    selected?.takeIf { it in space.present }?.let { id ->
        MemberActions(space, id, book.selfId, vm) { selected = null }
    }
    if (inviting) InviteSheet(space, vm) { inviting = false }
}

@Composable
internal fun InviteRow(
    leading: @Composable () -> Unit,
    onClick: () -> Unit,
) = OpenRow(
    stringResource(R.string.sh_createflow_invite_row),
    stringResource(R.string.sh_createflow_invite_row_note),
    leading = leading,
    last = true,
    onClick = onClick,
)

/** What somebody is here. Nothing is said in a space nobody has a phone in: they are all names. */
@Composable
private fun Space.status(
    id: String,
    self: String,
): String? {
    val asks = claims.entries.filter { it.value == id }.mapNotNull { members[it.key] }
    val leads = if (id == self) linked && admin else local.peers.any { it.person == id && it.admin }
    return when {
        asks.isNotEmpty() -> stringResource(R.string.sh_claimed_by, asks.joinToString())
        id == self -> stringResource(if (leads) R.string.sh_createflow_you_admin else R.string.sh_you)
        leads -> stringResource(R.string.sh_admin)
        !linked -> null
        id in connected -> stringResource(R.string.sh_createflow_connected)
        else -> stringResource(R.string.sh_no_phone)
    }
}

@Composable
private fun MemberActions(
    space: Space,
    person: String,
    self: String,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    var renaming by rememberSaveable { mutableStateOf(false) }
    if (renaming) {
        RenameForm(space, person, vm, close = close)
        return
    }
    var removing by rememberSaveable { mutableStateOf(false) }
    if (removing) {
        ConfirmRemoval(space, person, vm, close)
        return
    }
    val chosen = Chosen(space, person, self, vm, close)
    CentsActionSheet(
        title = space.members[person].orEmpty(),
        message = if (chosen.managed) stringResource(R.string.sh_disconnect_note) else "",
        actions = chosen.actions({ renaming = true }) { removing = true },
        cancelLabel = stringResource(R.string.sh_close),
        onDismiss = close,
    )
}

/** What goes with them and what does not, before they are out. */
@Composable
private fun ConfirmRemoval(
    space: Space,
    person: String,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val note =
        listOfNotNull(
            stringResource(R.string.sh_remove_access).takeIf { person in space.connected },
            stringResource(if (space.keepsHistoryOf(person)) R.string.sh_remove_kept else R.string.sh_remove_unused),
        ).joinToString(" ")
    CentsAlert(
        title = stringResource(R.string.sh_remove_ask, space.members[person].orEmpty()),
        message = note,
        confirmLabel = stringResource(R.string.sh_remove_person),
        onConfirm = {
            val started =
                vm.perform {
                    expel(space.id, person)
                    space.id
                }
            if (started) close()
        },
        confirmEnabled = !busy,
        onDismiss = close,
        dismissLabel = stringResource(R.string.action_cancel),
        destructive = true,
    )
}

@Composable
internal fun RenameForm(
    space: Space,
    person: String,
    vm: SharedViewModel,
    note: String? = null,
    close: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(space.members[person].orEmpty()) }
    val busy by vm.busy.collectAsStateWithLifecycle()
    val taken = remember(space, name) { space.namesake(name, except = person) != null }
    OnboardingSheet(stringResource(R.string.sh_rename), close, stringResource(R.string.action_cancel)) {
        if (note != null) Explanation(note)
        LabelledField(stringResource(R.string.sh_member_name), name, { name = it }, Modifier.screenMargin())
        if (taken) FieldProblem(stringResource(R.string.sh_same_tell_apart))
        CentsButton(stringResource(R.string.sh_save), {
            vm.perform({ close() }) {
                update(space.id) { it.copy(members = it.members + (person to name.trim())) }
                space.id
            }
        }, Modifier.screenMargin(), enabled = name.isNotBlank() && !taken && !busy)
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

    /** False for somebody with a phone of their own, to anybody who is not an administrator. */
    val any =
        !other || typed || managed || (space.admin && (person in space.claims.values || person in space.merges.values))

    @Composable
    fun actions(
        rename: () -> Unit,
        remove: () -> Unit,
    ): List<CentsSheetAction> =
        buildList {
            if (!other || typed) add(CentsSheetAction(stringResource(R.string.sh_rename), rename))
            if (space.linked && other && typed) add(claiming())
            if (space.admin) addAll(identity())
            if (managed) addAll(access())
            // Anybody can take back a name nothing depends on. The rest is the administrator's to decide.
            if (other && (space.admin || space.isUnused(person))) {
                add(CentsSheetAction(stringResource(R.string.sh_remove_person), remove, destructive = true))
            }
        }

    private fun change(edit: (Space) -> Space): () -> Unit =
        {
            vm.change(space) { edit(it) }
            close()
        }

    private fun onPhones(action: suspend SharedStore.(String) -> Unit): () -> Unit =
        {
            val phones = space.local.peers.filter { it.person == person }
            val started =
                vm.perform {
                    phones.forEach { action(it.user) }
                    space.id
                }
            if (started) close()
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
            space.claims.filterValues { it == person && other }.keys.map { who ->
                CentsSheetAction(
                    stringResource(R.string.sh_confirm_claim, space.members[who].orEmpty()),
                    {
                        val started =
                            vm.perform {
                                same(space.id, person, who)
                                space.id
                            }
                        if (started) close()
                    },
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
    // Somebody with a phone is themselves, whatever they were once merged into.
    require(admin && entry !in connected && entry != who && (who in connected || merges[who] == null))
    return copy(merges = merges - who + (entry to who), claims = claims.filter { it.key != who && it.value != entry })
}
