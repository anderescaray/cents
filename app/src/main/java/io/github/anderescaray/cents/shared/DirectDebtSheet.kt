package io.github.anderescaray.cents.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Transaction
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.util.AmountEntry

internal const val DIRECT_DEBT_AMOUNT_TAG = "directDebtAmount"
internal const val DIRECT_DEBT_CONCEPT_TAG = "directDebtConcept"

/** Compact sheet for recording a direct debt with a person without creating a bank movement. */
@Composable
internal fun DirectDebtSheet(
    personId: String,
    personName: String,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    var owesMe by rememberSaveable { mutableStateOf(true) }
    var amount by rememberSaveable { mutableStateOf("") }
    var concept by rememberSaveable { mutableStateOf("") }
    val cents = AmountEntry.toMinorUnits(amount)
    val you = stringResource(R.string.sh_you)
    val fallback = stringResource(if (owesMe) R.string.people_owes_me else R.string.people_i_owe)

    Form(stringResource(R.string.people_add_debt), close) {
        Note(personName)
        Options(listOf(R.string.people_owes_me, R.string.people_i_owe), if (owesMe) 0 else 1) {
            owesMe = it == 0
        }
        CentsTextField(
            value = AmountEntry.toTypedText(amount),
            onValueChange = { amount = AmountEntry.sanitize(it) },
            placeholder = stringResource(R.string.sh_amount),
            modifier = Modifier.testTag(DIRECT_DEBT_AMOUNT_TAG),
            numeric = true,
        )
        CentsTextField(
            value = concept,
            onValueChange = { concept = it },
            placeholder = stringResource(R.string.people_debt_concept_optional),
            modifier = Modifier.testTag(DIRECT_DEBT_CONCEPT_TAG),
        )
        CentsButton(
            text = stringResource(R.string.sh_save),
            enabled = cents > 0L,
            onClick = {
                val debt =
                    DirectDebt(
                        personId = personId,
                        personName = personName,
                        cents = cents,
                        title = concept.trim().ifBlank { fallback },
                        owesMe = owesMe,
                    )
                vm.record { recordDirectDebt(debt, you) }
                close()
            },
        )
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
