package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsCard
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsSegmentedControl
import io.github.anderescaray.cents.ui.components.CentsSheet
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.AmountEntry
import java.time.LocalDate

/** Only the chosen space's expense is shared. The bank reference and personal category stay private. */
@Composable
fun ShareExpenseButton(
    title: String,
    cents: Long,
    transactionId: Long,
    date: LocalDate = LocalDate.now(),
) {
    val vm: SharedViewModel = hiltViewModel()
    val data by vm.book.collectAsStateWithLifecycle()
    val book = data ?: return
    if (cents <= 0L || book.spaces.isEmpty()) return
    val fallback = stringResource(R.string.sh_expense)
    val source =
        java.util.UUID
            .nameUUIDFromBytes((book.selfId + "-" + transactionId).toByteArray())
            .toString()
    val linked =
        book.spaces.values.firstOrNull {
            source in it.expenses || it.household.entries.any { entry -> entry.id == "advance:$source" }
        }
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }
    val space = book.spaces[selected]
    if (linked != null) {
        Note(stringResource(R.string.sh_shared_with, linked.name))
    } else {
        CentsChip(stringResource(R.string.sh_split), { selecting = true })
    }
    if (selecting) {
        Form(R.string.sh_split, { selecting = false }) {
            book.spaces.values.filterNot { it.archived }.forEach { item ->
                CentsListRow(item.name, onClick = {
                    selecting = false
                    selected = item.id
                })
            }
        }
    }
    if (space != null && linked == null) {
        if (space.isHouse) {
            AdvanceForm(space, cents, { selected = null }) { account, category ->
                vm.change(space) { current ->
                    current.copy(
                        household = current.household.advance(account, book.selfId, cents, date, category, source),
                    )
                }
            }
        } else {
            val draft =
                SharedExpense(
                    id = source,
                    title = title.ifBlank { fallback },
                    cents = cents,
                    payer = book.selfId,
                    shares = equalShares(cents, space.members.keys),
                    date = date.toString(),
                )
            ExpenseForm(space, book.selfId, { selected = null }, draft, fixed = true) { expense ->
                vm.change(space) { it.save(expense) }
            }
        }
    }
}

@Composable
private fun AdvanceForm(
    space: Space,
    amount: Long,
    close: () -> Unit,
    save: (String, String) -> Unit,
) {
    val accounts = space.household.accounts
    var account by remember { mutableStateOf(accounts.firstOrNull()?.id) }
    var category by remember { mutableStateOf("") }
    Form(R.string.sh_advance, close) {
        Heading(euros(amount))
        if (accounts.isEmpty()) Note(stringResource(R.string.sh_missing_account))
        Choices {
            accounts.forEach { CentsChip(it.name, { account = it.id }, selected = account == it.id) }
        }
        CentsTextField(category, { category = it }, stringResource(R.string.sh_category))
        Choices {
            space.household.categories.forEach { CentsChip(it, { category = it }, selected = category == it) }
        }
        CentsButton(stringResource(R.string.sh_save), {
            save(requireNotNull(account), category.trim())
            close()
        }, enabled = account != null && category.isNotBlank())
    }
}
