package io.github.anderescaray.cents.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsActionSheet
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsSheetAction

private enum class LinkedView { ACTIONS, RECORD, REMOVING }

/** What a movement is tied to, and the ways out of it. None of them touches the movement. */
@Composable
internal fun LinkedMovement(
    meeting: Meeting,
    space: Space,
    record: String,
    label: String,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    var view by rememberSaveable { mutableStateOf(LinkedView.ACTIONS) }
    val expense = space.expenses[record]
    when (view) {
        LinkedView.ACTIONS -> {
            LinkedActions(
                meeting = meeting,
                space = space,
                cents =
                    expense?.cents ?: space.household.entries
                        .find { it.id == record }
                        ?.cents ?: 0L,
                label = label,
                vm = vm,
                see = if (expense == null) null else ({ view = LinkedView.RECORD }),
                remove = { view = LinkedView.REMOVING },
                close = close,
            )
        }

        LinkedView.RECORD -> {
            if (expense != null) RecordDetailSheet(space, expense, meeting.book, vm, close)
        }

        LinkedView.REMOVING -> {
            Removing(space, record, vm, close)
        }
    }
}

@Composable
private fun LinkedActions(
    meeting: Meeting,
    space: Space,
    cents: Long,
    label: String,
    vm: SharedViewModel,
    see: (() -> Unit)?,
    remove: () -> Unit,
    close: () -> Unit,
) {
    val saving by vm.saving.collectAsStateWithLifecycle()
    val open = see?.let { CentsSheetAction(stringResource(R.string.sh_movement_see), it) }
    val unlink =
        CentsSheetAction(
            label = stringResource(R.string.sh_movement_unlink),
            onClick = { vm.submit(close) { unlink(meeting.movement.id, erase = false) } },
            enabled = !saving,
            reason = stringResource(R.string.sh_movement_unlink_note),
        )
    val erase =
        CentsSheetAction(
            stringResource(if (space.direct) R.string.people_remove_direct else R.string.sh_unshare),
            remove,
            destructive = true,
        )
    CentsActionSheet(
        title = label,
        message =
            if (cents == meeting.cents) {
                stringResource(R.string.sh_unshare_note)
            } else {
                stringResource(R.string.sh_movement_differs, displayEuros(cents), displayEuros(meeting.cents))
            },
        actions = listOfNotNull(open, unlink, erase),
        cancelLabel = stringResource(R.string.sh_close),
        onDismiss = close,
    )
}

@Composable
private fun Removing(
    space: Space,
    record: String,
    vm: SharedViewModel,
    close: () -> Unit,
) = CentsAlert(
    title = stringResource(if (space.direct) R.string.people_remove_direct else R.string.sh_unshare),
    message =
        if (space.direct) {
            stringResource(R.string.sh_movement_remove_direct_note)
        } else {
            stringResource(R.string.sh_movement_remove_note, space.name)
        },
    confirmLabel = stringResource(R.string.sh_remove_member),
    onConfirm = {
        close()
        vm.erase(space, record)
    },
    onDismiss = close,
    dismissLabel = stringResource(R.string.action_cancel),
    destructive = true,
)
