package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Transaction
import io.github.anderescaray.cents.ui.components.CentsCard
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.AmountEntry
import io.github.anderescaray.cents.ui.util.medium

/** For a card of rows, which bring their own margins. */
internal val NoPadding = PaddingValues(0.dp)

/** A warning with what can be done about it. It is read out, because it can appear while typing. */
@Composable
internal fun NoticeCard(
    text: String,
    ways: @Composable ColumnScope.() -> Unit,
) {
    CentsCard(Modifier.screenMargin()) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingM)) {
            Row(horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingM)) {
                Icon(
                    painterResource(R.drawable.ic_shared_warning),
                    contentDescription = null,
                    tint = CentsTheme.colors.warning,
                    modifier = Modifier.size(24.dp),
                )
                Text(
                    text,
                    Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    style = CentsTheme.typography.subhead,
                    color = CentsTheme.colors.label,
                )
            }
            ways()
        }
    }
}

/**
 * An amount to type, with what it is still said over it once there is a figure. With [always] the
 * words are there from the start, for the one amount a form is about.
 */
@Composable
internal fun AmountRow(
    value: String,
    label: String,
    separated: Boolean,
    modifier: Modifier = Modifier,
    always: Boolean = false,
    onChange: (String) -> Unit,
) {
    if (always || value.isNotEmpty()) {
        Note(
            label,
            Modifier.padding(
                start = CentsDimens.rowHorizontalPadding,
                end = CentsDimens.rowHorizontalPadding,
                top = CentsDimens.spacingM,
            ),
        )
    }
    CentsTextField(
        AmountEntry.toTypedText(value),
        { onChange(AmountEntry.sanitize(it)) },
        if (always) AmountEntry.toTypedText(NO_AMOUNT) else label,
        // The label over it is a text of its own, so the field says what it is too.
        modifier.semantics { contentDescription = label },
        numeric = true,
        showSeparator = separated,
    )
}

/** As it is typed, so that it is written with this phone's own separator. */
private const val NO_AMOUNT = "0.00"

/** Why the button is grey. What already has a notice of its own is not said twice. */
@Composable
internal fun BlockReason(block: PaymentBlock?) {
    val reason =
        when (block) {
            PaymentBlock.CHOOSE -> R.string.sh_payments_choose
            PaymentBlock.CHANGED -> R.string.sh_payments_check
            PaymentBlock.NO_AMOUNT -> R.string.sh_payments_no_amount
            PaymentBlock.EXCESS -> R.string.sh_payments_excess_choose
            PaymentBlock.EXCESS_BOOKED -> R.string.sh_payments_excess_booked
            PaymentBlock.GONE, PaymentBlock.TOO_SMALL, null -> return
        }
    Note(stringResource(reason), Modifier.screenMargin())
}

/** The bank's own figures: they are what they are, and nothing here changes them. */
@Composable
internal fun BankMovement(
    movement: Transaction,
    apart: Boolean,
) {
    CentsListSection(
        header = stringResource(R.string.sh_payments_bank),
        footer = stringResource(if (apart) R.string.sh_payments_bank_apart else R.string.sh_payments_bank_note),
    ) {
        SharedRow(
            title = movement.note?.ifBlank { null } ?: stringResource(R.string.sh_payments_bank_unnamed),
            subtitle = movement.date.medium(),
            amount = displayEuros(movement.amount.minorUnits),
            showSeparator = false,
        )
    }
}
