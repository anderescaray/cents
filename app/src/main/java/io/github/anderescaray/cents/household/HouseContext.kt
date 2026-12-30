package io.github.anderescaray.cents.household

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Frequency
import io.github.anderescaray.cents.shared.AmountField
import io.github.anderescaray.cents.shared.Booking
import io.github.anderescaray.cents.shared.BookingPicker
import io.github.anderescaray.cents.shared.CategoryField
import io.github.anderescaray.cents.shared.Choices
import io.github.anderescaray.cents.shared.DateChip
import io.github.anderescaray.cents.shared.Form
import io.github.anderescaray.cents.shared.IconChip
import io.github.anderescaray.cents.shared.Note
import io.github.anderescaray.cents.shared.RepeatChip
import io.github.anderescaray.cents.shared.SharedViewModel
import io.github.anderescaray.cents.shared.Space
import io.github.anderescaray.cents.shared.euros
import io.github.anderescaray.cents.shared.newId
import io.github.anderescaray.cents.ui.components.CentsActionRow
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.util.AmountEntry
import java.time.LocalDate
import java.time.YearMonth

/** One joint account, and everything a form about it has to know. */
internal data class HouseContext(
    val space: Space,
    val current: JointAccount,
    val account: AccountSummary,
    val selfId: String,
    val today: LocalDate,
) {
    val ledger get() = space.household.ledger

    /** Everybody in it, and whoever left with something still to settle with the account. */
    val people: Map<String, String> by lazy {
        val month = YearMonth.from(today)
        space.members.filterKeys { id ->
            id in space.present || ledger.contribution(id, month).run { due > 0 || credit > 0 || personalDebt > 0 }
        }
    }
    val others get() = space.household.accounts.filter { it != current }
}

/** What was typed: the movement, where it goes in the owner's own books, and whether it repeats. */
internal data class HouseDraft(
    val entry: HouseEntry,
    val booking: Booking = Booking.None,
    val repeats: Frequency? = null,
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
    listOf(
        R.string.hh_transaction to cash,
        R.string.hh_members to memberActions,
        R.string.hh_savings to potActions,
    )
private val categorized = setOf(HouseKind.ADVANCE, HouseKind.EXPENSE, HouseKind.BUDGET)
private val potRequired = setOf(HouseKind.RESERVE, HouseKind.RELEASE, HouseKind.CLOSE_POT)
private val named = setOf(HouseKind.EXPENSE, HouseKind.INCOME, HouseKind.ADVANCE, HouseKind.POT, HouseKind.PERSONAL)

/** What moves money of the owner's own as well, when the member is the owner. */
private val booked = setOf(HouseKind.DEPOSIT, HouseKind.REFUND, HouseKind.REPAY)

@Composable
internal fun OpeningForm(
    today: LocalDate,
    close: () -> Unit,
    submit: (HouseEntry) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var icon by remember { mutableStateOf("") }
    var raw by remember { mutableStateOf("") }
    Form(stringResource(R.string.hh_open), close) {
        CentsTextField(name, { name = it }, stringResource(R.string.hh_account_name))
        AmountField(raw, { raw = it }, stringResource(R.string.hh_opening))
        IconChip(icon) { icon = it }
        CentsButton(
            stringResource(R.string.hh_open),
            onClick = {
                val cents = AmountEntry.toMinorUnits(raw)
                submit(HouseEntry(HouseKind.OPEN, newId(), cents, today.toString(), name.trim(), emoji = icon))
                close()
            },
            enabled = name.isNotBlank(),
        )
    }
}

@Composable
internal fun HouseActions(
    scope: HouseContext,
    vm: SharedViewModel,
    submit: (HouseDraft) -> Unit,
) {
    var chosen by remember { mutableStateOf<HouseKind?>(null) }
    var more by remember { mutableStateOf(false) }
    CentsActionRow(stringResource(R.string.sh_expense), { chosen = HouseKind.EXPENSE }, showSeparator = true)
    CentsActionRow(stringResource(R.string.hh_deposit), { chosen = HouseKind.DEPOSIT }, showSeparator = true)
    CentsActionRow(stringResource(R.string.sh_editor_more), { more = !more }, showSeparator = more)
    if (more) {
        sections.forEach { (label, actions) ->
            CentsActionRow(stringResource(label), { chosen = actions.first() }, showSeparator = actions != potActions)
        }
    }
    val kind = chosen ?: return
    val section = sections.first { kind in it.second }
    Form(stringResource(section.first), { chosen = null }) {
        Choices {
            section.second.forEach { item ->
                CentsChip(stringResource(item.label), { chosen = item }, selected = item == kind)
            }
        }
        key(kind) {
            OperationForm(scope, kind, vm) {
                submit(it)
                chosen = null
            }
        }
    }
}

/** What has to exist first, when it does not. */
private fun HouseContext.missing(kind: HouseKind): Int? =
    when {
        kind == HouseKind.TRANSFER && others.isEmpty() -> R.string.hh_need_account
        kind in potRequired && account.pots.isEmpty() -> R.string.hh_need_pot
        else -> null
    }

/** Whether everything the kind needs was given. */
private fun HouseEntry.complete(
    raw: String,
    limit: Long,
): Boolean =
    validAmount(kind, raw, this, cents) && cents <= limit &&
        // A limit is for one category. Anything spent can wait for its own.
        (kind != HouseKind.BUDGET || category.isNotBlank())

@Composable
private fun OperationForm(
    scope: HouseContext,
    kind: HouseKind,
    vm: SharedViewModel,
    submit: (HouseDraft) -> Unit,
) {
    scope.missing(kind)?.let {
        Note(stringResource(it))
        return
    }
    var raw by remember { mutableStateOf("") }
    var booking by remember { mutableStateOf<Booking>(Booking.None) }
    var chosenRhythm by remember { mutableStateOf<Frequency?>(null) }
    if (kind != HouseKind.CLOSE_POT) {
        val hint = if (kind == HouseKind.POT) R.string.hh_target else R.string.hh_amount
        AmountField(raw, { raw = it }, stringResource(hint))
    }
    val entry = entryOptions(scope, kind).copy(cents = AmountEntry.toMinorUnits(raw))
    val repeatable = kind == HouseKind.EXPENSE && entry.pot.isBlank()
    if (repeatable) Choices { RepeatChip(chosenRhythm) { chosenRhythm = it } }
    val repeats = chosenRhythm.takeIf { repeatable }
    val limit = limitFor(scope, entry)
    if (limit != Long.MAX_VALUE) Note(stringResource(R.string.hh_available, euros(limit)))
    if (kind == HouseKind.PLAN || kind == HouseKind.BUDGET) Note(stringResource(R.string.hh_zero))
    val own = kind in booked && entry.memberId == scope.selfId
    if (own) {
        val day = LocalDate.parse(entry.date)
        BookingPicker(
            vm,
            entry.cents,
            paying = kind != HouseKind.REFUND,
            day,
            booking,
        ) { picked, _ -> booking = picked }
    }
    val label = stringResource(kind.label)
    val note = "$label · ${scope.space.name}"
    SaveEntry(kind, entry.complete(raw, limit)) {
        val named = (booking as? Booking.Record)?.copy(note = note) ?: booking
        // What comes round is listed by its name.
        val called = if (repeats == null) entry.name else entry.name.ifBlank { entry.category.ifBlank { label } }
        submit(HouseDraft(entry.copy(name = called), if (own) named else Booking.None, repeats))
    }
}

@Composable
private fun SaveEntry(
    kind: HouseKind,
    enabled: Boolean,
    submit: () -> Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    CentsButton(
        stringResource(R.string.hh_save),
        onClick = { if (kind == HouseKind.CLOSE_POT) confirm = true else submit() },
        enabled = enabled,
    )
    if (confirm) {
        CentsAlert(
            stringResource(R.string.hh_close_pot),
            stringResource(R.string.hh_close_notice),
            stringResource(R.string.hh_close_pot),
            submit,
            { confirm = false },
            stringResource(R.string.hh_cancel),
        )
    }
}

@Composable
private fun entryOptions(
    scope: HouseContext,
    kind: HouseKind,
): HouseEntry {
    var name by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var group by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(scope.today) }
    if (kind in named) {
        val hint = if (kind == HouseKind.POT) R.string.hh_name else R.string.hh_optional
        CentsTextField(name, { name = it }, stringResource(hint))
    }
    val member = if (kind in memberActions) pick(scope.people, scope.selfId, R.string.hh_payer) else ""
    val destination =
        if (kind == HouseKind.TRANSFER) {
            pick(scope.others.associate { it.id to it.name }, scope.others.first().id, R.string.hh_choose_account)
        } else {
            ""
        }
    if (kind in categorized) CategoryField(scope.space, category) { category = it }
    if (kind == HouseKind.EXPENSE || kind == HouseKind.ADVANCE) {
        CentsTextField(group, { group = it }, stringResource(R.string.hh_group))
    }
    val pot = potChoice(kind, scope)
    if (kind !in potActions) {
        if (kind == HouseKind.PLAN) Note(stringResource(R.string.hh_plan_day))
        Choices { DateChip(date) { date = it } }
    }
    return HouseEntry(
        kind = kind,
        accountId = scope.current.id,
        cents = 0,
        date = date.toString(),
        name = name.trim(),
        memberId = member,
        category = category.trim(),
        group = group.trim(),
        pot = pot,
        destination = destination,
        by = scope.selfId,
    )
}

