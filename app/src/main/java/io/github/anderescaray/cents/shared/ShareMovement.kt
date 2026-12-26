package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Transaction
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.theme.CentsDimens

/**
 * What a movement of the owner's is to people or to one of their spaces. The movement stays the
 * bank's: only what is chosen here reaches a space, never its account, its category or its note.
 */
@Composable
internal fun ShareMovement(
    movement: Transaction,
    open: Boolean = false,
) {
    val vm: SharedViewModel = hiltViewModel()
    ShareMovementContent(movement = movement, vm = vm, open = open)
}

@Composable
internal fun ShareMovementContent(
    movement: Transaction,
    vm: SharedViewModel,
    open: Boolean = false,
) {
    val data by vm.book.collectAsStateWithLifecycle()
    val links by vm.links.collectAsStateWithLifecycle()
    val book = data ?: return
    SharedProblem(vm)
    if (book.spaces.isNotEmpty() && movement.canBeShared) {
        MovementSharing(remember(book, movement, links) { Meeting(book, movement, links) }, vm, open)
    }
}

private val Transaction.canBeShared: Boolean
    get() = amount.currency == "EUR" && (kind == TransactionKind.EXPENSE || kind == TransactionKind.INCOME)

@Composable
private fun MovementSharing(
    meeting: Meeting,
    vm: SharedViewModel,
    open: Boolean,
) {
    val record = meeting.record
    val linked = meeting.linked
    // The step it is at, as text, so that a turned phone comes back to it.
    var step by rememberSaveable(stateSaver = MovementStep.Saver) {
        mutableStateOf(if (open) MovementStep.Menu else MovementStep.Closed)
    }
    val label = meeting.label()
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingS)) {
        Choices {
            // Lines up with the chips above, which stand on the screen's margin.
            CentsChip(
                label,
                { step = if (linked == null) MovementStep.Menu else MovementStep.Linked },
                Modifier.padding(start = CentsDimens.screenMargin),
                selected = linked != null,
                iconRes = R.drawable.ic_shared_people,
            )
        }
        if (record == null) Suggestions(meeting, vm)
    }
    if (record == null) {
        // A sheet that closes itself after writing must not leave another one waiting behind it.
        MovementSteps(meeting, step, vm) {
            step = if (meeting.movement.id in vm.links.value.values) MovementStep.Closed else it
        }
    } else if (linked != null) {
        // Whatever was being chosen has just been written. What it is now opens only when asked.
        LaunchedEffect(record) {
            val asked = step == MovementStep.Menu || step == MovementStep.Linked
            step = if (asked) MovementStep.Linked else MovementStep.Closed
        }
        if (step == MovementStep.Linked) {
            LinkedMovement(meeting, linked, record, label, vm) { step = MovementStep.Closed }
        }
    }
}

@Composable
private fun Meeting.label(): String =
    when {
        linked != null && record != null -> linkedMovementLabel(linked, record, book, movement)
        paying -> stringResource(R.string.sh_split)
        else -> stringResource(R.string.people_received_chip)
    }

/** Everything written in the space that a movement could be tied to. */
internal val Space.recordNames: Set<String> get() = expenses.keys + household.entries.map { it.id }

@Composable
private fun MovementSteps(
    meeting: Meeting,
    step: MovementStep,
    vm: SharedViewModel,
    go: (MovementStep) -> Unit,
) {
    val back = { go(MovementStep.Menu) }
    val done = { go(MovementStep.Closed) }
    when (step) {
        MovementStep.Closed, MovementStep.Linked -> {
            Unit
        }

        MovementStep.Menu -> {
            MovementMenu(meeting, go, done)
        }

        MovementStep.Where -> {
            SplitWhere(meeting, go, back)
        }

        is MovementStep.Split -> {
            SplitMovement(meeting, step.space, vm, go, back, done)
        }

        MovementStep.People -> {
            MoneyPeople(meeting, vm, go, back)
        }

        is MovementStep.Person -> {
            MoneyWith(meeting, step.contact, vm, go) { go(MovementStep.People) }
        }

        is MovementStep.Loan -> {
            NewObligation(meeting, step.contact, vm, { go(MovementStep.Person(step.contact)) }, done)
        }

        is MovementStep.Pay -> {
            PayDue(meeting, step, vm) { go(MovementStep.Person(step.contact)) }
        }

        MovementStep.Existing -> {
            ExistingRecords(meeting, vm, back, done)
        }

        is MovementStep.Joint -> {
            JointMovement(meeting, step, vm, back, done)
        }
    }
}
