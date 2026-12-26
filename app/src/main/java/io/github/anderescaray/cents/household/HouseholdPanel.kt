package io.github.anderescaray.cents.household

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.shared.CategoryMark
import io.github.anderescaray.cents.shared.Choices
import io.github.anderescaray.cents.shared.LimitRow
import io.github.anderescaray.cents.shared.Note
import io.github.anderescaray.cents.shared.SharedRule
import io.github.anderescaray.cents.shared.SharedViewModel
import io.github.anderescaray.cents.shared.Space
import io.github.anderescaray.cents.shared.SpaceRules
import io.github.anderescaray.cents.shared.canDeleteAccount
import io.github.anderescaray.cents.shared.colorOf
import io.github.anderescaray.cents.shared.displayEuros
import io.github.anderescaray.cents.shared.unfiled
import io.github.anderescaray.cents.ui.components.CategoryBadge
import io.github.anderescaray.cents.ui.components.CentsActionRow
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.RoundIconButton
import io.github.anderescaray.cents.ui.feature.budgets.monthLabel
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.medium
import java.time.LocalDate
import java.time.YearMonth

/** The joint accounts: what is in them, what is waiting for an answer, who puts in, and where it went. */
@Composable
internal fun HouseholdPanel(
    space: Space,
    selfId: String,
    vm: SharedViewModel,
    selected: String,
    select: (String) -> Unit,
) {
    val house = space.household
    val today = LocalDate.now()
    var opening by remember { mutableStateOf(false) }
    val current = house.accounts.firstOrNull { it.id == selected } ?: house.accounts.firstOrNull()
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.sectionSpacing)) {
        Accounts(house, current, select) { opening = true }
        Review(space, vm)
        if (current != null) {
            key(current.id) {
                val summary = remember(house, current) { house.ledger.summary(current.id) }
                val scope = HouseContext(space, current, summary, selfId, today)
                CentsListSection(header = current.name) {
                    HouseActions(scope, vm) { vm.submit(space, it) }
                }
                MemberRows(scope)
                if (summary.pots.isNotEmpty()) {
                    CentsListSection { PotRows(summary) }
                }
                ReportRows(space, YearMonth.from(today), current)
                RecentRows(scope, vm)
                SpaceRules(space, vm, joint = true)
                if (space.canDeleteAccount(current.id)) {
                    CentsListSection { DeleteAccountRow(space, current.id, vm) }
                }
            }
        }
    }
    if (opening) {
        OpeningForm(today, { opening = false }) { entry ->
            select(entry.accountId)
            vm.change(space) { it.save(entry) }
        }
    }
}

@Composable
private fun Accounts(
    house: Household,
    current: JointAccount?,
    select: (String) -> Unit,
    open: () -> Unit,
) {
    if (current == null) {
        CentsListSection(header = stringResource(R.string.sh_account)) {
            CentsListRow(stringResource(R.string.hh_no_account))
            CentsActionRow(stringResource(R.string.hh_open), open)
        }
        return
    }
    CentsListSection(header = stringResource(R.string.hh_total) + " · " + displayEuros(house.balanceCents)) {
        house.accounts.forEach { account ->
            CentsListRow(
                title = account.name,
                value = displayEuros(remember(house, account) { house.balance(account.id) }),
                leading = {
                    CategoryBadge(
                        account.name,
                        colorOf(account.id),
                        emoji = account.emoji.ifBlank { null },
                    )
                },
                selected = (current == account).takeIf { house.accounts.size > 1 },
                onClick = { select(account.id) },
            )
        }
        CentsActionRow(stringResource(R.string.hh_open), open)
    }
}

/** Where each kind of movement is written: some of them are the owner's own money too. */
private fun SharedViewModel.submit(
    space: Space,
    draft: HouseDraft,
) {
    val entry = draft.entry
    when {
        draft.repeats != null -> {
            perform {
                update(space.id) { current ->
                    val (filed, category) = current.withCategory(entry.category)
                    val rule =
                        SharedRule(
                            id = entry.id,
                            title = entry.name,
                            cents = entry.cents,
                            payer = "",
                            shares = emptyMap(),
                            frequency = draft.repeats,
                            start = entry.date,
                            category = category,
                            accountId = entry.accountId,
                        )
                    filed.copy(rules = filed.rules + (rule.id to rule))
                }
                generate()
                space.id
            }
        }

        entry.kind == HouseKind.DEPOSIT -> {
            record { contribute(space.id, entry, draft.booking) }
        }

        entry.kind == HouseKind.REFUND || entry.kind == HouseKind.REPAY -> {
            record { repayHousehold(space.id, entry, draft.booking) }
        }

        else -> {
            change(space) { it.saveNamed(entry) }
        }
    }
}