@Composable
private fun potChoice(
    kind: HouseKind,
    scope: HouseContext,
): String {
    val pots = scope.account.pots.mapValues { it.value.name }
    val fresh = remember { newId() }
    return when {
        kind == HouseKind.POT -> {
            fresh
        }

        kind in potRequired -> {
            pick(pots, pots.keys.first(), R.string.hh_pots)
        }

        kind == HouseKind.EXPENSE && pots.isNotEmpty() -> {
            pick(mapOf("" to stringResource(R.string.hh_none)) + pots, "", R.string.hh_pots)
        }

        else -> {
            ""
        }
    }
}

@Composable
private fun pick(
    options: Map<String, String>,
    initial: String,
    title: Int,
): String {
    var selected by remember { mutableStateOf(initial) }
    val active = selected.takeIf { it in options } ?: options.keys.firstOrNull().orEmpty()
    Note(stringResource(title))
    Choices {
        options.forEach { (id, name) -> CentsChip(name, { selected = id }, selected = active == id) }
    }
    return active
}

/** The most that makes sense: what is owed, what is in the pot, or what is free. */
internal fun limitFor(
    scope: HouseContext,
    entry: HouseEntry,
): Long {
    val status = scope.ledger.contribution(entry.memberId, YearMonth.from(scope.today))
    return when (entry.kind) {
        HouseKind.REFUND -> status.credit
        HouseKind.WAIVE -> status.due
        HouseKind.REPAY -> status.personalDebt
        HouseKind.RESERVE -> scope.account.free
        HouseKind.RELEASE, HouseKind.EXPENSE -> scope.account.pots[entry.pot]?.saved ?: Long.MAX_VALUE
        else -> Long.MAX_VALUE
    }.coerceAtLeast(0)
}
