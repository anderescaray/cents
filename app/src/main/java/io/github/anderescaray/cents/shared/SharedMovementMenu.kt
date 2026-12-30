package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.ui.components.IconBadge
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.relativeLabel

/** A sheet of rows about a movement, with nothing to confirm in it. */
@Composable
internal fun MovementSheet(
    title: String,
    close: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    SharedSheet(title, close) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(vertical = CentsDimens.spacingM),
            verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingL),
            content = content,
        )
    }
}

/** The movement as the bank has it, over whatever is being said about it. */
@Composable
internal fun MovementHeader(meeting: Meeting) {
    val day = meeting.movement.date.relativeLabel()
    BankAmount(meeting.cents, listOf(meeting.note, day).filter { it.isNotEmpty() }.joinToString(" · "))
}

/** What it can be. Every row opens what it says, and none of them writes. */
@Composable
internal fun MovementMenu(
    meeting: Meeting,
    go: (MovementStep) -> Unit,
    close: () -> Unit,
) {
    val joint = remember(meeting) { meeting.joint() }
    // Only there when something written by hand could be this one.
    val existing = meeting.matches.isNotEmpty()
    MovementSheet(stringResource(R.string.sh_movement_title), close) {
        MovementHeader(meeting)
        Column {
            if (meeting.paying) {
                Way(R.drawable.ic_shared_split, R.string.sh_movement_split) {
                    // Outside a space is always possible, so any space at all makes it a choice.
                    go(if (meeting.spaces.isEmpty()) MovementStep.Split(null) else MovementStep.Where)
                }
                Way(R.drawable.ic_shared_pay, R.string.sh_movement_gave, separator = existing) {
                    go(MovementStep.People)
                }
            } else {
                Way(R.drawable.ic_shared_collect, R.string.sh_movement_received, separator = existing) {
                    go(MovementStep.People)
                }
            }
            if (existing) {
                Way(R.drawable.ic_shared_link, R.string.sh_movement_existing, separator = false) {
                    go(MovementStep.Existing)
                }
            }
        }
        joint.groupBy { it.space }.forEach { (space, options) ->
            Column {
                PartTitle(space.name, Inset)
                options.forEachIndexed { index, option ->
                    SharedRow(
                        title = stringResource(option.kind.label()),
                        subtitle =
                            when {
                                option.kind == HouseKind.ADVANCE -> {
                                    stringResource(R.string.sh_movement_advance_note)
                                }

                                else -> {
                                    option.owed?.let {
                                        stringResource(
                                            R.string.sh_movement_pending,
                                            displayEuros(it),
                                        )
                                    }
                                }
                            },
                        showChevron = true,
                        showSeparator = index != options.lastIndex,
                        onClick = { go(MovementStep.Joint(space.id, option.kind)) },
                    )
                }
            }
        }
    }
}

internal fun HouseKind.label(): Int =
    when (this) {
        HouseKind.ADVANCE -> R.string.sh_as_advance
        HouseKind.DEPOSIT -> R.string.sh_as_deposit
        HouseKind.REPAY -> R.string.sh_as_repay
        else -> R.string.sh_as_refund
    }

@Composable
internal fun Way(
    icon: Int,
    title: Int,
    separator: Boolean = true,
    onClick: () -> Unit,
) = SharedRow(
    title = stringResource(title),
    leading = { IconBadge(icon, CentsTheme.colors.accent) },
    showChevron = true,
    showSeparator = separator,
    onClick = onClick,
)

/** Where a purchase is split: a space, whose people will read it, or with people outside any. */
@Composable
internal fun SplitWhere(
    meeting: Meeting,
    go: (MovementStep) -> Unit,
    back: () -> Unit,
) {
    MovementSheet(stringResource(R.string.sh_movement_where), back) {
        Column {
            meeting.spaces.forEach { space ->
                SharedRow(
                    title = space.name,
                    subtitle =
                        space.present
                            .filterKeys { it != meeting.book.selfId }
                            .values
                            .joinToString()
                            .ifEmpty { null },
                    leading = { SpaceBadge(space) },
                    showChevron = true,
                    onClick = { go(MovementStep.Split(space.id)) },
                )
            }
            SharedRow(
                title = stringResource(R.string.sh_editor_individual),
                leading = { IconBadge(R.drawable.ic_shared_person, CentsTheme.colors.accent) },
                showChevron = true,
                showSeparator = false,
                onClick = { go(MovementStep.Split(null)) },
            )
        }
    }
}

/** The editor over the bank's movement: what is chosen in it is all that a space is told. */
@Composable
internal fun SplitMovement(
    meeting: Meeting,
    spaceId: String?,
    vm: SharedViewModel,
    go: (MovementStep) -> Unit,
    back: () -> Unit,
    done: () -> Unit,
) {
    val movement = meeting.movement
    val space =
        if (spaceId ==
            null
        ) {
            remember(meeting) { meeting.individual() }
        } else {
            meeting.book.spaces[spaceId] ?: return
        }
    val you = stringResource(R.string.sh_you)
    ExpenseForm(
        space = space,
        self = meeting.book.selfId,
        vm = vm,
        close = back,
        movement = movement,
        elsewhere = if (meeting.spaces.isEmpty()) null else ({ go(MovementStep.Where) }),
    ) { draft ->
        if (spaceId != null) {
            vm.save(space, draft.copy(booking = Booking.Existing(movement.id)), done)
        } else {
            val shares = draft.expense.shares
            val people = space.members.filterKeys { it in shares && it != meeting.book.selfId }
            vm.submit(done) {
                shareWithPeople(
                    DirectMovement(movement.id, meeting.cents, draft.expense.title, movement.date),
                    people,
                    shares,
                    you,
                )
            }
        }
    }
}
