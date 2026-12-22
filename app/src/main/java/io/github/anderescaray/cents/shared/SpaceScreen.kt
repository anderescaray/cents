package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.household.HouseholdPanel
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsBackButton
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsCard
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsLargeTitleScaffold
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsSegmentedControl
import io.github.anderescaray.cents.ui.components.CentsSheet
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.components.RoundIconButton
import io.github.anderescaray.cents.ui.components.UndoBanner
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.AmountEntry
import kotlinx.coroutines.delay

@Composable
internal fun SpaceScreen(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
    modifier: Modifier,
    back: () -> Unit,
) {
    var page by rememberSaveable { mutableStateOf(0) }
    var settings by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var removed by remember { mutableStateOf<SharedExpense?>(null) }
    val transactions = remember(space.expenses) { space.expenses.values.sortedByDescending { it.date } }
    val purchases = remember(transactions) { transactions.filterNot { it.settlement } }
    val total = remember(purchases) { purchases.sumOf { it.cents } }
    CentsLargeTitleScaffold(
        title = space.name,
        modifier = modifier,
        bottomPadding = 96.dp,
        leading = { CentsBackButton(stringResource(R.string.sh_shared), back) },
        trailing = {
            RoundIconButton(R.drawable.ic_tab_settings, stringResource(R.string.sh_manage), { settings = true })
        },
    ) {
        item("participants") { SpaceHeader(space, page, total, { settings = true }, { page = it }, { adding = true }) }
        if (space.isHouse) {
            item("home") {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    HouseholdPanel(space.household, space.members, book.selfId) { changed ->
                        val additions = changed.entries.filterNot { it in space.household.entries }
                        vm.change(space) { current ->
                            val entries = (current.household.entries + additions).distinctBy { it.id }
                            current.copy(household = current.household.copy(entries = entries))
                        }
                    }
                }
            }
        } else if (page == 0) {
            if (transactions.isEmpty()) {
                item("start") {
                    CentsCard(Modifier.padding(horizontal = 16.dp), onClick = { settings = true }) {
                        Note(stringResource(R.string.sh_members))
                    }
                }
            }
            transactions.forEach { expense ->
                item(expense.id) { ExpenseRow(expense, space, book.selfId, vm) { removed = expense } }
            }
        } else if (page == 1) {
            item("payments") { Payments(space, vm) }
        } else {
            item("report") { Report(space, book.selfId, purchases, total, vm) }
        }
    }
    if (settings) SpaceSettings(space, book, vm, { settings = false }, back)
    if (adding) {
        ExpenseForm(space, book.selfId, { adding = false }) { expense -> vm.change(space) { it.save(expense) } }
    }
    RemovalUndo(removed, { removed = null }) { expense -> vm.change(space) { it.save(expense) } }
}

@Composable
private fun ExpenseRow(
    expense: SharedExpense,
    space: Space,
    self: String,
    vm: SharedViewModel,
    removed: () -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val payer = space.members.getValue(expense.payer)
    val title =
        if (expense.settlement) {
            stringResource(R.string.sh_direction, payer, space.members.getValue(expense.shares.keys.first()))
        } else {
            expense.title
        }
    CentsCard(Modifier.padding(horizontal = 16.dp)) {
        CentsListRow(
            title = title,
            subtitle = listOf(expense.date, payer, expense.category).filter { it.isNotBlank() }.joinToString(" · "),
            value = euros(expense.cents),
            onClick = { if (expense.settlement) deleting = true else editing = true },
            showSeparator = false,
        )
        CentsChip(stringResource(R.string.sh_delete), { deleting = true })
    }
    if (editing) {
        ExpenseForm(space, self, { editing = false }, previous = expense) { updated ->
            vm.change(space) { it.save(updated) }
        }
    }
    if (deleting) {
        CentsAlert(
            stringResource(R.string.sh_delete),
            title,
            stringResource(R.string.sh_delete),
            {
                vm.change(space) { it.copy(expenses = it.expenses - expense.id) }
                deleting = false
                removed()
            },
            { deleting = false },
            destructive = true,
        )
    }
}

