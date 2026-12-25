package io.github.anderescaray.cents.shared

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsDatePicker
import io.github.anderescaray.cents.ui.components.CentsSegmentedControl
import io.github.anderescaray.cents.ui.components.CentsSheet
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.components.displayMoney
import io.github.anderescaray.cents.ui.feature.categories.CategoryPalette
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.AmountEntry
import io.github.anderescaray.cents.ui.util.MoneyFormatter
import io.github.anderescaray.cents.ui.util.relativeLabel
import java.time.LocalDate

internal fun euros(
    cents: Long,
    signed: Boolean = false,
) = MoneyFormatter.format(Money(cents, "EUR"), withSign = signed)

/** Formats an euro amount for read-only display, masked while amount privacy is active. */
@Composable
internal fun displayEuros(
    cents: Long,
    signed: Boolean = false,
): String = displayMoney(Money(cents, "EUR"), withSign = signed)

/** The same colour for the same person or space on every phone, without anybody choosing one. */
internal fun colorOf(id: String): Int = CategoryPalette[Math.floorMod(id.hashCode(), CategoryPalette.size)]

@Composable
internal fun Form(
    title: String,
    close: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    CentsSheet(title, onDismiss = close) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(CentsDimens.screenMargin),
            verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
            content = content,
        )
    }
}

@Composable
internal fun Heading(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(text, modifier, style = CentsTheme.typography.title3, color = CentsTheme.colors.label)
}

@Composable
internal fun Note(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(text, modifier, style = CentsTheme.typography.footnote, color = CentsTheme.colors.secondaryLabel)
}

@Composable
internal fun Choices(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingS),
        content = content,
    )
}

@Composable
internal fun AmountField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
) {
    CentsTextField(AmountEntry.toTypedText(value), { onChange(AmountEntry.sanitize(it)) }, label, numeric = true)
}

@Composable
internal fun Options(
    labels: List<Int>,
    selected: Int,
    onChoice: (Int) -> Unit,
) {
    val choices = labels.map { stringResource(it) }
    CentsSegmentedControl(labels.indices.toList(), selected, onChoice, { choices[it] })
}

/** The day something happened, as a chip that opens the calendar. Never a day still to come. */
@Composable
internal fun DateChip(
    date: LocalDate,
    onChange: (LocalDate) -> Unit,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val today = LocalDate.now()
    CentsChip(date.relativeLabel(today), { picking = true }, iconRes = R.drawable.ic_calendar)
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

/** A name to type, or one of those already in use. */
@Composable
internal fun CategoryField(
    space: Space,
    value: String,
    onChange: (String) -> Unit,
) {
    CentsTextField(value, onChange, stringResource(R.string.sh_category))
    val live = space.categories.values.filterNot { it.archived }
    if (live.isEmpty()) return
    Choices {
        live.forEach { category ->
            CentsChip(
                category.name,
                { onChange(category.name) },
                selected = category.name.equals(value.trim(), ignoreCase = true),
                colorArgb = category.shade,
                emoji = category.emoji.ifBlank { null },
            )
        }
    }
}
