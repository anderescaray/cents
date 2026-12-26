package io.github.anderescaray.cents.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsSearchField
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.AmountEntry

/** From here on a name is quicker typed than found. */
private const val SEARCH_FROM = 8
private const val LARGE_FONT = 1.3f

/** The field of [person] in a split that is typed. */
internal fun shareTag(person: String) = "sharedShare-$person"

/**
 * Who a total is shared between and how. [people] are all who could be, the owner first; [adding]
 * is how somebody new comes in, already ticked. Outside a space, [direct], that is everybody the
 * owner knows, so once parts are typed only the ones in it are listed.
 */
@Composable
internal fun SplitEditor(
    people: Map<String, String>,
    self: String,
    split: SplitDraft,
    total: Long,
    repeats: Boolean,
    direct: Boolean,
    onChange: (SplitDraft) -> Unit,
    adding: @Composable (close: () -> Unit) -> Unit,
) {
    // Who it is between is settled, and what is left is how much each: two names and two amounts.
    val custom = split.mode != SplitMode.EQUAL
    var choosing by rememberSaveable(custom) { mutableStateOf(split.people.size < 2) }
    val settled = custom && !choosing && split.people.size > 1 && (direct || people.size == 2)
    val listed = if (settled) people.filterKeys { it in split.people } else people
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingS)) {
        WayOfSplitting(split, total, repeats, onChange)
        if (!settled) Everybody(people, split, direct, onChange, adding)
        PeopleRows(listed, self, split, total, settled, onChange)
        if (settled) {
            WideChoices {
                CentsChip(
                    stringResource(R.string.sh_editor_add_person),
                    { choosing = true },
                    iconRes = R.drawable.ic_plus,
                )
            }
        }
        SplitRemarks(people, self, split, total, onChange)
    }
}

@Composable
private fun WayOfSplitting(
    split: SplitDraft,
    total: Long,
    repeats: Boolean,
    onChange: (SplitDraft) -> Unit,
) {
    val custom = split.mode != SplitMode.EQUAL

    fun choose(own: Boolean) {
        val next = split.by(if (own) split.custom else SplitMode.EQUAL)
        onChange(if (repeats) next.inAmounts(total) else next)
    }
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingXs)) {
        if (LocalDensity.current.fontScale > LARGE_FONT) {
            // Half the width is not enough for a long word in large letters.
            WideChoices {
                CentsChip(stringResource(R.string.sh_editor_equal), { choose(false) }, selected = !custom)
                CentsChip(stringResource(R.string.sh_editor_custom), { choose(true) }, selected = custom)
            }
        } else {
            Box(Inset) {
                Options(listOf(R.string.sh_editor_equal, R.string.sh_editor_custom), if (custom) 1 else 0) {
                    choose(it == 1)
                }
            }
        }
        Expanding(custom) {
            if (repeats) {
                Note(stringResource(R.string.sh_editor_repeat_ways), Inset.padding(vertical = CentsDimens.spacingXs))
            } else {
                WideChoices {
                    // Shares are for families of different sizes. Between two they only confuse.
                    val two = split.people.size == 2 && split.mode != SplitMode.WEIGHTS
                    val offered = if (two) ways.filter { it.first != SplitMode.WEIGHTS } else ways
                    offered.forEach { (way, label) ->
                        CentsChip(stringResource(label), { onChange(split.by(way)) }, selected = split.mode == way)
                    }
                }
            }
        }
    }
}

private val ways =
    listOf(
        SplitMode.AMOUNTS to R.string.sh_editor_amounts,
        SplitMode.PERCENT to R.string.sh_editor_percent,
        SplitMode.WEIGHTS to R.string.sh_editor_weights,
    )

@Composable
private fun Everybody(
    people: Map<String, String>,
    split: SplitDraft,
    direct: Boolean,
    onChange: (SplitDraft) -> Unit,
    adding: @Composable (close: () -> Unit) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column {
        WideChoices {
            if (!direct) {
                CentsChip(stringResource(R.string.sh_editor_all), { onChange(split.copy(people = people.keys)) })
                CentsChip(stringResource(R.string.sh_editor_none), { onChange(split.copy(people = emptySet())) })
            }
            CentsChip(
                stringResource(R.string.sh_editor_add_person),
                { open = !open },
                selected = open,
                iconRes = R.drawable.ic_plus,
            )
        }
        Expanding(open) { Box(Inset) { adding { open = false } } }
    }
}

@Composable
private fun PeopleRows(
    people: Map<String, String>,
    self: String,
    split: SplitDraft,
    total: Long,
    settled: Boolean,
    onChange: (SplitDraft) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val searching = people.size > SEARCH_FROM
    val shown =
        if (searching) people.filterValues { it.contains(query.trim(), ignoreCase = true) } else people
    if (searching) {
        CentsSearchField(query, { query = it }, stringResource(R.string.sh_editor_search), Inset)
    }
    val shares = remember(split, total) { split.shares(total) }
    val values = remember(split, total) { split.values(total) }
    Column {
        shown.entries.forEachIndexed { index, (id, name) ->
            key(id) {
                val person = Participant(id, name, id == self, id in split.people, shares[id], index != shown.size - 1)
                if (split.mode == SplitMode.EQUAL || !person.chosen) {
                    ChoiceRow(person) { onChange(split.toggle(id)) }
                } else {
                    val toggle = { onChange(split.toggle(id)) }.takeUnless { settled }
                    TypedRow(person, split.mode, values[id].orEmpty(), toggle) {
                        onChange(split.type(id, it))
                    }
                }
            }
        }
    }
    if (shown.isEmpty()) Note(stringResource(R.string.sh_editor_no_match), Inset)
}

