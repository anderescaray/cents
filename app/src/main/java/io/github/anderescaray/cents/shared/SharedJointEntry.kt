package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.util.AmountEntry
import kotlinx.serialization.Serializable
import java.time.LocalDate

/** What is typed about a movement of the joint account. Saved with the screen, so a turn loses nothing. */
@Serializable
private data class JointDraft(
    /** Decided when the form opens, so that saving twice is saving once. */
    val id: String,
    val account: String,
    val date: String,
    val raw: String = AmountEntry.EMPTY,
    val name: String = "",
    val category: String = "",
    /** Where a contribution comes from in the owner's own books: a movement already there, or a new one. */
    val movementId: Long? = null,
    val accountId: Long? = null,
) {
    val booking: Booking
        get() =
            when {
                movementId != null -> Booking.Existing(movementId)
                accountId != null -> Booking.Record(accountId)
                else -> Booking.None
            }

    fun booked(booking: Booking) =
        copy(
            movementId = (booking as? Booking.Existing)?.transactionId,
            accountId = (booking as? Booking.Record)?.accountId,
        )

    val cents: Long get() = AmountEntry.toMinorUnits(raw)

    fun missing(): Int? =
        when {
            cents <= 0L -> R.string.sh_editor_no_total
            else -> null
        }

    fun entry(
        kind: HouseKind,
        self: String,
    ) = HouseEntry(
        kind = kind,
        accountId = account,
        cents = cents,
        date = date,
        name = name.trim(),
        memberId = if (kind == HouseKind.DEPOSIT) self else "",
        category = category,
        id = id,
        by = self,
    )

    companion object {
        val Saver = Saver<JointDraft, String>({ bookJson.encodeToString(it) }, { bookJson.decodeFromString(it) })
    }
}

/**
 * The two things the add button writes on a joint account: what was spent from it, and what the
 * owner puts in. Everything else an account can do is on its own page.
 */
@Composable
internal fun JointEntry(
    space: Space,
    self: String,
    kind: HouseKind,
    vm: SharedViewModel,
    /** What was already typed somewhere else. */
    start: JointStart? = null,
    account: String? = null,
    /** Once it is written, when that is not just closing. */
    done: (() -> Unit)? = null,
    close: () -> Unit,
) {
    val opening =
        remember {
            JointDraft(
                newId(),
                start?.account ?: account ?: space.household.accounts
                    .first()
                    .id,
                (start?.date ?: LocalDate.now()).toString(),
                raw = start?.raw ?: AmountEntry.EMPTY,
                name = start?.name.orEmpty(),
            )
        }
    val first by rememberSaveable(stateSaver = JointDraft.Saver) { mutableStateOf(opening) }
    var draft by rememberSaveable(stateSaver = JointDraft.Saver) { mutableStateOf(opening) }
    val saving by vm.saving.collectAsStateWithLifecycle()
    val missing = draft.missing()
    val title =
        stringResource(
            if (kind ==
                HouseKind.EXPENSE
            ) {
                R.string.sh_core_joint_expense
            } else {
                R.string.sh_as_deposit
            },
        )
    val note = "$title · ${space.name}"
    EditorSheet(
        title = title,
        changed = draft != first,
        close = close,
        footer = {
            missing?.let { Note(stringResource(it)) }
            CentsButton(stringResource(R.string.sh_save), {
                val entry = draft.entry(kind, self)
                val named = (draft.booking as? Booking.Record)?.copy(note = note) ?: draft.booking
                vm.submit(done ?: close) {
                    if (kind == HouseKind.EXPENSE) {
                        spendJointly(space.id, entry)
                    } else {
                        contribute(space.id, entry, named)
                    }
                }
            }, enabled = !saving && missing == null)
        },
    ) {
        BigAmountField(draft.raw, { draft = draft.copy(raw = it) }, focus = true)
        JointAccounts(space, draft) { draft = it }
        JointDetails(space, draft, kind) { draft = it }
        if (kind == HouseKind.DEPOSIT) {
            Column(Inset) {
                BookingPicker(vm, draft.cents, paying = true, LocalDate.parse(draft.date), draft.booking) { picked, _ ->
                    draft = draft.booked(picked)
                }
            }
        }
    }
}

@Composable
private fun JointAccounts(
    space: Space,
    draft: JointDraft,
    edit: (JointDraft) -> Unit,
) {
    val accounts = space.household.accounts
    if (accounts.size < 2) return
    WideChoices {
        accounts.forEach {
            CentsChip(
                it.name,
                { edit(draft.copy(account = it.id)) },
                selected = draft.account == it.id,
                emoji = it.emoji.ifBlank { null },
            )
        }
    }
}

@Composable
private fun JointDetails(
    space: Space,
    draft: JointDraft,
    kind: HouseKind,
    edit: (JointDraft) -> Unit,
) = Column {
    if (kind == HouseKind.EXPENSE) {
        CentsTextField(draft.name, {
            edit(draft.copy(name = it))
        }, stringResource(R.string.sh_editor_concept_optional), Modifier.testTag(EXPENSE_TITLE_TAG))
        RowLine(Inset)
        CategoryRow(space, draft.category) { edit(draft.copy(category = it)) }
    }
    DateRow(LocalDate.parse(draft.date)) { edit(draft.copy(date = it.toString())) }
}
