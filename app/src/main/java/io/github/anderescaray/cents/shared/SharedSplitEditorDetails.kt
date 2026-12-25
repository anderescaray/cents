package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Frequency
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsDatePicker
import io.github.anderescaray.cents.ui.components.CentsPickerSheet
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.components.PickerAction
import io.github.anderescaray.cents.ui.components.PickerChoice
import io.github.anderescaray.cents.ui.feature.recurring.frequencyLabel
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.relativeLabel
import java.time.LocalDate

/** A thing the form knows, and what it is set to. Tapping it opens the choice. */
@Composable
internal fun DetailRow(
    label: String,
    value: String,
    separator: Boolean = true,
    onClick: (() -> Unit)?,
) = SharedRow(
    title = label,
    amount = value,
    amountColor = CentsTheme.colors.secondaryLabel,
    showChevron = onClick != null,
    showSeparator = separator,
    onClick = onClick,
)

@Composable
internal fun DateRow(
    date: LocalDate,
    onChange: (LocalDate) -> Unit,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val today = LocalDate.now()
    DetailRow(stringResource(R.string.sh_editor_date), date.relativeLabel(today)) { picking = true }
    if (picking) {
        CentsDatePicker(
            selected = date,
            today = today,
            onSelect = {
                if (!it.isAfter(today)) onChange(it)
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
}

@Composable
internal fun RepeatRow(
    value: Frequency?,
    onChange: (Frequency?) -> Unit,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    DetailRow(stringResource(R.string.sh_repeat), repeatLabel(value)) { choosing = true }
    if (choosing) {
        RepeatPicker(value, { choosing = false }) {
            choosing = false
            onChange(it)
        }
    }
}

@Composable
private fun repeatLabel(value: Frequency?) =
    value?.let { frequencyLabel(it, null) } ?: stringResource(R.string.sh_repeat_never)

@Composable
internal fun RepeatChip(
    value: Frequency?,
    onChange: (Frequency?) -> Unit,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val label = value?.let { frequencyLabel(it, null) } ?: stringResource(R.string.sh_repeat)
    CentsChip(label, { choosing = true }, selected = value != null)
    if (choosing) {
        RepeatPicker(value, { choosing = false }) {
            onChange(it)
            choosing = false
        }
    }
}

@Composable
private fun RepeatPicker(
    value: Frequency?,
    close: () -> Unit,
    onChoose: (Frequency?) -> Unit,
) = CentsPickerSheet(
    title = stringResource(R.string.sh_repeat),
    choices =
        listOf(PickerChoice(NEVER, stringResource(R.string.sh_repeat_never))) +
            calendar.map { PickerChoice(it.ordinal.toLong(), frequencyLabel(it, null)) },
    selectedId = value?.ordinal?.toLong() ?: NEVER,
    onChoose = { id -> onChoose(calendar.find { it.ordinal.toLong() == id }) },
    onDismiss = close,
)

private const val NEVER = -1L

/** Every rhythm but the one that needs a number of days typed. */
private val calendar = Frequency.entries - Frequency.EVERY_N_DAYS

/** What the space files it under, by name: one it has, or a new one. */
@Composable
internal fun CategoryRow(
    space: Space,
    value: String,
    onChange: (String) -> Unit,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    val none = stringResource(R.string.sh_editor_category_none)
    DetailRow(stringResource(R.string.sh_category), value.ifBlank { none }) { choosing = true }
    if (choosing) {
        val live = space.categories.values.filterNot { it.archived }
        CentsPickerSheet(
            title = stringResource(R.string.sh_category),
            choices = live.mapIndexed { index, category -> category.choice(index.toLong()) },
            selectedId = live.indexOfFirst { it.name.equals(value, ignoreCase = true) }.toLong(),
            onChoose = {
                choosing = false
                onChange(live[it.toInt()].name)
            },
            onDismiss = { choosing = false },
            actions =
                listOf(
                    PickerAction(stringResource(R.string.sh_category_new), R.drawable.ic_plus) {
                        choosing = false
                        naming = true
                    },
                    PickerAction(none, null) {
                        choosing = false
                        onChange("")
                    },
                ),
            grid = true,
        )
    }
    if (naming) {
        NewCategory({ naming = false }) {
            naming = false
            onChange(it)
        }
    }
}

private fun SpaceCategory.choice(id: Long) = PickerChoice(id, name, shade, emoji = emoji.ifBlank { null })

@Composable
private fun NewCategory(
    close: () -> Unit,
    onName: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    Form(stringResource(R.string.sh_category_new), close) {
        CentsTextField(name, { name = it }, stringResource(R.string.sh_category))
        CentsButton(stringResource(R.string.sh_editor_use), { onName(name.trim()) }, enabled = name.isNotBlank())
    }
}

/** Something that is so or is not, ticked where it stands. */
@Composable
internal fun TickRow(
    label: String,
    value: Boolean,
    note: String? = null,
    separator: Boolean = true,
    onChange: (Boolean) -> Unit,
) = SharedRow(
    title = label,
    subtitle = note,
    selected = value,
    role = Role.Checkbox,
    showSeparator = separator,
    onClick = { onChange(!value) },
)

/** Everything about an expense that is not who shares it. */
@Composable
internal fun EditorDetails(
    space: Space,
    now: EditorState,
    fixed: Boolean,
    fresh: Boolean,
    edit: (EditorState.() -> EditorState) -> Unit,
) {
    Column {
        RowLine(Modifier)
        if (!fixed) DateRow(now.day) { edit { copy(date = it.toString()) } }
        if (!space.direct) CategoryRow(space, now.category) { edit { copy(category = it) } }
        if (!fixed) {
            if (fresh && !now.refund) RepeatRow(now.repeats) { edit { repeating(it) } }
            TickRow(
                stringResource(R.string.sh_editor_refund),
                now.refund,
                stringResource(R.string.sh_editor_refund_note),
                separator = fresh && !space.direct,
            ) { edit { copy(refund = it, repeats = null) } }
        }
        if (fresh && !space.direct) {
            TickRow(stringResource(R.string.sh_editor_remember), now.remember, separator = false) {
                edit { copy(remember = it) }
            }
        }
    }
}
