package io.github.anderescaray.cents.household

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.ui.components.BudgetBar
import io.github.anderescaray.cents.ui.components.CentsActionRow
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsCard
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.MoneyFormatter
import java.time.LocalDate
import java.time.YearMonth

internal fun euros(cents: Long) = MoneyFormatter.format(Money(cents, "EUR"))

@Composable
fun HouseholdPanel(
    household: Household,
    members: Map<String, String>,
    selfId: String,
    onUpdate: (Household) -> Unit,
) {
    val ledger = remember(household) { household.ledger }
    val accounts = remember(household) { household.accounts }
    var selected by rememberSaveable { mutableStateOf("") }
    val current = accounts.firstOrNull { it.id == selected } ?: accounts.firstOrNull()
    var open by rememberSaveable { mutableStateOf(false) }
    val today = LocalDate.now()
    CentsCard {
        CentsListRow(stringResource(R.string.hh_total), value = euros(household.balanceCents))
        accounts.forEach { account ->
            CentsListRow(
                title = account.name,
                value = euros(remember(ledger, account) { ledger.sumOf { it.cashChange(account.id) } }),
                selected = current == account,
                onClick = { selected = account.id },
            )
        }
        CentsActionRow(stringResource(if (open) R.string.hh_cancel else R.string.hh_open), { open = !open })
        if (open || current == null) {
            OpeningForm(today) {
                selected = it.accountId
                open = false
                onUpdate(household.append(it))
            }
        }
    }
    if (current != null) {
        key(current.id) {
            val summary = remember(ledger, current) { ledger.summary(current.id) }
            val scope = HouseContext(current, accounts, summary, members, selfId, today, household.categories)
            val submit: (HouseEntry) -> Unit = { onUpdate(household.append(it)) }
            CentsCard {
                CentsListRow(current.name, value = euros(summary.balance))
                PotRows(summary)
                HouseActions(scope, submit)
            }
            MemberRows(scope)
            ReportRows(ledger, YearMonth.from(today))
            RecentRows(scope, submit)
        }
    }
}

@Composable
private fun PotRows(summary: AccountSummary) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    if (summary.pots.isEmpty()) return
    CentsListRow(
        stringResource(R.string.hh_pots),
        value = euros(summary.balance - summary.free),
        showChevron = !expanded,
        onClick = { expanded = !expanded },
    )
    if (summary.free < 0) {
        CentsListRow(
            stringResource(R.string.hh_shortfall),
            value = euros(-summary.free),
            valueColor = CentsTheme.colors.destructiveText,
        )
    }
    if (expanded) {
        CentsListRow(stringResource(R.string.hh_free), value = euros(summary.free))
        summary.pots.values.forEach { pot -> LimitRow(pot.name, pot.saved, pot.target) }
    }
}

@Composable
private fun LimitRow(
    name: String,
    amount: Long,
    limit: Long,
    budget: Boolean = false,
) {
    val over = budget && limit > 0 && amount > limit
    val colors = CentsTheme.colors
    CentsListRow(
        title = name,
        subtitle = if (over) stringResource(R.string.hh_over, euros(amount - limit)) else null,
        value = if (limit > 0) stringResource(R.string.hh_progress, euros(amount), euros(limit)) else euros(amount),
    )
    if (limit > 0) {
        BudgetBar(
            fraction = (amount.toFloat() / limit).coerceIn(0f, 1f),
            color = if (over) colors.destructive else colors.accent,
            trackColor = colors.fill,
            markColor = colors.separator,
        )
    }
}

@Composable
private fun MemberRows(scope: HouseContext) {
    val month = YearMonth.from(scope.today)
    CentsCard {
        CentsListRow(stringResource(R.string.hh_contributions), value = month.toString())
        scope.members.forEach { (id, name) ->
            val position = remember(scope.account, id, month) { scope.account.rows.contribution(id, month) }
            CentsListRow(
                name,
                subtitle = stringResource(R.string.hh_rate, euros(position.monthly)),
                value =
                    when {
                        position.credit > 0 -> stringResource(R.string.hh_credit, euros(position.credit))
                        else -> stringResource(R.string.hh_due, euros(position.due))
                    },
            )
            if (position.previousDue > 0) {
                CentsListRow(stringResource(R.string.hh_prior), value = euros(position.previousDue))
            }
            if (position.personalDebt != 0L) {
                CentsListRow(stringResource(R.string.hh_owed), value = euros(position.personalDebt))
            }
        }
    }
}

@Composable
private fun ReportRows(
    ledger: List<HouseEntry>,
    current: YearMonth,
) {
    var offset by rememberSaveable { mutableStateOf(0L) }
    val month = current.plusMonths(offset)
    val report = remember(ledger, month) { ledger.report(month) }
    CentsCard {
        CentsListRow(stringResource(R.string.hh_spending), subtitle = month.toString(), value = euros(report.spent))
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            CentsChip(stringResource(R.string.hh_previous), { offset-- })
            if (offset < 0) CentsChip(stringResource(R.string.hh_next), { offset++ })
        }
        (report.categories.keys + report.budgets.keys).forEach {
            LimitRow(it, report.categories[it] ?: 0L, report.budgets[it] ?: 0L, budget = true)
        }
        if (report.groups.isNotEmpty()) {
            CentsListRow(stringResource(R.string.hh_groups))
            report.groups.forEach { (name, cents) -> CentsListRow(name, value = euros(cents)) }
        }
    }
}

private const val PAGE_SIZE = 8

@Composable
private fun RecentRows(
    scope: HouseContext,
    submit: (HouseEntry) -> Unit,
) {
    var count by rememberSaveable { mutableStateOf(PAGE_SIZE) }
    var removing by rememberSaveable { mutableStateOf("") }
    val rows = scope.account.rows
    CentsCard {
        CentsListRow(stringResource(R.string.hh_history))
        rows.asReversed().take(count).forEach { row ->
            val label = stringResource(row.kind.label)
            val details = listOfNotNull(row.date, row.category, scope.members[row.memberId], row.group)
            val canVoid = row.kind !in listOf(HouseKind.OPEN, HouseKind.POT, HouseKind.CLOSE_POT)
            CentsListRow(
                title = row.name.ifBlank { label },
                subtitle = (listOf(label) + details).filter(String::isNotBlank).distinct().joinToString(" · "),
                value = euros(row.cents),
                onClick =
                    if (canVoid) {
                        { removing = row.id }
                    } else {
                        null
                    },
            )
        }
        if (count < rows.size) CentsActionRow(stringResource(R.string.hh_more), { count += PAGE_SIZE })
    }
    if (removing.isNotBlank()) {
        CentsAlert(
            title = stringResource(R.string.hh_delete),
            message = stringResource(R.string.hh_delete_warning),
            confirmLabel = stringResource(R.string.hh_delete),
            onConfirm = {
                submit(HouseEntry(HouseKind.VOID, scope.current.id, 0L, scope.today.toString(), destination = removing))
                removing = ""
            },
            onDismiss = { removing = "" },
            destructive = true,
        )
    }
}