private class Participant(
    val id: String,
    val name: String,
    val owner: Boolean,
    val chosen: Boolean,
    val share: Long?,
    val separator: Boolean,
) {
    /** The owner is asked rather than named, because being in it or not is theirs to say. */
    val title @Composable get() = if (owner) stringResource(R.string.sh_editor_include_me) else name

    /** Beside an amount it is whose amount that is. */
    val whose @Composable get() = if (owner) stringResource(R.string.sh_you) else name
}

@Composable
private fun ChoiceRow(
    person: Participant,
    onToggle: () -> Unit,
) {
    SharedRow(
        title = person.title,
        amount = person.share?.takeIf { person.chosen }?.let { displayEuros(it) },
        leading = { PersonBadge(person.name, person.id) },
        selected = person.chosen,
        role = Role.Checkbox,
        showSeparator = person.separator,
        onClick = onToggle,
    )
}

/** Somebody whose part is typed: beside their name, or under it when the letters are large. */
@Composable
private fun TypedRow(
    person: Participant,
    mode: SplitMode,
    value: String,
    /** Null when who is in it is not asked here. */
    onToggle: (() -> Unit)?,
    onType: (String) -> Unit,
) {
    val stacked = LocalDensity.current.fontScale > LARGE_FONT
    Column {
        Row(
            Modifier.padding(horizontal = CentsDimens.rowHorizontalPadding).heightIn(min = TYPED_ROW),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .then(onToggle?.let { Modifier.toggleable(true, role = Role.Checkbox) { _ -> it() } } ?: Modifier)
                    .padding(vertical = CentsDimens.spacingS),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
            ) {
                PersonBadge(person.name, person.id)
                Column(Modifier.weight(1f)) {
                    Text(person.whose, style = CentsTheme.typography.headline, color = CentsTheme.colors.label)
                    if (mode != SplitMode.AMOUNTS) person.share?.let { Note(displayEuros(it)) }
                }
                if (stacked && onToggle != null) Tick()
            }
            if (!stacked) {
                ShareField(person, mode, value, onType)
                if (onToggle != null) Tick()
            }
        }
        if (stacked) {
            Box(
                Modifier.padding(horizontal = CentsDimens.rowHorizontalPadding).padding(bottom = CentsDimens.spacingM),
            ) {
                ShareField(person, mode, value, onType, Modifier.fillMaxWidth())
            }
        }
        if (person.separator) RowLine(Modifier.padding(start = NAME_START, end = CentsDimens.rowHorizontalPadding))
    }
}

private val NAME_START = CentsDimens.rowHorizontalPadding + CentsDimens.badgeSize + CentsDimens.spacingM

@Composable
internal fun RowLine(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = CentsDimens.separatorThickness)
            .background(CentsTheme.colors.separator),
    )
}

/** Said already by the row it ends, which is ticked. */
@Composable
private fun Tick() {
    Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp), CentsTheme.colors.accent)
}

@Composable
private fun ShareField(
    person: Participant,
    mode: SplitMode,
    value: String,
    onType: (String) -> Unit,
    modifier: Modifier = Modifier.width(FIELD_WIDTH),
) {
    val label = stringResource(R.string.sh_editor_part_of, person.whose)
    val style = CentsTheme.typography.headline.copy(color = CentsTheme.colors.label, textAlign = TextAlign.End)
    Row(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(CentsTheme.colors.fill)
            .heightIn(min = 48.dp)
            .padding(horizontal = CentsDimens.spacingM),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingXs),
    ) {
        BasicTextField(
            value = AmountEntry.toTypedText(value),
            onValueChange = onType,
            singleLine = true,
            textStyle = style,
            cursorBrush = SolidColor(CentsTheme.colors.accent),
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = if (mode == SplitMode.WEIGHTS) KeyboardType.Number else KeyboardType.Decimal,
                    imeAction = ImeAction.Next,
                ),
            modifier = Modifier.weight(1f).testTag(shareTag(person.id)).semantics { contentDescription = label },
        )
        Text(
            stringResource(
                when (mode) {
                    SplitMode.PERCENT -> R.string.sh_editor_unit_percent
                    SplitMode.WEIGHTS -> R.string.sh_editor_unit_weight
                    else -> R.string.sh_editor_unit_euro
                },
            ),
            style = CentsTheme.typography.subhead,
            color = CentsTheme.colors.secondaryLabel,
        )
    }
}

private val FIELD_WIDTH = 112.dp

/** Taller than a row that is only read, so that two fields never touch. */
private val TYPED_ROW = 62.dp
