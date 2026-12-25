package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.BudgetBar
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.AmountEntry

/** What the group spent and on what, against its own limit and the owner's private ones. */
@Composable
internal fun SpaceReport(
    space: Space,
    self: String,
    vm: SharedViewModel,
    openExpenses: ((ExpenseFilter) -> Unit)? = null,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var picked by rememberSaveable(space.id) { mutableStateOf<String?>(null) }
    val total = remember(space) { space.spent() }
    // One list for the ring and the rows, so that neither shows what the other does not.
    val categories = remember(space) { space.byCategory() }
    val slices = remember(categories) { categories.slices() }
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.sectionSpacing)) {
        CentsListSection {
            if (slices.isEmpty()) {
                NoSpending(refunds = categories.isNotEmpty())
            } else {
                ReportRing(space, slices, total, picked.takeIf { it in slices }) { picked = it }
            }
            ReportFigures(space, total, remember(space, self) { space.spent(self) })
            SharedRow(
                title = stringResource(R.string.sh_budgets),
                showChevron = true,
                showSeparator = false,
                onClick = { editing = true },
            )
        }
        if (categories.isNotEmpty()) {
            CentsListSection(header = stringResource(R.string.sh_by_category)) {
                categories.entries.forEachIndexed { index, (category, cents) ->
                    key(category) {
                        val open = category == picked
                        CategoryRow(space, self, category, cents, open, index != categories.size - 1 || open) {
                            picked = if (open) null else category
                        }
                        if (openExpenses != null) {
                            Expanding(open) {
                                CentsChip(
                                    stringResource(R.string.sh_payments_see_expenses),
                                    { openExpenses(ExpenseFilter(category = category)) },
                                    Modifier.padding(
                                        start =
                                            CentsDimens.rowHorizontalPadding + CentsDimens.badgeSize +
                                                CentsDimens.spacingM,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (editing) LimitsForm(space, categories.keys.filter { it.isNotBlank() }, vm) { editing = false }
}

/** Nothing to draw. More given back than spent is not the same as nothing yet. */
@Composable
private fun NoSpending(refunds: Boolean) {
    Column(
        Modifier.padding(CentsDimens.spacingL),
        verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingXs),
    ) {
        Heading(stringResource(R.string.sh_payments_no_spending))
        Note(stringResource(if (refunds) R.string.sh_payments_only_refunds else R.string.sh_payments_no_spending_note))
    }
}

/** The owner's share always, the joint budget once there is one: the total is already in the ring. */
@Composable
private fun ReportFigures(
    space: Space,
    total: Long,
    mine: Long,
) {
    if (space.budget > 0L) LimitRow(stringResource(R.string.sh_payments_joint_budget), total, space.budget)
    if (space.expenses.isNotEmpty()) {
        LimitRow(stringResource(R.string.sh_mine_title), mine, space.local.budgets[""] ?: 0L)
    }
}

@Composable
private fun CategoryRow(
    space: Space,
    self: String,
    category: String,
    cents: Long,
    picked: Boolean,
    separated: Boolean,
    pick: () -> Unit,
) {
    val part = displayEuros(remember(space, self, category) { space.spent(self, category) })
    val limit = space.local.budgets[category].takeIf { category.isNotBlank() } ?: 0L
    SharedRow(
        title = space.categoryName(category).ifBlank { stringResource(R.string.sh_other) },
        subtitle =
            if (limit > 0L) {
                stringResource(R.string.sh_share_of, part, displayEuros(limit))
            } else {
                stringResource(R.string.sh_share, part)
            },
        amount = displayEuros(cents),
        leading = { space.CategoryMark(category) },
        showSeparator = separated && !picked,
        selected = picked,
        onClick = pick,
    )
}

/** What each category cost the group, refunds taken off, the most first. */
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
internal fun LimitRow(
    title: String,
    spent: Long,
    limit: Long,
) {
    val colors = CentsTheme.colors
    SharedRow(
        title,
        subtitle =
            when {
                limit <= 0 -> null
                spent > limit -> stringResource(R.string.hh_over, displayEuros(spent - limit))
                else -> stringResource(R.string.sh_left, displayEuros(limit - spent))
            },
        amount =
            if (limit > 0) {
                stringResource(R.string.hh_progress, displayEuros(spent), displayEuros(limit))
            } else {
                displayEuros(spent)
            },
        showSeparator = limit <= 0,
    )
    if (limit > 0) {
        BudgetBar(
            fraction = (spent.toFloat() / limit).coerceIn(0f, 1f),
            color = if (spent > limit) colors.destructive else colors.accent,
            trackColor = colors.fill,
            markColor = colors.separator,
            modifier =
                Modifier
                    .padding(
                        start = CentsDimens.rowHorizontalPadding,
                        end = CentsDimens.rowHorizontalPadding,
                        bottom = CentsDimens.spacingL,
                    ).fillMaxWidth()
                    .height(8.dp),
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
    val first = remember { space.budget.typed() to space.local.budgets.mapValues { it.value.typed() } }
    var group by remember { mutableStateOf(first.first) }
    var mine by remember { mutableStateOf(first.second) }
    val busy by vm.busy.collectAsStateWithLifecycle()
    PanelSheet(stringResource(R.string.sh_budgets), close, dirty = group to mine != first) {
        CentsListSection(header = stringResource(R.string.sh_group_budget)) {
            AmountRow(group, stringResource(R.string.sh_amount), separated = false) { group = it }
        }
        CentsListSection(header = stringResource(R.string.sh_my_budget)) {
            val all = stringResource(R.string.sh_payments_whole_share)
            (listOf("") + categories).forEachIndexed { index, id ->
                AmountRow(
                    mine[id].orEmpty(),
                    if (id.isEmpty()) all else space.categoryName(id),
                    separated = index != categories.size,
                ) { mine = mine + (id to it) }
            }
        }
        CentsButton(
            stringResource(R.string.sh_save),
            {
                val limits = mine.mapValues { AmountEntry.toMinorUnits(it.value) }.filterValues { it > 0 }
                vm.perform({ close() }) {
                    update(space.id) {
                        it.copy(budget = AmountEntry.toMinorUnits(group)).local { copy(budgets = limits) }
                    }
                    space.id
                }
            },
            Modifier.screenMargin(),
            enabled = !busy,
        )
    }
}

private fun Long.typed() = if (this == 0L) "" else AmountEntry.fromMinorUnits(this)
