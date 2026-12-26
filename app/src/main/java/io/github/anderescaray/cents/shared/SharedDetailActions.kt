package io.github.anderescaray.cents.shared

import android.icu.text.ListFormatter
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.IconBadge
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.formatLocale
import io.github.anderescaray.cents.ui.util.medium

/** What can be done with a record besides changing it, kept apart from what it says. */
@Composable
internal fun RecordActions(
    space: Space,
    line: RecordLine,
    linked: Long?,
    deletable: Boolean,
    self: String,
    vm: SharedViewModel,
) {
    var deleting by rememberSaveable { mutableStateOf(false) }
    Column {
        if (linked != null) {
            Unlinking(linked, vm)
        } else if (line.record.type == RecordType.EXPENSE && line.byOwner) {
            Linking(space, line.record, vm)
        }
        if (deletable) {
            TextLink(stringResource(R.string.sh_delete), { deleting = true }, destructive = true)
        }
    }
    if (deleting) {
        CentsAlert(
            stringResource(
                if (line.record.settlement) R.string.sh_detail_delete_payment else R.string.sh_detail_delete_title,
            ),
            line.consequence(space, self, linked != null),
            stringResource(R.string.sh_delete),
            {
                deleting = false
                vm.erase(space, line.record.id)
            },
            { deleting = false },
            stringResource(R.string.action_cancel),
            destructive = true,
        )
    }
}

/** Whom deleting it changes something for, by name. */
@Composable
private fun RecordLine.consequence(
    space: Space,
    self: String,
    linked: Boolean,
): String {
    val what =
        if (record.settlement) {
            stringResource(R.string.sh_detail_delete_payment_note, displayEuros(record.cents), title())
        } else {
            val you = stringResource(R.string.sh_detail_you_lower)
            val names =
                (record.shares.keys + record.payer)
                    .sortedBy { it == self }
                    .map { if (it == self) you else space.members[it].orEmpty() }
            val note = if (space.linked) R.string.sh_detail_delete_note_all else R.string.sh_detail_delete_note
            stringResource(note, record.title, ListFormatter.getInstance(formatLocale()).format(names))
        }
    val yours = stringResource(R.string.sh_detail_delete_linked)
    return if (linked) "$what $yours" else what
}

/** Lets the owner's movement go. Both it and the expense stay as they are. */
@Composable
private fun Unlinking(
    movement: Long,
    vm: SharedViewModel,
) {
    var asking by rememberSaveable { mutableStateOf(false) }
    TextLink(stringResource(R.string.sh_detail_unlink), { asking = true })
    if (asking) {
        CentsAlert(
            stringResource(R.string.sh_detail_unlink),
            stringResource(R.string.sh_detail_unlink_note),
            stringResource(R.string.sh_unlink),
            {
                asking = false
                vm.submit { unlink(movement, erase = false) }
            },
            { asking = false },
            stringResource(R.string.action_cancel),
        )
    }
}

/** Offered only when the bank already told the app about something that could be this. */
@Composable
private fun Linking(
    space: Space,
    record: SharedExpense,
    vm: SharedViewModel,
) {
    val saving by vm.saving.collectAsStateWithLifecycle()
    var alike by remember { mutableStateOf(emptyList<Alike>()) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(record.cents, record.date) { alike = vm.alike(record.cents, paying = true, record.day) }
    if (alike.isEmpty()) return
    TextLink(stringResource(R.string.sh_detail_link), { choosing = true })
    if (choosing) {
        OnboardingSheet(stringResource(R.string.sh_detail_link), { choosing = false }) {
            Explanation(stringResource(R.string.sh_detail_link_note))
            Column {
                alike.forEachIndexed { index, movement ->
                    SharedRow(
                        movement.note.ifBlank { record.title },
                        subtitle = movement.date.medium(),
                        amount = displayEuros(record.cents),
                        leading = { IconBadge(R.drawable.ic_tab_transactions, CentsTheme.colors.accent) },
                        showSeparator = index != alike.lastIndex,
                    ) {
                        if (!saving) vm.submit({ choosing = false }) { attach(movement.id, space.id, record.id) }
                    }
                }
            }
        }
    }
}
