package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Transaction
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsCard
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.util.AmountEntry
import java.time.LocalDate

internal const val DIRECT_DEBT_AMOUNT_TAG = "directDebtAmount"
internal const val DIRECT_DEBT_CONCEPT_TAG = "directDebtConcept"

/**
 * A debt with one person, outside any space and any bank movement. [change] goes back to choosing
 * who it is with, when that was asked first.
 */
@Composable
internal fun DirectDebtSheet(
    personId: String,
    personName: String,
    vm: SharedViewModel,
    change: (() -> Unit)? = null,
    close: () -> Unit,
) {
    var owesMe by rememberSaveable { mutableStateOf(true) }
    var amount by rememberSaveable { mutableStateOf("") }
    var concept by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    val saving by vm.saving.collectAsStateWithLifecycle()
    val cents = AmountEntry.toMinorUnits(amount)
    val you = stringResource(R.string.sh_you)
    val unnamed = stringResource(R.string.sh_contacts_debt)

    PanelSheet(
        stringResource(R.string.people_add_debt),
        close,
        dirty = amount.isNotEmpty() || concept.isNotBlank(),
    ) {
        CentsListSection {
            SharedRow(
                title = personName,
                subtitle = change?.let { stringResource(R.string.sh_contacts_change) },
                leading = { PersonBadge(personName, personId) },
                showChevron = change != null,
                showSeparator = false,
                onClick = change,
            )
        }
        Column(Modifier.screenMargin()) {
            Options(listOf(R.string.people_owes_me, R.string.people_i_owe), if (owesMe) 0 else 1) { owesMe = it == 0 }
        }
        DebtFields(amount, { amount = it }, concept) { concept = it }
        Column(Modifier.screenMargin()) { DateChip(LocalDate.parse(date)) { date = it.toString() } }
        if (cents > 0L) DebtPreview(vm, personId, personName, if (owesMe) cents else -cents)
        CentsButton(
            text = stringResource(R.string.sh_save),
            modifier = Modifier.screenMargin(),
            enabled = cents > 0L && !saving,
            onClick = {
                val title = concept.trim().ifBlank { unnamed }
                val debt = DirectDebt(personId, personName, cents, title, owesMe, LocalDate.parse(date))
                vm.settle(close) { recordDirectDebt(debt, you) }
            },
        )
    }
}

@Composable
private fun DebtFields(
    amount: String,
    onAmount: (String) -> Unit,
    concept: String,
    onConcept: (String) -> Unit,
) {
    CentsListSection {
        AmountRow(
            amount,
            stringResource(R.string.sh_amount),
            separated = true,
            Modifier.testTag(DIRECT_DEBT_AMOUNT_TAG),
            always = true,
            onChange = onAmount,
        )
        CentsTextField(
            value = concept,
            onValueChange = onConcept,
            placeholder = stringResource(R.string.people_debt_concept_optional),
            modifier = Modifier.testTag(DIRECT_DEBT_CONCEPT_TAG),
        )
    }
}

/** What the individual account with this person comes to with it, and what it does not touch. */
@Composable
private fun DebtPreview(
    vm: SharedViewModel,
    personId: String,
    personName: String,
    change: Long,
) {
    val book by vm.book.collectAsStateWithLifecycle()
    val before = remember(book, personId) { book?.individualWith(personId) } ?: return
    CentsCard(Modifier.screenMargin()) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingM)) {
            StepLine(before, before + change)
            Note(
                if (change > 0L) {
                    stringResource(R.string.sh_contacts_effect_in, personName, displayEuros(change))
                } else {
                    stringResource(R.string.sh_contacts_effect_out, personName, displayEuros(-change))
                },
            )
        }
    }
}

/** Label for a movement already linked to a shared space or direct person ledger. */
@Composable
internal fun linkedMovementLabel(
    space: Space,
    record: String,
    book: SharedBook,
    movement: Transaction,
): String {
    val expense = space.expenses[record]
    return when {
        !space.direct -> stringResource(R.string.sh_shared_with, space.name)
        expense == null -> stringResource(R.string.sh_direct)
        else -> directMovementLabel(space, expense, book, movement)
    }
}

@Composable
private fun directMovementLabel(
    space: Space,
    expense: SharedExpense,
    book: SharedBook,
    movement: Transaction,
): String {
    val people = book.people()
    val others =
        ((expense.shares.keys + expense.payer) - book.selfId)
            .mapNotNull { id -> (space.members[id] ?: people[id])?.takeIf { it.isNotBlank() } }
            .distinct()
    return when {
        movement.kind == TransactionKind.INCOME && others.size == 1 -> {
            stringResource(R.string.people_from_label, others.single())
        }

        movement.kind == TransactionKind.EXPENSE && others.size == 1 && book.selfId !in expense.shares -> {
            stringResource(R.string.people_to_label, others.single())
        }

        others.isNotEmpty() -> {
            stringResource(R.string.sh_shared_with, others.joinToString())
        }

        else -> {
            stringResource(R.string.sh_direct)
        }
    }
}
