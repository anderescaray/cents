package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.AmountEntry

internal const val EXPENSE_AMOUNT_TAG = "sharedExpenseAmount"

/** Room for the cursor after the last digit. */
private val CURSOR = 4.dp

/** The figure the form is about, on one line whatever its length and the system font. */
@Composable
internal fun BigAmountField(
    value: String,
    onChange: (String) -> Unit,
    focus: Boolean,
) {
    val typed = AmountEntry.toTypedText(value)
    val whole = AmountEntry.format("0", "EUR")
    val before = whole.substringBefore('0')
    val after = whole.substringAfter('0')
    val display = CentsTheme.typography.display.copy(color = CentsTheme.colors.label, lineHeight = TextUnit.Unspecified)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Inset.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val room = constraints.maxWidth - with(LocalDensity.current) { CURSOR.roundToPx() }
        val wide = measurer.measure(before + typed.ifEmpty { "0" } + after, display, maxLines = 1).size.width
        val style = if (wide > room) display.copy(fontSize = display.fontSize * (room.toFloat() / wide)) else display
        val digits = measurer.measure(typed.ifEmpty { "0" }, style, maxLines = 1).size.width
        Row(verticalAlignment = Alignment.CenterVertically) {
            Sign(before, style)
            val width = with(LocalDensity.current) { digits.toDp() } + CURSOR
            Digits(typed, { onChange(AmountEntry.sanitize(it)) }, style, focus, Modifier.width(width))
            Sign(after, style)
        }
    }
}

@Composable
private fun Digits(
    typed: String,
    onChange: (String) -> Unit,
    style: TextStyle,
    focus: Boolean,
    modifier: Modifier,
) {
    val label = stringResource(R.string.sh_amount)
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (focus) requester.requestFocus() }
    BasicTextField(
        value = typed,
        onValueChange = onChange,
        singleLine = true,
        textStyle = style,
        cursorBrush = SolidColor(CentsTheme.colors.accent),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
        decorationBox = { field ->
            Box {
                if (typed.isEmpty()) Text("0", style = style, color = CentsTheme.colors.tertiaryLabel)
                field()
            }
        },
        modifier =
            modifier
                .focusRequester(requester)
                .testTag(EXPENSE_AMOUNT_TAG)
                .semantics { contentDescription = label },
    )
}

@Composable
private fun Sign(
    text: String,
    style: TextStyle,
) {
    if (text.isNotEmpty()) Text(text, style = style, color = CentsTheme.colors.tertiaryLabel, maxLines = 1)
}

/** The figure of a movement the bank already gave, which is not for typing over. */
@Composable
internal fun BankAmount(
    cents: Long,
    about: String,
) {
    Column(
        Inset.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingXs),
    ) {
        LeadAmount(displayEuros(cents), CentsTheme.typography.display, CentsTheme.colors.label)
        Note(about)
    }
}
