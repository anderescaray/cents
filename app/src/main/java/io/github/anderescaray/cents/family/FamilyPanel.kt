package io.github.anderescaray.cents.family

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.shared.Choices
import io.github.anderescaray.cents.shared.Form
import io.github.anderescaray.cents.shared.Note
import io.github.anderescaray.cents.shared.SharedViewModel
import io.github.anderescaray.cents.shared.Space
import io.github.anderescaray.cents.shared.SwitchRow
import io.github.anderescaray.cents.shared.colorOf
import io.github.anderescaray.cents.shared.displayEuros
import io.github.anderescaray.cents.sharedsync.Peer
import io.github.anderescaray.cents.ui.components.CategoryBadge
import io.github.anderescaray.cents.ui.components.CentsActionRow
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.RoundIconButton
import io.github.anderescaray.cents.ui.feature.budgets.monthLabel
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.medium
import java.time.LocalDate
import java.time.YearMonth

/**
 * Who in the household may see whose own finances. Nobody, until the person they belong to says
 * so here, for one reader at a time.
 */
@Composable
internal fun FamilyPanel(
    space: Space,
    selfId: String,
    vm: SharedViewModel,
) {
    val views by remember(space.id) { vm.family.observe(space.id) }.collectAsStateWithLifecycle(Views())
    var asking by remember { mutableStateOf<String?>(null) }
    var reading by rememberSaveable { mutableStateOf<String?>(null) }
    var together by rememberSaveable { mutableStateOf(false) }
    val others =
        space.local.peers
            .filter { it.person != selfId }
            .groupBy { it.person }
    if (others.isEmpty()) return
    CentsListSection(header = stringResource(R.string.fam_title), footer = stringResource(R.string.fam_note)) {
        others.forEach { (person, phones) ->
            val name = space.members[person].orEmpty()
            val report = phones.firstNotNullOfOrNull { views.shown[it.user] }?.report
            if (report != null) {
                CentsListRow(
                    name,
                    subtitle = stringResource(R.string.fam_shows_you),
                    value = displayEuros(report.total),
                    leading = { CategoryBadge(name, colorOf(person)) },
                    showChevron = true,
                    onClick = { reading = person },
                )
            }
            SwitchRow(stringResource(R.string.fam_show_to, name), phones.any { it.user in views.readers }) { on ->
                if (on) {
                    asking = person
                } else {
                    vm.withFamily { phones.forEach { revoke(space.id, space.local.user, it.user) } }
                }
            }
        }
        if (views.shown.isNotEmpty()) {
            CentsActionRow(stringResource(R.string.fam_together), { together = true })
        }
    }
    asking?.let { person -> Consent(space, selfId, person, others.getValue(person), vm) { asking = null } }
    reading?.let { person ->
        val writer = others[person].orEmpty().firstOrNull { it.user in views.shown }?.user
        // Taken back while it was open: there is nothing left to look at.
        LaunchedEffect(writer) { if (writer == null) reading = null }
        if (writer != null) {
            ReportSheet(views.shown.getValue(writer).report, { reading = null }) {
                reading = null
                vm.withFamily { stopSeeing(space.id, space.local.user, writer) }
            }
        }
    }
    if (together) FamilySheet(space, selfId, views, vm) { together = false }
}

/** Says exactly what will be seen before any of it is. */
@Composable
private fun Consent(
    space: Space,
    selfId: String,
    person: String,
    phones: List<Peer>,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    val name = space.members[person].orEmpty()
    CentsAlert(
        title = stringResource(R.string.fam_show_to, name),
        message = stringResource(R.string.fam_consent, name),
        confirmLabel = stringResource(R.string.fam_share),
        onConfirm = {
            close()
            vm.withFamily {
                phones.forEach { grant(space.id, it, space.local.user, space.members[selfId].orEmpty()) }
            }
        },
        onDismiss = close,
        dismissLabel = stringResource(R.string.sh_close),
    )
}

@Composable
private fun MonthSwitch(
    month: YearMonth,
    onChange: (YearMonth) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIconButton(
            R.drawable.ic_chevron_left,
            stringResource(R.string.hh_previous),
            { onChange(month.minusMonths(1)) },
        )
        Note(monthLabel(month))
        RoundIconButton(
            R.drawable.ic_chevron_right,
            stringResource(R.string.hh_next),
            { onChange(month.plusMonths(1)) },
            enabled = month < YearMonth.now(),
        )
    }
}

