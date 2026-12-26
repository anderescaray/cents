package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.util.relativeLabel

/** What was already written by hand and could be this: one of them is picked, looked at and tied. */
@Composable
internal fun ExistingRecords(
    meeting: Meeting,
    vm: SharedViewModel,
    back: () -> Unit,
    done: () -> Unit,
) {
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val match = meeting.matches.find { it.key == chosen }
    if (match != null) {
        ExistingRecord(meeting, match, vm, { chosen = null }, done)
        return
    }
    MovementSheet(stringResource(R.string.sh_movement_existing_title), back) {
        MovementHeader(meeting)
        Note(stringResource(R.string.sh_movement_existing_which), Inset)
        Column {
            meeting.matches.forEachIndexed { index, match ->
                key(match.key) {
                    SharedRow(
                        title = match.name(),
                        subtitle = "${match.place()} · ${match.expense.day.relativeLabel()}",
                        leading = { PlaceBadge(match.space) },
                        showChevron = true,
                        showSeparator = index != meeting.matches.lastIndex,
                        onClick = { chosen = match.key },
                    )
                }
            }
        }
    }
}

@Composable
private fun Match.name(): String =
    expense.title.ifBlank {
        stringResource(if (expense.settlement) R.string.sh_paid else R.string.people_shared_expense_default)
    }

@Composable
private fun Match.place(): String = if (space.direct) stringResource(R.string.sh_editor_individual) else space.name

@Composable
private fun ExistingRecord(
    meeting: Meeting,
    match: Match,
    vm: SharedViewModel,
    back: () -> Unit,
    done: () -> Unit,
) {
    val saving by vm.saving.collectAsStateWithLifecycle()
    val expense = match.expense
    val self = meeting.book.selfId
    val others = (expense.shares.keys + expense.payer - self).mapNotNull(match.space.members::get)
    EditorSheet(
        title = stringResource(R.string.sh_movement_existing_title),
        changed = false,
        close = back,
        footer = {
            Note(stringResource(R.string.sh_movement_existing_result))
            CentsButton(
                stringResource(R.string.sh_movement_link),
                { vm.submit(done) { attach(meeting.movement.id, match.space.id, expense.id) } },
                enabled = !saving,
            )
        },
    ) {
        BankAmount(expense.cents, match.name())
        Column {
            RowLine()
            DetailRow(stringResource(R.string.sh_movement_place), match.place(), onClick = null)
            if (others.isNotEmpty()) {
                DetailRow(
                    stringResource(R.string.sh_movement_with),
                    joined(others),
                    onClick = null,
                )
            }
            if (!expense.settlement) {
                val share = displayEuros(expense.effectOn(self).share)
                DetailRow(stringResource(R.string.sh_movement_my_part), share, onClick = null)
            }
            DetailRow(stringResource(R.string.sh_movement_written_day), expense.day.relativeLabel(), onClick = null)
            DetailRow(
                stringResource(R.string.sh_movement_bank_day),
                meeting.movement.date.relativeLabel(),
                separator = false,
                onClick = null,
            )
        }
    }
}
