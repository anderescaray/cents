package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.BudgetBar
import io.github.anderescaray.cents.ui.components.CategoryBadge
import io.github.anderescaray.cents.ui.components.CentsActionRow
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.CentsRing
import io.github.anderescaray.cents.ui.components.RingSlice
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.AmountEntry
import java.time.LocalDate

/** Where everybody stands, and the fewest payments that would leave it even. */
@Composable
internal fun Balances(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
) {
    val self = book.selfId
    var selected by remember { mutableStateOf<Payment?>(null) }
    val payments = remember(space) { space.payments() }
    val balances = remember(space) { space.balances() }
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.sectionSpacing)) {
        CentsListSection(
            header = stringResource(if (payments.isEmpty()) R.string.sh_square else R.string.sh_settle),
            footer = stringResource(R.string.sh_settle_note).takeIf { payments.isNotEmpty() },
        ) {
            payments.forEachIndexed { index, payment ->
                CentsListRow(
                    title = space.direction(payment),
                    value = displayEuros(payment.cents),
                    onClick = { selected = payment },
                    showChevron = true,
                    showSeparator = index != payments.lastIndex,
                )
            }
        }
        CentsListSection(header = stringResource(R.string.sh_balances)) {
            balances.entries.forEachIndexed { index, (id, amount) ->
                CentsListRow(
                    space.members[id].orEmpty(),
                    value = displayEuros(amount, signed = amount != 0L),
                    valueColor = balanceColor(amount),
                    leading = { CategoryBadge(space.members[id], colorOf(id)) },
                    showSeparator = index != balances.size - 1,
                )
            }
        }
    }
    selected?.let { payment ->
        SettleForm(space, payment, self, vm, { selected = null }) { settlement, booking ->
            vm.record { settle(space.id, settlement, booking) }
        }
    }
}

@Composable
internal fun Space.direction(payment: Payment) =
    stringResource(R.string.sh_direction, members[payment.from].orEmpty(), members[payment.to].orEmpty())

@Composable
internal fun SettleForm(
    space: Space,
    payment: Payment,
    self: String,
    vm: SharedViewModel,
    close: () -> Unit,
    settle: (SharedExpense, Booking) -> Unit,
) {
    var amount by remember(payment) { mutableStateOf(AmountEntry.fromMinorUnits(payment.cents)) }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var booking by remember { mutableStateOf<Booking>(Booking.None) }
    val value = AmountEntry.toMinorUnits(amount)
    val title = space.direction(payment)
    Form(stringResource(R.string.sh_settle), close) {
        Heading(title)
        AmountField(amount, { amount = it }, stringResource(R.string.sh_amount))
        DateChip(date) { date = it }
        if (self == payment.from || self == payment.to) {
            BookingPicker(vm, value, self == payment.from, date, booking, withCategory = self == payment.from) {
                booking = it
            }
        }
        CentsButton(
            stringResource(R.string.sh_paid),
            {
                val note = "$title · ${space.name}"
                val chosen = (booking as? Booking.Record)?.copy(note = note) ?: booking
                settle(payment.settle(value, self, date), chosen)
                close()
            },
            enabled = value in 1..payment.cents,
        )
    }
}

/** What the group spent and on what, against its own limit and the owner's private ones. */
@Composable
@Suppress("UnusedParameter")
internal fun SpaceReport(
    space: Space,
    self: String,
    vm: SharedViewModel,
    openExpenses: ((ExpenseFilter) -> Unit)? = null,
) {
    var editing by remember { mutableStateOf(false) }
    val total = remember(space) { space.spent() }
    val mine = remember(space) { space.spent(self) }
    val categories = remember(space) { space.byCategory() }
    val mineLimit = space.local.budgets[""] ?: 0L
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.sectionSpacing)) {
        CentsListSection {
            if (total > 0) SpendingRing(space, categories, total)
            LimitRow(stringResource(R.string.sh_total_title), total, space.budget)
            LimitRow(stringResource(R.string.sh_mine_title), mine, mineLimit)
            CentsActionRow(stringResource(R.string.sh_budgets), { editing = true })
        }
        if (categories.isNotEmpty()) {
            CentsListSection(header = stringResource(R.string.sh_by_category)) {
                categories.forEach { (category, cents) ->
                    val part = space.spent(self, category)
                    val limit = space.local.budgets[category].takeIf { category.isNotBlank() } ?: 0L
                    CentsListRow(
                        space.categoryName(category).ifBlank { stringResource(R.string.sh_other) },
                        subtitle =
                            if (limit > 0) {
                                stringResource(R.string.sh_share_of, displayEuros(part), displayEuros(limit))
                            } else {
                                stringResource(R.string.sh_share, displayEuros(part))
                            },
                        value = displayEuros(cents),
                        leading = { space.CategoryMark(category) },
                        showSeparator = category != categories.keys.last(),
                    )
                }
            }
        }
    }
    if (editing) LimitsForm(space, categories.keys.filter { it.isNotBlank() }, vm) { editing = false }
}