/** Somebody else's finances. There is nothing here to change them with. */
@Composable
private fun ReportSheet(
    report: FamilyReport,
    close: () -> Unit,
    stop: () -> Unit,
) {
    var month by remember { mutableStateOf(YearMonth.now()) }
    var all by remember(month) { mutableStateOf(false) }
    val movements = remember(report, month) { report.of(month) }
    Form(report.name, close) {
        Note(stringResource(R.string.fam_read_only))
        CentsListSection {
            CentsListRow(stringResource(R.string.fam_total), value = displayEuros(report.total), showSeparator = false)
        }
        Figures(R.string.fam_accounts, report.accounts)
        Figures(R.string.fam_investments, report.investments)
        MonthSwitch(month) { month = it }
        InAndOut(report.income(month), report.expenses(month))
        Figures(R.string.fam_spending, report.categories(month))
        Figures(R.string.fam_budgets, report.budgets)
        Figures(R.string.fam_recurring, report.recurring)
        if (movements.isNotEmpty()) {
            CentsListSection(header = stringResource(R.string.fam_movements)) {
                movements.take(if (all) movements.size else PAGE).forEach { row ->
                    CentsListRow(
                        row.category.ifBlank { stringResource(R.string.transactions_uncategorized) },
                        subtitle = "${LocalDate.parse(row.date).medium()} · ${row.account}",
                        value = displayEuros(row.cents, signed = true),
                        valueColor = if (row.cents > 0) CentsTheme.colors.positiveText else null,
                        leading = {
                            CategoryBadge(
                                row.category.ifBlank { null },
                                colorOf(row.category),
                                emoji = row.emoji.ifBlank { null },
                            )
                        },
                    )
                }
                if (!all && movements.size > PAGE) CentsActionRow(stringResource(R.string.hh_more), { all = true })
            }
        }
        CentsActionRow(stringResource(R.string.fam_stop), stop, destructive = true)
    }
}

private const val PAGE = 20

@Composable
private fun InAndOut(
    income: Long,
    expenses: Long,
) {
    CentsListSection {
        CentsListRow(
            stringResource(R.string.summary_income),
            value = displayEuros(income),
            valueColor = CentsTheme.colors.positiveText,
        )
        CentsListRow(stringResource(R.string.summary_expenses), value = displayEuros(expenses), showSeparator = false)
    }
}

@Composable
private fun Figures(
    title: Int,
    figures: List<Figure>,
) {
    if (figures.isEmpty()) return
    CentsListSection(header = stringResource(title)) {
        figures.forEachIndexed { index, figure ->
            CentsListRow(
                figure.label.ifBlank { stringResource(R.string.transactions_uncategorized) },
                value = displayEuros(figure.cents),
                leading = {
                    CategoryBadge(
                        figure.label.ifBlank { null },
                        colorOf(figure.label),
                        emoji = figure.emoji.ifBlank { null },
                    )
                },
                showSeparator = index != figures.lastIndex,
            )
        }
    }
}

/** The household as one: the joint accounts once, and everybody who shares theirs on top. */
@Composable
private fun FamilySheet(
    space: Space,
    selfId: String,
    views: Views,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    val own by produceState<FamilyReport?>(null, space.id) { value = vm.family.own(space.members[selfId].orEmpty()) }
    var month by remember { mutableStateOf(YearMonth.now()) }
    // Two phones of one person show the same finances, and are one person's.
    val shown =
        remember(views, space.local.peers) {
            views.shown.entries
                .distinctBy { (writer, _) ->
                    space.local.peers
                        .find { it.user == writer }
                        ?.person ?: writer
                }.map { it.value.report }
        }
    Form(stringResource(R.string.fam_together), close) {
        val reports = shown + listOfNotNull(own)
        val totals = remember(space.household, reports, month) { consolidate(space.household, reports, month) }
        Note(stringResource(R.string.fam_together_note))
        Choices { reports.forEach { CentsChip(it.name, {}, colorArgb = colorOf(it.name)) } }
        CentsListSection {
            CentsListRow(stringResource(R.string.fam_total), value = displayEuros(totals.worth))
            CentsListRow(
                stringResource(R.string.fam_joint),
                value = displayEuros(space.household.balanceCents),
                showSeparator = false,
            )
        }
        MonthSwitch(month) { month = it }
        InAndOut(totals.income, totals.expenses)
    }
}