/** What somebody has to look at: purchases with no category, and two that may be one. */
@Composable
private fun Review(
    space: Space,
    vm: SharedViewModel,
) {
    space.household.suspects.firstOrNull()?.let { (one, other) ->
        CentsListSection(
            header = stringResource(R.string.hh_same_title),
            footer = stringResource(R.string.hh_same_note),
        ) {
            listOf(one, other).forEach { entry ->
                CentsListRow(
                    title = entry.name.ifBlank { stringResource(entry.kind.label) },
                    subtitle =
                        listOf(
                            LocalDate.parse(entry.date).medium(),
                            space.members[entry.by].orEmpty(),
                        ).joinToString(" · "),
                    value = displayEuros(entry.cents),
                )
            }
            CentsActionRow(stringResource(R.string.hh_same), { vm.combine(space, one, other) }, showSeparator = true)
            CentsActionRow(stringResource(R.string.hh_different), {
                vm.change(space) { it.save(one.copy(distinct = true)) }
            })
        }
    }
    val waiting = space.unfiled
    if (waiting.isEmpty()) return
    var filing by remember { mutableStateOf<HouseEntry?>(null) }
    CentsListSection(header = stringResource(R.string.hh_unfiled)) {
        waiting.takeLast(PAGE_SIZE).asReversed().forEach { entry ->
            CentsListRow(
                title = entry.name.ifBlank { stringResource(entry.kind.label) },
                subtitle = LocalDate.parse(entry.date).medium(),
                value = displayEuros(entry.cents),
                showChevron = true,
                onClick = { filing = entry },
            )
        }
    }
    filing?.let { EntrySheet(space, it, vm) { filing = null } }
}

/** Keeps the bank's own, with whatever the other one had that it lacks. The other can be brought back. */
private fun SharedViewModel.combine(
    space: Space,
    one: HouseEntry,
    other: HouseEntry,
) {
    val (kept, gone) = if (other.source.isBlank() || other.category.isBlank()) one to other else other to one
    if (kept.category.isBlank() && gone.category.isNotBlank()) {
        change(space) { it.save(kept.copy(category = gone.category, group = gone.group)) }
    }
    erase(space, gone.id)
}

@Composable
private fun PotRows(summary: AccountSummary) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    if (summary.pots.isEmpty()) return
    CentsListRow(
        stringResource(R.string.hh_pots),
        value = displayEuros(summary.balance - summary.free),
        showChevron = !expanded,
        onClick = { expanded = !expanded },
    )
    if (summary.free < 0) {
        CentsListRow(
            stringResource(R.string.hh_shortfall),
            value = displayEuros(-summary.free),
            valueColor = CentsTheme.colors.destructiveText,
        )
    }
    if (expanded) {
        CentsListRow(stringResource(R.string.hh_free), value = displayEuros(summary.free))
        summary.pots.values.forEach { pot ->
            CentsListRow(
                pot.name,
                value =
                    if (pot.target >
                        0
                    ) {
                        stringResource(R.string.hh_progress, displayEuros(pot.saved), displayEuros(pot.target))
                    } else {
                        displayEuros(pot.saved)
                    },
            )
        }
    }
}

