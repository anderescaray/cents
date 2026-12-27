package io.github.anderescaray.cents.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsSearchField
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.AmountEntry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** From here on a name is quicker typed than found. */
private const val SEARCH_FROM = 8
private const val LARGE_FONT = 1.3f

/** The field of [person] in a split that is typed. */
internal fun shareTag(person: String) = "sharedShare-$person"

/**
 * Who a total is shared between and how. [people] are all who could be, the owner first; [adding]
 * is how somebody new comes in, already ticked. It starts equal, and typing over anybody's part is
 * all it takes to change that. Outside a space, [direct], [people] is everybody the owner knows.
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
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingS)) {
        Everybody(people, split, direct, onChange, adding)
        PeopleRows(people, self, split, total, onChange)
        // Under the names, so that nothing moves over the part being typed.
        Expanding(split.mode != SplitMode.EQUAL) { WaysOfSplitting(split, repeats, onChange) }
        SplitRemarks(people, self, split, total, onChange)
    }
}

/** Back to equal parts, or the parts said another way. A charge that repeats is only kept in amounts. */
@Composable
private fun WaysOfSplitting(
    split: SplitDraft,
    repeats: Boolean,
    onChange: (SplitDraft) -> Unit,
) = WideChoices {
    // Shares are for families of different sizes. Between two they only confuse.
    val two = split.people.size == 2 && split.mode != SplitMode.WEIGHTS
    ways
        .filter { (way) -> way == SplitMode.EQUAL || (!repeats && !(two && way == SplitMode.WEIGHTS)) }
        .forEach { (way, label) ->
            CentsChip(stringResource(label), { onChange(split.by(way)) }, selected = split.mode == way)
        }
}

private val ways =
    listOf(
        SplitMode.EQUAL to R.string.sh_editor_equal,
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
                if (!person.chosen) {
                    ChoiceRow(person) { onChange(split.toggle(id)) }
                } else {
                    TypedRow(person, split.mode, values[id].orEmpty(), { onChange(split.toggle(id)) }) {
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
    onToggle: () -> Unit,
    onType: (String) -> Unit,
) {
    val stacked = LocalDensity.current.fontScale > LARGE_FONT
    var typing by remember { mutableStateOf(false) }
    Column(Modifier.raisedWhile(typing)) {
        Row(
            Modifier.padding(horizontal = CentsDimens.rowHorizontalPadding).heightIn(min = TYPED_ROW),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .toggleable(true, role = Role.Checkbox) { onToggle() }
                    .padding(vertical = CentsDimens.spacingS),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
            ) {
                PersonBadge(person.name, person.id)
                Column(Modifier.weight(1f)) {
                    Text(person.whose, style = CentsTheme.typography.headline, color = CentsTheme.colors.label)
                    if (mode == SplitMode.PERCENT ||
                        mode == SplitMode.WEIGHTS
                    ) {
                        person.share?.let { Note(displayEuros(it)) }
                    }
                }
                if (stacked) Tick()
            }
            if (!stacked) {
                ShareField(person, mode, value, onType, { typing = it })
                Tick()
            }
        }
        if (stacked) {
            Box(
                Modifier.padding(horizontal = CentsDimens.rowHorizontalPadding).padding(bottom = CentsDimens.spacingM),
            ) {
                ShareField(person, mode, value, onType, { typing = it }, Modifier.fillMaxWidth())
            }
        }
        if (person.separator) RowLine(Modifier.padding(start = NAME_START, end = CentsDimens.rowHorizontalPadding))
    }
}

/**
 * While [typing], takes this to the top of what scrolls, or as near as there is room for: the least
 * scroll that shows a field leaves it against the keyboard, with the other parts out of sight.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Modifier.raisedWhile(typing: Boolean): Modifier {
    val requester = remember { BringIntoViewRequester() }
    val density = LocalDensity.current
    val keyboard = WindowInsets.imeAnimationTarget
    LaunchedEffect(typing) {
        if (!typing) return@LaunchedEffect
        // As the keyboard sets off, so that both go up as one. Waiting for it to stop would be a second
        // move, after the one that keeps the field from being covered. A real keyboard never comes.
        withTimeoutOrNull(KEYBOARD_COMES) { snapshotFlow { keyboard.getBottom(density) }.first { it > 0 } }
        requester.bringIntoView(BELOW_THE_FOLD)
    }
    return bringIntoViewRequester(requester)
}

private const val KEYBOARD_COMES = 400L

/** Taller than any screen, which is what makes a scroll line up its top. */
private val BELOW_THE_FOLD = Rect(0f, 0f, 1f, 10_000f)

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
    onFocus: (Boolean) -> Unit,
    modifier: Modifier = Modifier.width(FIELD_WIDTH),
) {
    val text = AmountEntry.toTypedText(value)
    var field by remember { mutableStateOf(TextFieldValue(text)) }
    var focused by remember { mutableStateOf(false) }
    val shown = if (field.text == text) field else TextFieldValue(text, TextRange(text.length))
    // What stands there is a suggestion: the first digit typed replaces it. After the tap, which
    // puts the cursor somewhere.
    LaunchedEffect(focused) { if (focused) field = TextFieldValue(text, TextRange(0, text.length)) }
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
            value = shown,
            onValueChange = {
                field = it
                // Moving the cursor is not typing, and must not turn equal parts into typed ones.
                if (it.text != shown.text) onType(it.text)
            },
            singleLine = true,
            textStyle = style,
            cursorBrush = SolidColor(CentsTheme.colors.accent),
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = if (mode == SplitMode.WEIGHTS) KeyboardType.Number else KeyboardType.Decimal,
                    imeAction = ImeAction.Next,
                ),
            modifier =
                Modifier
                    .weight(1f)
                    .onFocusChanged {
                        focused = it.isFocused
                        onFocus(it.isFocused)
                    }.testTag(shareTag(person.id))
                    .semantics { contentDescription = label },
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
