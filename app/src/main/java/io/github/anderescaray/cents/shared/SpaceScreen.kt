package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.family.FamilyPanel
import io.github.anderescaray.cents.household.HouseholdPanel
import io.github.anderescaray.cents.ui.components.CentsActionSheet
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsBackButton
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsLargeTitleScaffold
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.CentsSheetAction
import io.github.anderescaray.cents.ui.components.RoundIconButton
import io.github.anderescaray.cents.ui.feature.budgets.monthLabel
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.util.medium
import java.time.YearMonth

private enum class SpacePage(
    val label: Int,
) {
    ACCOUNT(R.string.sh_account),
    EXPENSES(R.string.sh_expenses),
    BALANCES(R.string.sh_balances),
    REPORTS(R.string.sh_reports),
}

@Composable
internal fun SpaceScreen(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
    back: () -> Unit,
) {
    val pages = if (space.isHouse) SpacePage.entries - SpacePage.REPORTS else SpacePage.entries - SpacePage.ACCOUNT
    var chosen by rememberSaveable { mutableStateOf(0) }
    val page = pages[chosen.coerceIn(pages.indices)]
    var settings by rememberSaveable { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    val unreachable by vm.unreachable.collectAsStateWithLifecycle()
    CentsLargeTitleScaffold(
        title = space.name,
        bottomPadding = CentsDimens.sectionSpacing,
        leading = { CentsBackButton(stringResource(R.string.sh_shared), back) },
        trailing = {
            RoundIconButton(R.drawable.ic_tab_settings, stringResource(R.string.sh_manage), { settings = true })
        },
    ) {
        item("header") {
            SpaceHeader(space, space.id in unreachable) {
                Options(pages.map { it.label }, pages.indexOf(page)) { chosen = it }
            }
        }
        when (page) {
            SpacePage.ACCOUNT -> {
                item("household") { HouseholdPanel(space, book.selfId, vm) }
                if (space.linked) item("family") { FamilyPanel(space, book.selfId, vm) }
            }

            SpacePage.EXPENSES -> {
                item("add") {
                    CentsButton(
                        stringResource(R.string.sh_expense),
                        { adding = true },
                        Modifier.padding(horizontal = CentsDimens.screenMargin),
                    )
                }
                item("rules") { SpaceRules(space, vm) }
                expenses(space, book.selfId, vm)
            }

            SpacePage.BALANCES -> {
                item("balances") { Balances(space, book.selfId, vm) }
                if (space.isHouse && space.expenses.isNotEmpty()) {
                    item("report") { SpaceReport(space, book.selfId, vm) }
                }
            }

            SpacePage.REPORTS -> {
                item("report") { SpaceReport(space, book.selfId, vm) }
            }
        }
    }
    if (settings) SpaceSettings(space, book, vm, { settings = false }, back)
    if (adding) {
        ExpenseForm(space, book.selfId, vm, { adding = false }) { draft -> vm.saveDraft(space, draft) }
    }
}

/** One charge, or the rule for one that comes round. */
private fun SharedViewModel.saveDraft(
    space: Space,
    draft: ExpenseDraft,
) {
    val expense = draft.expense
    if (draft.repeats == null) {
        record { pay(space.id, expense, draft.booking) }
    } else {
        perform {
            update(space.id) { current ->
                val (filed, category) = current.withCategory(expense.category)
                val rule =
                    SharedRule(
                        id = expense.id,
                        title = expense.title,
                        cents = expense.cents,
                        payer = expense.payer,
                        shares = expense.shares,
                        frequency = draft.repeats,
                        start = expense.date,
                        category = category,
                    )
                filed.copy(rules = filed.rules + (rule.id to rule))
            }
            generate()
            space.id
        }
    }
}

private fun LazyListScope.expenses(
    space: Space,
    self: String,
    vm: SharedViewModel,
) {
    if (space.expenses.isEmpty()) {
        item("empty") {
            Note(stringResource(R.string.sh_empty), Modifier.padding(horizontal = CentsDimens.screenMargin))
        }
    }
    space.expenses.values
        .sortedWith(compareByDescending<SharedExpense> { it.date }.thenBy { it.id })
        .groupBy { YearMonth.from(it.day) }
        .forEach { (month, rows) ->
            item("month-$month") {
                val spent = rows.filterNot { it.settlement }.sumOf { if (it.refund) -it.cents else it.cents }
                CentsListSection(header = "${monthLabel(month)} · ${displayEuros(spent)}") {
                    rows.forEachIndexed { index, expense ->
                        ExpenseRow(expense, space, self, vm, last = index == rows.lastIndex)
                    }
                }
            }
        }
}

@Composable
private fun ExpenseRow(
    expense: SharedExpense,
    space: Space,
    self: String,
    vm: SharedViewModel,
    last: Boolean,
) {
    var choosing by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val payer = space.members[expense.payer].orEmpty()
    val title =
        if (expense.settlement) {
            stringResource(R.string.sh_direction, payer, space.members[expense.shares.keys.first()].orEmpty())
        } else {
            expense.title
        }
    val part =
        if (expense.settlement) {
            null
        } else {
            stringResource(
                R.string.sh_share,
                displayEuros(expense.shares[self] ?: 0L),
            )
        }
    CentsListRow(
        title = title,
        subtitle = listOfNotNull(expense.day.medium(), payer.takeIf { !expense.settlement }, part).joinToString(" · "),
        value = displayEuros(if (expense.refund) -expense.cents else expense.cents, signed = expense.refund),
        leading = { space.CategoryMark(if (expense.settlement) "→" else expense.category) },
        showSeparator = !last,
        onClick = { choosing = true },
    )
    if (choosing) {
        val edit =
            CentsSheetAction(stringResource(R.string.sh_edit_expense), {
                choosing = false
                editing = true
            })
        val delete =
            CentsSheetAction(stringResource(R.string.sh_delete), {
                choosing = false
                deleting = true
            }, destructive = true)
        CentsActionSheet(
            title = title,
            message = displayEuros(expense.cents),
            actions = listOfNotNull(edit.takeIf { !expense.settlement }, delete),
            cancelLabel = stringResource(R.string.sh_close),
            onDismiss = { choosing = false },
        )
    }
    if (editing) {
        val links by vm.links.collectAsStateWithLifecycle()
        ExpenseForm(space, self, null, { editing = false }, expense, paid = expense.id in links) { draft ->
            vm.change(space) { it.saveNamed(draft.expense) }
        }
    }
    if (deleting) DeleteExpense(space, expense, title, vm) { deleting = false }
}

@Composable
private fun DeleteExpense(
    space: Space,
    expense: SharedExpense,
    title: String,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    // Taking away something people have already paid back leaves somebody owing the difference.
    val settled = !expense.settlement && space.expenses.values.any { it.settlement && it.date >= expense.date }
    CentsAlert(
        stringResource(R.string.sh_delete),
        if (settled) stringResource(R.string.sh_delete_settled, title) else title,
        stringResource(R.string.sh_delete),
        {
            close()
            vm.erase(space, expense.id)
        },
        close,
        stringResource(R.string.sh_close),
        destructive = true,
    )
}

/** Who is in it, whether it is up to date, and its pages. */
@Composable
private fun SpaceHeader(
    space: Space,
    unreachable: Boolean,
    pages: @Composable () -> Unit,
) {
    Column(
        Modifier.padding(horizontal = CentsDimens.screenMargin),
        verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatars(space.members)
            SyncMark(space, unreachable)
        }
        space.syncState(unreachable)?.let { Note(stringResource(it)) }
        pages()
    }
}