@Composable
private fun MemberRows(scope: HouseContext) {
    val month = YearMonth.from(scope.today)
    CentsListSection(header = stringResource(R.string.hh_contributions) + " · " + monthLabel(month)) {
        scope.space.members.forEach { (id, name) ->
            val position = remember(scope.ledger, id, month) { scope.ledger.contribution(id, month) }
            val missed = remember(scope.ledger, id, month) { scope.ledger.arrears(id, month) }
            val paid = remember(scope.ledger, id, month) { scope.ledger.deposited(id, month) }
            CentsListRow(
                name,
                subtitle =
                    if (position.monthly > 0) {
                        stringResource(R.string.hh_progress, displayEuros(paid), displayEuros(position.monthly))
                    } else {
                        null
                    },
                value =
                    when {
                        position.monthly == 0L && position.due == 0L -> displayEuros(paid)
                        position.credit > 0 -> stringResource(R.string.hh_credit, displayEuros(position.credit))
                        position.due > 0 -> stringResource(R.string.hh_due, displayEuros(position.due))
                        else -> stringResource(R.string.hh_even)
                    },
                leading = { CategoryBadge(name, colorOf(id)) },
            )
            missed.forEach { (late, cents) ->
                CentsListRow(
                    stringResource(R.string.hh_missed, monthLabel(late)),
                    value = displayEuros(cents),
                    valueColor = CentsTheme.colors.destructiveText,
                )
            }
            if (position.personalDebt != 0L) {
                CentsListRow(stringResource(R.string.hh_owed), value = displayEuros(position.personalDebt))
            }
        }
    }
}

@Composable
internal fun ReportRows(
    space: Space,
    now: YearMonth,
    current: JointAccount,
) {
    var offset by rememberSaveable { mutableStateOf(0L) }
    var only by rememberSaveable { mutableStateOf(false) }
    val month = now.plusMonths(offset)
    val ledger = space.household.ledger
    val report =
        remember(ledger, month, only, current.id) {
            // Limits are for the whole household, so one account alone is shown without them.
            if (only) {
                ledger.filter { it.accountId == current.id && it.kind != HouseKind.BUDGET }.report(month)
            } else {
                ledger.report(month)
            }
        }
    CentsListSection(header = stringResource(R.string.hh_spending)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = CentsDimens.spacingM, vertical = CentsDimens.spacingS),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(R.drawable.ic_chevron_left, stringResource(R.string.hh_previous), { offset-- })
            Note(monthLabel(month) + " · " + displayEuros(report.spent))
            RoundIconButton(
                R.drawable.ic_chevron_right,
                stringResource(R.string.hh_next),
                { offset++ },
                enabled =
                    offset < 0,
            )
        }
        if (space.household.accounts.size > 1) {
            Column(Modifier.padding(horizontal = CentsDimens.spacingM)) {
                Choices {
                    CentsChip(stringResource(R.string.hh_all_accounts), { only = false }, selected = !only)
                    CentsChip(current.name, { only = true }, selected = only)
                }
            }
        }
        (report.categories.keys + report.budgets.keys).forEach {
            LimitRow(
                space.categoryName(it).ifBlank { stringResource(R.string.hh_unfiled) },
                report.categories[it] ?: 0L,
                report.budgets[it] ?: 0L,
            )
        }
        if (report.groups.isNotEmpty()) {
            CentsListRow(stringResource(R.string.hh_groups), subtitle = stringResource(R.string.hh_groups_note))
            report.groups.forEach { (name, cents) -> CentsListRow(name, value = displayEuros(cents)) }
        }
    }
}

private const val PAGE_SIZE = 8

@Composable
private fun RecentRows(
    scope: HouseContext,
    vm: SharedViewModel,
) {
    var count by rememberSaveable { mutableStateOf(PAGE_SIZE) }
    var opened by remember { mutableStateOf<HouseEntry?>(null) }
    val rows = scope.account.rows
    val space = scope.space
    CentsListSection(header = stringResource(R.string.hh_history)) {
        rows.asReversed().take(count).forEach { row ->
            val label = stringResource(row.kind.label)
            val details =
                listOf(
                    label,
                    LocalDate.parse(row.date).medium(),
                    space.categoryName(row.category),
                    space.members[row.memberId].orEmpty(),
                    row.group,
                )
            val change = row.cashChange(scope.current.id)
            CentsListRow(
                title = row.name.ifBlank { label },
                subtitle =
                    details
                        .filter { it.isNotBlank() }
                        .drop(
                            if (row.name.isBlank()) 1 else 0,
                        ).joinToString(" · "),
                value = if (change != 0L) displayEuros(change, signed = true) else displayEuros(row.cents),
                valueColor = if (change > 0) CentsTheme.colors.positiveText else null,
                leading = { space.CategoryMark(row.category) },
                onClick = { opened = row },
            )
        }
        if (count < rows.size) CentsActionRow(stringResource(R.string.hh_more), { count += PAGE_SIZE })
    }
    opened?.let { EntrySheet(space, it, vm) { opened = null } }
}
