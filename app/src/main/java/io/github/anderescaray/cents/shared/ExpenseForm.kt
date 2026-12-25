package io.github.anderescaray.cents.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Frequency
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsPickerSheet
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.components.PickerChoice
import io.github.anderescaray.cents.ui.feature.recurring.frequencyLabel
import io.github.anderescaray.cents.ui.util.AmountEntry
import java.time.LocalDate

/** Everything the form holds while it is being typed. */
private data class Typing(
    val title: String,
    val amount: String,
    val category: String,
    val payer: String,
    val date: LocalDate,
    val refund: Boolean,
    val split: Split,
    val repeats: Frequency? = null,
    val booking: Booking = Booking.None,
) {
    val total: Long get() = AmountEntry.toMinorUnits(amount)
    val shares: Map<String, Long> get() = split.shares(total)
    val complete: Boolean get() = total > 0 && shares.values.sum() == total && title.isNotBlank()

    fun expense(
        previous: SharedExpense?,
        self: String,
        id: String,
    ) = (previous ?: SharedExpense(id, title, total, payer, shares, by = self)).copy(
        title = title.trim(),
        cents = total,
        payer = payer,
        shares = shares,
        category = category.trim(),
        date = date.toString(),
        refund = refund,
    )
}

private fun Space.typing(self: String) =
    Typing("", "", "", self, LocalDate.now(), refund = false, Split(members.keys, exact = false, emptyMap()))

private fun Space.typing(expense: SharedExpense) =
    Typing(
        title = expense.title,
        amount = AmountEntry.fromMinorUnits(expense.cents),
        category = categoryName(expense.category),
        payer = expense.payer,
        date = expense.day,
        refund = expense.refund,
        split =
            Split(
                people = expense.shares.keys,
                exact = expense.usesExactShares(),
                typed = expense.shares.mapValues { AmountEntry.fromMinorUnits(it.value) },
            ),
    )

/**
 * A purchase and how it is shared out. [previous] is one to change, or a draft made from a movement;
 * with [paid] the owner's own bank says what was paid and by whom, and neither can be typed over.
 *
 * [save] is asked to write it and to call [close] once it is written: the form never closes itself
 * on saving, so that nothing typed is lost when it fails.
 */
@Composable
internal fun ExpenseForm(
    space: Space,
    self: String,
    vm: SharedViewModel,
    close: () -> Unit,
    previous: SharedExpense? = null,
    paid: Boolean = false,
    save: (ExpenseDraft) -> Unit,
) {
    var now by remember { mutableStateOf(previous?.let(space::typing) ?: space.typing(self)) }
    // A new expense the owner paid is the only one with a movement of theirs still to be found.
    val saving by vm.saving.collectAsStateWithLifecycle()
    val id = remember { newId() }
    val books = vm.takeIf { previous == null && now.payer == self && !now.refund && now.repeats == null }
    Form(stringResource(if (previous == null || paid) R.string.sh_expense else R.string.sh_edit_expense), close) {
        if (paid) {
            Heading(euros(now.total))
        } else {
            AmountField(now.amount, { now = now.copy(amount = it) }, stringResource(R.string.sh_amount))
        }
        CentsTextField(
            now.title,
            { now = now.copy(title = it) },
            stringResource(R.string.sh_title),
            Modifier.testTag(EXPENSE_TITLE_TAG),
        )
        CategoryField(space, now.category) { now = now.copy(category = it) }
        if (!paid) Circumstances(space, now, previous == null) { now = it }
        SplitEditor(space, now.split, now.total) { now = now.copy(split = it) }
        Note(stringResource(R.string.sh_share, euros(now.shares[self] ?: 0L)))
        if (books != null) {
            BookingPicker(books, now.total, paying = true, now.date, now.booking, withCategory = true) {
                now = now.copy(booking = it)
            }
        }
        CentsButton(
            text = stringResource(R.string.sh_save),
            enabled = now.complete && !saving,
            onClick = {
                val expense = now.expense(previous, self, id)
                val booking = if (books == null) Booking.None else now.booking.named(expense.title)
                save(ExpenseDraft(expense, booking, now.repeats.takeIf { !now.refund }))
            },
        )
    }
}

private fun Booking.named(title: String) = if (this is Booking.Record) copy(note = title) else this

/** Who paid and when, and whether it is a refund or comes round again. */
@Composable
private fun Circumstances(
    space: Space,
    now: Typing,
    fresh: Boolean,
    onChange: (Typing) -> Unit,
) {
    Payer(space, now.payer) { onChange(now.copy(payer = it)) }
    Choices {
        DateChip(now.date) { onChange(now.copy(date = it)) }
        CentsChip(
            stringResource(R.string.sh_refund),
            { onChange(now.copy(refund = !now.refund, repeats = null)) },
            selected = now.refund,
        )
        if (fresh && !now.refund) RepeatChip(now.repeats) { onChange(now.copy(repeats = it)) }
    }
}

@Composable
private fun Payer(
    space: Space,
    payer: String,
    onChange: (String) -> Unit,
) {
    Note(stringResource(R.string.sh_payer))
    Choices {
        space.members.forEach { (id, name) ->
            CentsChip(name, { onChange(id) }, selected = id == payer, colorArgb = colorOf(id))
        }
    }
}

@Composable
internal fun RepeatChip(
    value: Frequency?,
    onChange: (Frequency?) -> Unit,
) {
    var choosing by remember { mutableStateOf(false) }
    val label = value?.let { frequencyLabel(it, null) } ?: stringResource(R.string.sh_repeat)
    CentsChip(label, { choosing = true }, selected = value != null)
    if (choosing) {
        val once = stringResource(R.string.sh_repeat_never)
        CentsPickerSheet(
            title = stringResource(R.string.sh_repeat),
            choices =
                listOf(PickerChoice(-1L, once)) +
                    calendar.map { PickerChoice(it.ordinal.toLong(), frequencyLabel(it, null)) },
            selectedId = value?.ordinal?.toLong() ?: -1L,
            onChoose = { id ->
                onChange(calendar.find { it.ordinal.toLong() == id })
                choosing = false
            },
            onDismiss = { choosing = false },
        )
    }
}

/** Every rhythm but the one that needs a number of days typed. */
private val calendar = Frequency.entries - Frequency.EVERY_N_DAYS

@Composable
private fun SplitEditor(
    space: Space,
    split: Split,
    total: Long,
    onChange: (Split) -> Unit,
) {
    val shares = split.shares(total)
    Options(listOf(R.string.sh_equal, R.string.sh_exact), if (split.exact) 1 else 0) {
        onChange(split.copy(exact = it == 1))
    }
    Choices {
        space.members.forEach { (id, name) ->
            val active = id in split.people
            val share = shares[id]?.takeIf { active && !split.exact && total > 0 }
            CentsChip(
                label = if (share == null) name else stringResource(R.string.sh_person_amount, name, euros(share)),
                onClick = { onChange(split.copy(people = if (active) split.people - id else split.people + id)) },
                selected = active,
                colorArgb = colorOf(id),
            )
        }
    }
    if (split.exact) {
        split.people.forEach { id ->
            AmountField(
                split.typed[id].orEmpty(),
                { onChange(split.copy(typed = split.typed + (id to it))) },
                space.members[id].orEmpty(),
            )
        }
        Note(stringResource(R.string.sh_remaining, euros(total - shares.values.sum())))
    }
}

internal const val EXPENSE_TITLE_TAG = "sharedExpenseTitle"
