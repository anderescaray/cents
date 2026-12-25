package io.github.anderescaray.cents.ui.feature.transactionform

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.CategoryAllocation
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.model.covers
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.AmountEntry
import io.github.anderescaray.cents.ui.util.MoneyFormatter

/** Selection order determines the automatic remainder. Empty means an ordinary movement. */
internal fun TransactionFormUiState.allocations(): List<CategoryAllocation> {
    var remaining = amount.minorUnits
    val last = splitInputs.keys.lastOrNull()
    return splitInputs.map { (id, text) ->
        val minor = if (id == last) remaining else AmountEntry.toMinorUnits(text)
        remaining -= minor
        CategoryAllocation(id, minor)
    }
}

internal fun TransactionFormUiState.splitValid(): Boolean =
    allocations().covers(selectedCategoryId, amount.minorUnits) &&
        splitInputs.keys.all { id -> categories.any { it.id == id } }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CategorySplit(
    state: TransactionFormUiState,
    onChange: (Map<Long, String>) -> Unit,
    onFocus: (Boolean) -> Unit,
) {
    val primary = state.selectedCategoryId ?: return
    val inputs = state.splitInputs
    if (inputs.isEmpty() && state.categories.size < 2) return
    Column(
        modifier = Modifier.padding(horizontal = CentsDimens.screenMargin),
        verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingS),
    ) {
        CentsChip(
            label = stringResource(if (inputs.isEmpty()) R.string.split_categories else R.string.split_cancel),
            onClick = { onChange(if (inputs.isEmpty()) mapOf(primary to "") else emptyMap()) },
        )
        if (inputs.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingS)) {
                state.categories.filter { it.id != primary }.forEach { category ->
                    val id = category.id
                    CentsChip(
                        label = category.name,
                        selected = id in inputs,
                        colorArgb = category.colorArgb,
                        emoji = category.emoji,
                        onClick = { onChange(if (id in inputs) inputs - id else inputs + (id to "")) },
                    )
                }
            }
            AllocationFields(state, onChange, onFocus)
        }
    }
}

@Composable
private fun AllocationFields(
    state: TransactionFormUiState,
    onChange: (Map<Long, String>) -> Unit,
    onFocus: (Boolean) -> Unit,
) {
    val inputs = state.splitInputs
    val parts = state.allocations()
    if (parts.size < 2) {
        Text(
            text = stringResource(R.string.split_choose),
            style = CentsTheme.typography.footnote,
            color = CentsTheme.colors.secondaryLabel,
        )
        return
    }
    parts.dropLast(1).forEach { part ->
        val id = part.categoryId
        val name =
            state.categories
                .firstOrNull { it.id == id }
                ?.name
                .orEmpty()
        Text(
            text = name,
            style = CentsTheme.typography.footnote,
            color = CentsTheme.colors.secondaryLabel,
        )
        CentsTextField(
            value = AmountEntry.toTypedText(inputs.getValue(id)),
            onValueChange = { onChange(inputs + (id to AmountEntry.sanitize(it))) },
            placeholder = stringResource(R.string.split_amount, name),
            numeric = true,
            modifier = Modifier.onFocusChanged { onFocus(it.isFocused) },
        )
    }
    val last = parts.last()
    val name =
        state.categories
            .firstOrNull { it.id == last.categoryId }
            ?.name
            .orEmpty()
    val remainder = MoneyFormatter.format(Money(last.amountMinor, state.currency))
    Text(
        text = stringResource(R.string.split_remainder, name, remainder),
        style = CentsTheme.typography.body,
        color = CentsTheme.colors.label,
    )
    if (!state.splitValid()) {
        Text(
            text = stringResource(R.string.split_invalid),
            style = CentsTheme.typography.footnote,
            color = CentsTheme.colors.destructiveText,
        )
    }
}
