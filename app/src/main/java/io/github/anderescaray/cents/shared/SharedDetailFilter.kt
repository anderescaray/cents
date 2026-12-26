package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsCard
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsDatePicker
import io.github.anderescaray.cents.ui.components.CentsSearchField
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.components.tappable
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.medium
import java.time.LocalDate

internal const val SPACE_FILTER_TAG = "spaceFilter"

/** What is typed narrows the list at once. The rest is behind one button, which says how much is on. */
@Composable
internal fun SearchAndFilter(
    filter: ExpenseFilter,
    onFilter: (ExpenseFilter) -> Unit,
    more: () -> Unit,
) {
    val count = filter.chosen
    val spoken = pluralStringResource(R.plurals.sh_detail_filters_spoken, count, count)
    FlowRow(
        Modifier.screenMargin().fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingS),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        CentsSearchField(
            filter.query,
            { onFilter(filter.copy(query = it)) },
            stringResource(R.string.sh_detail_search),
            Modifier.weight(1f).widthIn(min = 160.dp),
        )
        CentsChip(
            if (count == 0) {
                stringResource(R.string.sh_detail_filters)
            } else {
                stringResource(R.string.sh_detail_filters_on, count)
            },
            more,
            Modifier.testTag(SPACE_FILTER_TAG).semantics { contentDescription = spoken },
            selected = count > 0,
            iconRes = R.drawable.ic_filter,
        )
    }
}

/** What the records left in sight come to, apart from every balance, and the way back to all of them. */
@Composable
internal fun Filtered(
    lines: List<RecordLine>,
    clear: () -> Unit,
) {
    if (lines.isEmpty()) {
        CentsCard(Modifier.screenMargin()) {
            Heading(stringResource(R.string.sh_detail_none_title))
            Text(
                stringResource(R.string.sh_detail_none),
                style = CentsTheme.typography.subhead,
                color = CentsTheme.colors.secondaryLabel,
            )
            ClearLink(clear)
        }
        return
    }
    val total = remember(lines) { lines.map { it.record }.bought() }
    FlowRow(
        Modifier.screenMargin().fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        WholeAmount(
            AnnotatedString(stringResource(R.string.sh_detail_filtered, displayEuros(total))),
            CentsTheme.typography.headline,
            CentsTheme.colors.label,
        )
        ClearLink(clear)
    }
}

@Composable
private fun ClearLink(clear: () -> Unit) {
    Text(
        stringResource(R.string.sh_detail_clear),
        Modifier.tappable(clear),
        style = CentsTheme.typography.callout,
        color = CentsTheme.colors.accentText,
    )
}

/** Everything the list can be narrowed by, all at once if need be. It applies as it is chosen. */
@Composable
internal fun FilterSheet(
    space: Space,
    filter: ExpenseFilter,
    onFilter: (ExpenseFilter) -> Unit,
    close: () -> Unit,
) {
    val results = remember(space, filter) { space.filtered(filter).size }
    OnboardingSheet(
        stringResource(R.string.sh_detail_filters),
        close,
        closeLabel = stringResource(R.string.sh_close),
    ) {
        TypeChips(filter, onFilter)
        FilterChips(R.string.sh_detail_participant) {
            PeopleChips(space, filter.participant) { onFilter(filter.copy(participant = it)) }
        }
        FilterChips(R.string.sh_payer) {
            PeopleChips(space, filter.payer) { onFilter(filter.copy(payer = it)) }
        }
        CategoryChips(space, filter.category) { onFilter(filter.copy(category = it)) }
        DateChips(filter, onFilter)
        CentsButton(
            if (results == 0) {
                stringResource(R.string.sh_detail_none_title)
            } else {
                pluralStringResource(R.plurals.sh_detail_see, results, results)
            },
            close,
            Modifier.screenMargin(),
        )
        if (filter.chosen > 0) {
            TextLink(stringResource(R.string.sh_detail_clear), { onFilter(ExpenseFilter(query = filter.query)) })
        }
    }
}

@Composable
private fun FilterChips(
    title: Int,
    chips: @Composable () -> Unit,
) {
    SheetSection(stringResource(title)) {
        FlowRow(
            Modifier.screenMargin(),
            horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingS),
        ) { chips() }
    }
}

@Composable
private fun TypeChips(
    filter: ExpenseFilter,
    onFilter: (ExpenseFilter) -> Unit,
) = FilterChips(R.string.sh_detail_type) {
    listOf(
        RecordType.EXPENSE to R.string.sh_expenses,
        RecordType.REFUND to R.string.sh_detail_refunds,
        RecordType.PAYMENT to R.string.sh_detail_payments,
    ).forEach { (type, label) ->
        val on = filter.type == type
        CentsChip(stringResource(label), { onFilter(filter.copy(type = type.takeUnless { on })) }, selected = on)
    }
}

/** Tapping the one that is on takes it off again. */
@Composable
private fun PeopleChips(
    space: Space,
    chosen: String?,
    onChoose: (String?) -> Unit,
) = space.members.forEach { (id, name) ->
    CentsChip(name, { onChoose(id.takeUnless { it == chosen }) }, selected = id == chosen, colorArgb = colorOf(id))
}

@Composable
private fun CategoryChips(
    space: Space,
    chosen: String?,
    onChoose: (String?) -> Unit,
) {
    val used =
        remember(space) {
            space.expenses.values
                .filterNot { it.settlement }
                .map { it.category }
                .distinct()
                .sortedBy { space.categoryName(it).lowercase() }
        }
    // With none given to anything, there is nothing to tell apart.
    if (used.none { it.isNotBlank() } && chosen == null) return
    FilterChips(R.string.sh_category) {
        (used + listOfNotNull(chosen)).distinct().forEach { id ->
            val category = space.categories[id]
            CentsChip(
                space.categoryName(id).ifBlank { stringResource(R.string.sh_detail_no_category) },
                { onChoose(id.takeUnless { it == chosen }) },
                selected = id == chosen,
                colorArgb = category?.shade,
                emoji = category?.emoji?.ifBlank { null },
            )
        }
    }
}

@Composable
private fun DateChips(
    filter: ExpenseFilter,
    onFilter: (ExpenseFilter) -> Unit,
) = FilterChips(R.string.sh_detail_dates) {
    CentsChip(
        stringResource(R.string.sh_detail_any_date),
        { onFilter(filter.copy(from = null, to = null)) },
        selected = filter.from == null && filter.to == null,
    )
    // One day before the other narrows to nothing, so whichever was chosen last moves the other.
    DayChip(R.string.sh_detail_from, R.string.sh_detail_from_day, filter.from) { day ->
        onFilter(filter.copy(from = day, to = filter.to?.let { maxOf(it, day) }))
    }
    DayChip(R.string.sh_detail_to, R.string.sh_detail_to_day, filter.to) { day ->
        onFilter(filter.copy(to = day, from = filter.from?.let { minOf(it, day) }))
    }
}

@Composable
private fun DayChip(
    unset: Int,
    set: Int,
    day: LocalDate?,
    onChoose: (LocalDate) -> Unit,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    CentsChip(
        if (day == null) stringResource(unset) else stringResource(set, day.medium()),
        { picking = true },
        selected = day != null,
        iconRes = R.drawable.ic_calendar,
    )
    if (picking) {
        val today = LocalDate.now()
        CentsDatePicker(
            selected = day ?: today,
            today = today,
            onSelect = {
                onChoose(it)
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
}
