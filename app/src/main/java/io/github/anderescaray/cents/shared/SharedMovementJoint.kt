package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsTextField

/** Which joint account it was for, and for an advance, what was bought. */
@Composable
internal fun JointMovement(
    meeting: Meeting,
    step: MovementStep.Joint,
    vm: SharedViewModel,
    back: () -> Unit,
    done: () -> Unit,
) {
    val space = meeting.book.spaces[step.space] ?: return
    val accounts = space.household.accounts
    val saving by vm.saving.collectAsStateWithLifecycle()
    var account by rememberSaveable { mutableStateOf(accounts.first().id) }
    var category by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    val advance = step.kind == HouseKind.ADVANCE
    EditorSheet(
        title = space.name,
        changed = name.isNotBlank() || category.isNotBlank(),
        close = back,
        footer = {
            if (advance && category.isBlank()) Note(stringResource(R.string.sh_movement_needs_category))
            CentsButton(stringResource(R.string.sh_movement_link), {
                val entry = meeting.entry(step.kind, account, name.trim(), category.trim())
                vm.submit(done) { write(space.id, meeting.movement.id, entry) }
            }, enabled = !saving && (!advance || category.isNotBlank()))
        },
    ) {
        BankAmount(meeting.cents, stringResource(step.kind.label()))
        WideChoices {
            accounts.forEach {
                CentsChip(it.name, { account = it.id }, selected = account == it.id, emoji = it.emoji.ifBlank { null })
            }
        }
        if (advance) {
            Column {
                CentsTextField(name, { name = it }, stringResource(R.string.sh_title))
                RowLine(Inset)
                CategoryRow(space, category) { category = it }
            }
        }
    }
}

private fun Meeting.entry(
    kind: HouseKind,
    account: String,
    name: String,
    category: String,
) = HouseEntry(
    kind = kind,
    accountId = account,
    cents = cents,
    date = movement.date.toString(),
    name = name,
    memberId = book.selfId,
    category = category,
    by = book.selfId,
)

private suspend fun SharedLedger.write(
    spaceId: String,
    movementId: Long,
    entry: HouseEntry,
) {
    when (entry.kind) {
        HouseKind.ADVANCE -> advance(movementId, spaceId, entry)
        HouseKind.DEPOSIT -> contribute(spaceId, entry, Booking.Existing(movementId))
        else -> repayHousehold(spaceId, entry, Booking.Existing(movementId))
    }
}
