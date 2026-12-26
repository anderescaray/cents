package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.LocalSharingNavigation
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsSegmentedControl
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme

internal const val CONFIRM_ENDING_TAG = "sharedConfirmEnding"

/** Three ways to be done with a space, which have nothing in common but the wish. */
internal enum class Ending { ARCHIVE, LEAVE, DELETE }

internal fun Ending.title(space: Space): Int =
    when (this) {
        Ending.ARCHIVE -> R.string.sh_createflow_archive
        Ending.LEAVE -> R.string.sh_createflow_leave
        Ending.DELETE -> if (space.linked) R.string.sh_createflow_delete else R.string.sh_createflow_delete_local
    }

private fun Ending.consequence(space: Space): Int =
    when (this) {
        Ending.ARCHIVE -> {
            R.string.sh_createflow_archive_long
        }

        Ending.LEAVE -> {
            R.string.sh_createflow_leave_long
        }

        Ending.DELETE -> {
            if (space.linked) R.string.sh_createflow_delete_long else R.string.sh_createflow_delete_local_long
        }
    }

/** What it means, what is still owed, and the ways to keep what matters, before anything is done. */
@Composable
internal fun EndingSheet(
    space: Space,
    book: SharedBook,
    how: Ending,
    vm: SharedViewModel,
    close: () -> Unit,
    back: () -> Unit,
) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val export = rememberSpaceExport(space, vm)
    val title = stringResource(how.title(space))
    val deleteGroup = stringResource(R.string.sh_createflow_group_delete)
    val archiveGroup = stringResource(R.string.sh_createflow_group_archive)
    // Null until it is known, and nothing is confirmed before it is.
    val hasGroup by produceState<Boolean?>(null, space.id) { value = vm.hasGroup(space.id) }
    var keepGroup by rememberSaveable { mutableStateOf(false) }
    OnboardingSheet(
        stringResource(R.string.sh_createflow_end),
        close,
        closeLabel = stringResource(R.string.action_cancel),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingS)) {
            Heading("$title · ${space.name}", Modifier.screenMargin())
            Explanation(stringResource(how.consequence(space)))
        }
        PendingPayments(space, book, how)
        if (how != Ending.ARCHIVE && hasGroup == true) {
            SheetSection(stringResource(R.string.sh_createflow_group)) {
                CentsSegmentedControl(
                    listOf(false, true),
                    keepGroup,
                    { keepGroup = it },
                    { if (it) archiveGroup else deleteGroup },
                    Modifier.screenMargin().padding(top = CentsDimens.spacingXs),
                )
                Note(
                    stringResource(R.string.sh_createflow_group_note),
                    Modifier.screenMargin().padding(top = CentsDimens.spacingXs),
                )
            }
        }
        Column {
            val again = !space.direct && space.members.size > 1
            OpenRow(stringResource(R.string.sh_export), last = !again, onClick = export)
            if (again) AgainRow(space, book, vm)
        }
        CentsButton(
            title,
            { vm.end(space, how, keepGroup, back) },
            Modifier.screenMargin().testTag(CONFIRM_ENDING_TAG),
            enabled = !busy && hasGroup != null,
            destructive = how != Ending.ARCHIVE,
        )
    }
}

/** Leaves the space's screen only once it is done: a refusal has to be read over the sheet. */
private fun SharedViewModel.end(
    space: Space,
    how: Ending,
    keepGroup: Boolean,
    back: () -> Unit,
) = perform({ back() }) {
    if (how == Ending.ARCHIVE) {
        update(space.id) { it.local { copy(archived = true) } }
    } else {
        remove(space, destroy = how == Ending.DELETE, keepGroup = keepGroup)?.let(::forgetGroup)
        family.forget(space.id)
    }
    space.id
}

@Composable
private fun PendingPayments(
    space: Space,
    book: SharedBook,
    how: Ending,
) {
    val mine = remember(book, space.id) { book.totals.dues.filter { it.spaceId == space.id } }
    val others = remember(space) { space.payments().filter { book.selfId != it.from && book.selfId != it.to } }
    if (mine.isEmpty() && others.isEmpty()) {
        Text(
            stringResource(R.string.sh_createflow_pending_none),
            Modifier.screenMargin(),
            style = CentsTheme.typography.headline,
            color = CentsTheme.colors.label,
        )
        return
    }
    SheetSection(stringResource(R.string.sh_createflow_pending)) {
        val colors = CentsTheme.colors
        mine.forEach { due ->
            val who = space.members[due.other].orEmpty()
            val words = if (due.incoming) R.string.sh_createflow_owes_you else R.string.sh_createflow_you_owe
            PendingLine(
                stringResource(words, who, displayEuros(due.cents)),
                if (due.incoming) colors.positiveText else colors.destructiveText,
            )
        }
        others.forEach { payment ->
            val from = space.members[payment.from].orEmpty()
            val to = space.members[payment.to].orEmpty()
            PendingLine(
                stringResource(R.string.sh_createflow_owes, from, to, displayEuros(payment.cents)),
                colors.label,
            )
        }
        Note(
            stringResource(
                if (how == Ending.ARCHIVE) {
                    R.string.sh_createflow_pending_kept
                } else {
                    R.string.sh_createflow_pending_gone
                },
            ),
            Modifier.screenMargin().padding(top = CentsDimens.spacingXs),
        )
    }
}

@Composable
private fun PendingLine(
    text: String,
    color: Color,
) = Text(
    text,
    Modifier.screenMargin().padding(vertical = CentsDimens.spacingXs),
    style = CentsTheme.typography.headline,
    color = color,
)

/** The same people in a space of its own, which opens as soon as it is made. */
@Composable
internal fun AgainRow(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
    last: Boolean = true,
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    val nav = LocalSharingNavigation.current
    OpenRow(
        stringResource(R.string.sh_createflow_again),
        stringResource(R.string.sh_createflow_again_note),
        last = last,
    ) { creating = true }
    if (creating) {
        CreateForm(vm, book, "", { creating = false }, {
            creating = false
            nav.openSpace(it)
        }, like = space)
    }
}