@Composable
private fun Payments(
    space: Space,
    vm: SharedViewModel,
) {
    var selected by remember { mutableStateOf<Payment?>(null) }
    val payments = remember(space) { space.payments() }
    CentsCard(Modifier.padding(horizontal = 16.dp)) {
        space.balances().forEach { (id, amount) ->
            CentsListRow(space.members.getValue(id), value = euros(amount, signed = true))
        }
        Heading(stringResource(if (payments.isEmpty()) R.string.sh_square else R.string.sh_settle))
        payments.forEach { payment ->
            CentsListRow(
                title =
                    stringResource(
                        R.string.sh_direction,
                        space.members.getValue(payment.from),
                        space.members.getValue(payment.to),
                    ),
                value = euros(payment.cents),
                onClick = { selected = payment },
                showChevron = true,
            )
        }
    }
    selected?.let { payment ->
        var amount by remember(payment) { mutableStateOf(AmountEntry.fromMinorUnits(payment.cents)) }
        val value = AmountEntry.toMinorUnits(amount)
        Form(R.string.sh_settle, { selected = null }) {
            Heading(
                stringResource(
                    R.string.sh_direction,
                    space.members.getValue(payment.from),
                    space.members.getValue(payment.to),
                ),
            )
            AmountField(amount, { amount = it }, stringResource(R.string.sh_amount))
            CentsButton(
                stringResource(R.string.sh_paid),
                {
                    vm.change(space) { current ->
                        require(payment in current.payments())
                        current.save(payment.settle(value))
                    }
                    selected = null
                },
                enabled = value in 1..payment.cents && payment in payments,
            )
        }
    }
}

@Composable
private fun Report(
    space: Space,
    self: String,
    purchases: List<SharedExpense>,
    total: Long,
    vm: SharedViewModel,
) {
    var editing by remember { mutableStateOf(false) }
    val mine = purchases.sumOf { it.shares[self] ?: 0L }
    CentsCard(Modifier.padding(horizontal = 16.dp)) {
        Heading(stringResource(R.string.sh_total, euros(total)))
        Note(stringResource(R.string.sh_share, euros(mine)))
        if (space.budget > 0) Note(stringResource(R.string.sh_group_left, euros(space.budget - total)))
        if (space.personalBudget > 0) Note(stringResource(R.string.sh_mine_left, euros(space.personalBudget - mine)))
        CentsChip(stringResource(R.string.sh_budgets), { editing = true })
        purchases.groupBy { it.category }.forEach { (category, rows) ->
            val other = stringResource(R.string.sh_other)
            CentsListRow(category.ifBlank { other }, value = euros(rows.sumOf { it.cents }))
        }
    }
    if (editing) {
        var group by remember { mutableStateOf(AmountEntry.fromMinorUnits(space.budget)) }
        var personal by remember { mutableStateOf(AmountEntry.fromMinorUnits(space.personalBudget)) }
        Form(R.string.sh_budgets, { editing = false }) {
            Note(stringResource(R.string.sh_group_budget))
            AmountField(group, { group = it }, stringResource(R.string.sh_amount))
            Note(stringResource(R.string.sh_my_budget))
            AmountField(personal, { personal = it }, stringResource(R.string.sh_amount))
            CentsButton(stringResource(R.string.sh_save), {
                vm.change(space) {
                    it.copy(
                        budget = AmountEntry.toMinorUnits(group),
                        personalBudget = AmountEntry.toMinorUnits(personal),
                    )
                }
                editing = false
            })
        }
    }
}

@Composable
private fun SpaceHeader(
    space: Space,
    page: Int,
    total: Long,
    settings: () -> Unit,
    switch: (Int) -> Unit,
    add: () -> Unit,
) {
    androidx.compose.runtime.key(space.id) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CentsChip(space.members.values.joinToString(), { settings() })
            if (!space.isHouse) {
                Options(
                    listOf(R.string.sh_expenses, R.string.sh_balances, R.string.sh_reports),
                    page,
                ) { switch(it) }
                if (page == 0) {
                    Heading(stringResource(R.string.sh_total, euros(total)))
                    CentsButton(stringResource(R.string.sh_expense), { add() })
                }
            }
        }
    }
}

@Composable
private fun RemovalUndo(
    removed: SharedExpense?,
    clear: () -> Unit,
    restore: (SharedExpense) -> Unit,
) {
    removed?.let { expense ->
        LaunchedEffect(expense) {
            delay(5_000)
            clear()
        }
        UndoBanner(stringResource(R.string.sh_removed), {
            restore(expense)
            clear()
        }, Modifier.padding(top = 72.dp))
    }
}
