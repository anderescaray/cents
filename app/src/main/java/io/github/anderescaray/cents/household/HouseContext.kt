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
import io.github.anderescaray.cents.ui.components.CentsActionRow
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsDatePicker
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.util.AmountEntry
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

internal data class HouseContext(
    val current: JointAccount,
    val accounts: List<JointAccount>,
    val account: AccountSummary,
    val members: Map<String, String>,
    val selfId: String,
    val today: LocalDate,
    val categories: List<String>,
)

private val cash = listOf(HouseKind.EXPENSE, HouseKind.INCOME, HouseKind.TRANSFER, HouseKind.BUDGET)
private val memberActions =
    listOf(
        HouseKind.DEPOSIT,
        HouseKind.ADVANCE,
        HouseKind.PLAN,
        HouseKind.REFUND,
        HouseKind.WAIVE,
        HouseKind.PERSONAL,
        HouseKind.REPAY,
    )
private val potActions = listOf(HouseKind.POT, HouseKind.RESERVE, HouseKind.RELEASE, HouseKind.CLOSE_POT)
private val sections =
    mapOf(
        R.string.hh_transaction to cash,
        R.string.hh_members to memberActions,
        R.string.hh_savings to potActions,
    )
private val categorized = setOf(HouseKind.ADVANCE, HouseKind.EXPENSE, HouseKind.BUDGET)

private val potRequired = setOf(HouseKind.RESERVE, HouseKind.RELEASE, HouseKind.CLOSE_POT)

@Composable
internal fun OpeningForm(
    today: LocalDate,
    submit: (HouseEntry) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var raw by rememberSaveable { mutableStateOf("") }
    CentsTextField(name, { name = it }, stringResource(R.string.hh_account_name))
    EuroField(raw, R.string.hh_opening) { raw = it }
    CentsButton(
        stringResource(R.string.hh_open),
        onClick = {
            val id = UUID.randomUUID().toString()
            submit(HouseEntry(HouseKind.OPEN, id, AmountEntry.toMinorUnits(raw), today.toString(), name.trim()))
        },
        enabled = name.isNotBlank(),
    )
}

@Composable
private fun EuroField(
    raw: String,
    hint: Int,
    update: (String) -> Unit,
) {
    CentsTextField(
        AmountEntry.toTypedText(raw),
        { update(AmountEntry.sanitize(it)) },
        stringResource(hint),
        numeric = true,
    )
}

@Composable
internal fun HouseActions(
    scope: HouseContext,
    submit: (HouseEntry) -> Unit,
) {
    var kind by rememberSaveable { mutableStateOf<HouseKind?>(null) }
    val action = kind
    if (action == null) {
        sections.forEach { (label, actions) ->
            CentsActionRow(stringResource(label), { kind = actions.first() })
        }
    } else {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            sections.values.first { action in it }.forEach { item ->
                CentsChip(stringResource(item.label), { kind = item }, selected = item == action)
            }
        }
        key(action) {
            OperationForm(scope, action) {
                submit(it)
                kind = null
            }
        }
        CentsActionRow(stringResource(R.string.hh_cancel), { kind = null })
    }
}

@Composable
private fun OperationForm(
    scope: HouseContext,
    kind: HouseKind,
    submit: (HouseEntry) -> Unit,
) {
    val alternatives = scope.accounts.filter { it != scope.current }
    if (kind == HouseKind.TRANSFER && alternatives.isEmpty()) {
        CentsListRow(stringResource(R.string.hh_need_account))
        return
    }
    if (kind in potRequired && scope.account.pots.isEmpty()) {
        CentsListRow(stringResource(R.string.hh_need_pot))
        return
    }
    val extra = EntryOptions(scope, kind, alternatives)
    val limit = LimitHint(scope, extra)
    var raw by rememberSaveable { mutableStateOf("") }
    if (kind != HouseKind.CLOSE_POT) {
        EuroField(raw, if (kind == HouseKind.POT) R.string.hh_target else R.string.hh_amount) { raw = it }
    }
    val amount = AmountEntry.toMinorUnits(raw)
    val valid = validAmount(kind, raw, extra, amount)
    val complete = kind !in categorized || extra.category.isNotBlank()
    SaveEntry(extra.copy(cents = amount), valid && complete && amount <= limit, submit)
}

@Composable
private fun SaveEntry(
    entry: HouseEntry,
    enabled: Boolean,
    submit: (HouseEntry) -> Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    val close = entry.kind == HouseKind.CLOSE_POT
    CentsButton(
        stringResource(R.string.hh_save),
        onClick = { if (close) confirm = true else submit(entry) },
        enabled = enabled,
    )
    if (confirm) {
        CentsAlert(
            stringResource(R.string.hh_close_pot),
            stringResource(R.string.hh_close_notice),
            stringResource(R.string.hh_close_pot),
            { submit(entry) },
            { confirm = false },
        )
    }
}

