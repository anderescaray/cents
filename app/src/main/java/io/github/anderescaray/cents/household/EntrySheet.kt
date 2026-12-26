package io.github.anderescaray.cents.household

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.shared.AmountField
import io.github.anderescaray.cents.shared.CategoryField
import io.github.anderescaray.cents.shared.Choices
import io.github.anderescaray.cents.shared.DateChip
import io.github.anderescaray.cents.shared.Form
import io.github.anderescaray.cents.shared.Heading
import io.github.anderescaray.cents.shared.Note
import io.github.anderescaray.cents.shared.SharedViewModel
import io.github.anderescaray.cents.shared.Space
import io.github.anderescaray.cents.shared.euros
import io.github.anderescaray.cents.ui.components.CentsActionRow
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.util.AmountEntry
import java.time.LocalDate

/** Kinds that hold an account or a pot up, and that nothing may be taken from under. */
private val fixed = setOf(HouseKind.OPEN, HouseKind.POT, HouseKind.CLOSE_POT)
private val filed = setOf(HouseKind.EXPENSE, HouseKind.ADVANCE)

/** What the bank said, and what is tied to somebody's own movement, is not for typing over. */
private val HouseEntry.typedByHand get() =
    kind == HouseKind.OPEN || (source.isBlank() && kind !in fixed && memberId.isBlank())

/** One joint movement: what it was, its category, and taking it away. Filing it files it for everyone. */
@Composable
internal fun EntrySheet(
    space: Space,
    entry: HouseEntry,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    var name by remember { mutableStateOf(entry.name) }
    var category by remember { mutableStateOf(space.categoryName(entry.category)) }
    var date by remember { mutableStateOf(LocalDate.parse(entry.date)) }
    var raw by remember { mutableStateOf(AmountEntry.fromMinorUnits(entry.cents)) }
    var deleting by remember { mutableStateOf(false) }
    val typed = entry.typedByHand
    val twins =
        space.household.combined
            .filterValues { it.id == entry.id }
            .keys
    Form(stringResource(entry.kind.label), close) {
        if (typed) AmountField(raw, { raw = it }, stringResource(R.string.hh_amount)) else Heading(euros(entry.cents))
        CentsTextField(name, { name = it }, stringResource(R.string.hh_optional))
        if (entry.kind in filed) CategoryField(space, category) { category = it }
        if (entry.kind !in fixed) Choices { DateChip(date) { date = it } }
        space.local.heard[entry.id]?.let { Note(it) }
        space.members[entry.by]?.let { Note(stringResource(R.string.hh_by, it)) }
        val cents = AmountEntry.toMinorUnits(raw)
        CentsButton(stringResource(R.string.hh_save), {
            val next =
                entry.copy(
                    name = name.trim(),
                    category = category.trim(),
                    date = date.toString(),
                    cents = if (typed) cents else entry.cents,
                )
            vm.change(space) { it.saveNamed(next) }
            close()
        }, enabled = cents > 0 || entry.kind in fixed || !typed)
        if (twins.isNotEmpty()) Combined(space, twins, vm, close)
        if (entry.kind !in
            fixed
        ) {
            CentsActionRow(stringResource(R.string.hh_delete), { deleting = true }, destructive = true)
        }
        if (entry.kind == HouseKind.OPEN) DeleteAccountRow(space, entry.accountId, vm, close)
    }
    if (deleting) {
        DeleteEntry({ deleting = false }) {
            vm.erase(space, entry.id)
            close()
        }
    }
}

/** The same purchase as another phone heard it, and the way to say it was a different one. */
@Composable
private fun Combined(
    space: Space,
    twins: Set<HouseEntry>,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    Note(stringResource(R.string.hh_combined))
    CentsActionRow(stringResource(R.string.hh_different), {
        vm.change(space) { current -> twins.fold(current) { all, twin -> all.save(twin.copy(distinct = true)) } }
        close()
    })
}

@Composable
private fun DeleteEntry(
    dismiss: () -> Unit,
    delete: () -> Unit,
) {
    CentsAlert(
        title = stringResource(R.string.hh_delete),
        message = stringResource(R.string.hh_delete_warning),
        confirmLabel = stringResource(R.string.hh_delete),
        onConfirm = {
            dismiss()
            delete()
        },
        onDismiss = dismiss,
        dismissLabel = stringResource(R.string.hh_cancel),
        destructive = true,
    )
}
