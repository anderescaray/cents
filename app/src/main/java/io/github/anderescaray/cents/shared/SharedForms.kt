package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsCard
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsSegmentedControl
import io.github.anderescaray.cents.ui.components.CentsSheet
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.AmountEntry
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.ui.util.MoneyFormatter

internal fun euros(cents: Long, signed: Boolean = false) =
    MoneyFormatter.format(Money(cents, "EUR"), withSign = signed)

@Composable
internal fun Form(title: Int, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    CentsSheet(stringResource(title), onDismiss = close) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

@Composable
internal fun Heading(text: String) {
    Text(text, style = CentsTheme.typography.title3, color = CentsTheme.colors.label)
}

@Composable
internal fun Note(text: String) {
    Text(text, style = CentsTheme.typography.subhead, color = CentsTheme.colors.secondaryLabel)
}

@Composable
internal fun Choices(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
internal fun AmountField(value: String, onChange: (String) -> Unit, label: String) {
    CentsTextField(value, { onChange(AmountEntry.sanitize(it)) }, label, numeric = true)
}

@Composable
internal fun Options(labels: List<Int>, selected: Int, onChoice: (Int) -> Unit) {
    val choices = labels.map { stringResource(it) }
    CentsSegmentedControl(labels.indices.toList(), selected, onChoice, { choices[it] })
}

@Composable
internal fun ExpenseForm(
    space: Space,
    self: String,
    close: () -> Unit,
    previous: SharedExpense? = null,
    fixed: Boolean = false,
    save: (SharedExpense) -> Unit,
) {
    var text by remember { mutableStateOf(previous?.title.orEmpty()) }
    var amount by remember { mutableStateOf(previous?.let { AmountEntry.fromMinorUnits(it.cents) }.orEmpty()) }
    var category by remember { mutableStateOf(previous?.category.orEmpty()) }
    var payer by remember { mutableStateOf(previous?.payer ?: self) }
    var active by remember { mutableStateOf(previous?.shares?.keys ?: space.members.keys) }
    var exact by remember { mutableStateOf(previous != null && previous.shares != equalShares(previous.cents, active)) }
    var amounts by remember { mutableStateOf(previous?.shares.orEmpty().mapValues { AmountEntry.fromMinorUnits(it.value) }) }
    val total = AmountEntry.toMinorUnits(amount)
    val shares = when {
        active.isEmpty() -> emptyMap()
        exact -> active.associateWith { AmountEntry.toMinorUnits(amounts[it].orEmpty()) }
        else -> equalShares(total, active)
    }
    Form(R.string.sh_split, close) {
        CentsTextField(text, { text = it }, stringResource(R.string.sh_title))
        if (fixed) Heading(euros(total)) else AmountField(amount, { amount = it }, stringResource(R.string.sh_amount))
        CentsTextField(category, { category = it }, stringResource(R.string.sh_category))
        Choices {
            space.expenses.values.map { it.category }.filter { it.isNotBlank() }.distinct().forEach {
                CentsChip(it, { category = it }, selected = category == it)
            }
        }
        if (!fixed) {
            Note(stringResource(R.string.sh_payer))
            Choices {
                space.members.forEach { (id, name) ->
                    CentsChip(name, { payer = id }, selected = id == payer)
                }
            }
        }
        Options(listOf(R.string.sh_equal, R.string.sh_exact), if (exact) 1 else 0) { exact = it == 1 }
        space.members.forEach { (id, name) ->
            CentsChip(
                label = if (id in active && !exact) stringResource(R.string.sh_person_amount, name, euros(shares.getValue(id))) else name,
                onClick = { active = if (id in active) active - id else active + id },
                selected = id in active,
            )
            if (exact && id in active) {
                AmountField(amounts[id].orEmpty(), { amounts = amounts + (id to it) }, name)
            }
        }
        if (exact) Note(stringResource(R.string.sh_remaining, euros(total - shares.values.sum())))
        Note(stringResource(R.string.sh_share, euros(shares[self] ?: 0L)))
        CentsButton(
            text = stringResource(R.string.sh_save),
            enabled = total > 0 && shares.values.sum() == total && text.isNotBlank(),
            onClick = {
                val expense = previous ?: SharedExpense(newId(), text, total, payer, shares)
                save(expense.copy(title = text.trim(), cents = total, payer = payer, shares = shares, category = category.trim()))
                close()
            },
        )
    }
}