@Composable
private fun EntryOptions(
    scope: HouseContext,
    kind: HouseKind,
    alternatives: List<JointAccount>,
): HouseEntry {
    var name by rememberSaveable { mutableStateOf("") }
    val date = if (kind in potActions) scope.today.toString() else EntryDate(scope.today)
    val member =
        if (kind in memberActions) {
            Pick(scope.members, scope.selfId, R.string.hh_payer)
        } else {
            ""
        }
    val destination =
        if (kind == HouseKind.TRANSFER) {
            Pick(alternatives.associate { it.id to it.name }, alternatives.first().id, R.string.hh_choose_account)
        } else {
            ""
        }
    val fields = CategoryAndGroup(kind, scope)
    val pot = PotChoice(kind, scope)
    if (kind in listOf(HouseKind.EXPENSE, HouseKind.INCOME, HouseKind.ADVANCE, HouseKind.POT)) {
        val hint = if (kind == HouseKind.POT) R.string.hh_name else R.string.hh_optional
        CentsTextField(name, { name = it }, stringResource(hint))
    }
    return HouseEntry(
        kind,
        scope.current.id,
        0,
        date,
        name.trim(),
        member,
        fields.first,
        fields.second,
        pot,
        destination,
    )
}

@Composable
private fun CategoryAndGroup(
    kind: HouseKind,
    scope: HouseContext,
): Pair<String, String> {
    var category by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf("") }
    if (kind in categorized) {
        CentsTextField(category, { category = it }, stringResource(R.string.hh_category))
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            scope.categories.forEach { CentsChip(it, { category = it }, selected = category == it) }
        }
        if (kind != HouseKind.BUDGET) {
            CentsTextField(group, { group = it }, stringResource(R.string.hh_group))
        }
    }
    return category.trim() to group.trim()
}

@Composable
private fun PotChoice(
    kind: HouseKind,
    scope: HouseContext,
): String {
    val pots = scope.account.pots.mapValues { it.value.name }
    return when {
        kind == HouseKind.POT -> {
            rememberSaveable { UUID.randomUUID().toString() }
        }

        kind in potRequired -> {
            Pick(pots, pots.keys.first(), R.string.hh_pots)
        }

        kind == HouseKind.EXPENSE && pots.isNotEmpty() -> {
            Pick(mapOf("" to stringResource(R.string.hh_none)) + pots, "", R.string.hh_pots)
        }

        else -> {
            ""
        }
    }
}

@Composable
private fun Pick(
    options: Map<String, String>,
    initial: String,
    title: Int,
): String {
    var selected by rememberSaveable { mutableStateOf(initial) }
    val active = selected.takeIf { it in options } ?: options.keys.firstOrNull().orEmpty()
    CentsListRow(stringResource(title))
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        options.forEach { (id, name) ->
            CentsChip(name, { selected = id }, selected = active == id)
        }
    }
    return active
}

@Composable
private fun EntryDate(today: LocalDate): String {
    var date by rememberSaveable { mutableStateOf(today.toString()) }
    var picker by rememberSaveable { mutableStateOf(false) }
    CentsListRow(stringResource(R.string.hh_date), value = date, onClick = { picker = true })
    if (picker) {
        CentsDatePicker(
            LocalDate.parse(date),
            today,
            onSelect = {
                if (!it.isAfter(today)) date = it.toString()
                picker = false
            },
            onDismiss = { picker = false },
        )
    }
    return date
}

@Composable
private fun LimitHint(
    scope: HouseContext,
    entry: HouseEntry,
): Long {
    val status =
        remember(scope.account, entry.memberId, scope.today) {
            scope.account.rows.contribution(entry.memberId, YearMonth.from(scope.today))
        }
    val max =
        when (entry.kind) {
            HouseKind.REFUND -> status.credit
            HouseKind.WAIVE -> status.due
            HouseKind.REPAY -> status.personalDebt
            HouseKind.RESERVE -> scope.account.free
            HouseKind.RELEASE, HouseKind.EXPENSE -> scope.account.pots[entry.pot]?.saved ?: Long.MAX_VALUE
            else -> Long.MAX_VALUE
        }.coerceAtLeast(0)
    if (entry.kind in listOf(HouseKind.PLAN, HouseKind.BUDGET)) {
        CentsListRow(stringResource(R.string.hh_zero))
    }
    if (max != Long.MAX_VALUE) CentsListRow(stringResource(R.string.hh_available, euros(max)))
    return max
}