internal fun Space.byCategory(): Map<String, Long> =
    expenses.values
        .filterNot { it.settlement }
        .map { it.category }
        .distinct()
        .associateWith { spent(category = it) }
        .filterValues { it != 0L }
        .entries
        .sortedByDescending { it.value }
        .associate { it.toPair() }

@Composable
private fun SpendingRing(
    space: Space,
    categories: Map<String, Long>,
    total: Long,
) {
    val grey = CentsTheme.colors.inactiveIcon
    Box(Modifier.fillMaxWidth().padding(CentsDimens.spacingL), contentAlignment = Alignment.Center) {
        CentsRing(
            slices =
                categories.filterValues { it > 0 }.map { (id, cents) ->
                    RingSlice(id, cents.toFloat() / total, space.categories[id]?.let { Color(it.shade) } ?: grey)
                },
            modifier = Modifier.size(180.dp),
        ) { Heading(displayEuros(total)) }
    }
}

@Composable
internal fun LimitRow(
    title: String,
    spent: Long,
    limit: Long,
) {
    val colors = CentsTheme.colors
    CentsListRow(
        title,
        subtitle =
            when {
                limit <= 0 -> null
                spent > limit -> stringResource(R.string.hh_over, displayEuros(spent - limit))
                else -> stringResource(R.string.sh_left, displayEuros(limit - spent))
            },
        value =
            if (limit > 0) {
                stringResource(R.string.hh_progress, displayEuros(spent), displayEuros(limit))
            } else {
                displayEuros(spent)
            },
    )
    if (limit > 0) {
        BudgetBar(
            fraction = (spent.toFloat() / limit).coerceIn(0f, 1f),
            color = if (spent > limit) colors.destructive else colors.accent,
            trackColor = colors.fill,
            markColor = colors.separator,
            modifier = Modifier.padding(horizontal = CentsDimens.rowHorizontalPadding),
        )
    }
}

/** The group's limit is everybody's. The owner's own ones stay on this phone. */
@Composable
private fun LimitsForm(
    space: Space,
    categories: List<String>,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    var group by remember { mutableStateOf(space.budget.typed()) }
    var mine by remember { mutableStateOf(space.local.budgets.mapValues { it.value.typed() }) }
    Form(stringResource(R.string.sh_budgets), close) {
        Note(stringResource(R.string.sh_group_budget))
        AmountField(group, { group = it }, stringResource(R.string.sh_amount))
        Note(stringResource(R.string.sh_my_budget))
        AmountField(mine[""].orEmpty(), { mine = mine + ("" to it) }, stringResource(R.string.sh_amount))
        categories.forEach { id ->
            AmountField(mine[id].orEmpty(), { mine = mine + (id to it) }, space.categoryName(id))
        }
        CentsButton(stringResource(R.string.sh_save), {
            val limits = mine.mapValues { AmountEntry.toMinorUnits(it.value) }.filterValues { it > 0 }
            vm.change(space) {
                it.copy(budget = AmountEntry.toMinorUnits(group)).local { copy(budgets = limits) }
            }
            close()
        })
    }
}

private fun Long.typed() = if (this == 0L) "" else AmountEntry.fromMinorUnits(this)
