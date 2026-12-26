package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.tappable
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme

/** A debt this movement looks like the paying of. It is asked, never supposed, and *no* is remembered. */
@Composable
internal fun Suggestions(
    meeting: Meeting,
    vm: SharedViewModel,
) {
    val offers = meeting.suggestions
    var reviewing by rememberSaveable { mutableStateOf<String?>(null) }
    if (offers.isEmpty()) return
    val ignore = { vm.configure { it.copy(dismissed = it.dismissed + meeting.movement.id) } }
    CentsListSection {
        val only = offers.singleOrNull()
        if (only != null) {
            OneSuggestion(meeting, only, { reviewing = only.due.key }, ignore)
        } else {
            SeveralSuggestions(meeting, offers, { reviewing = it }, ignore)
        }
    }
    offers.find { it.due.key == reviewing }?.let { offer ->
        PaymentSheet(meeting.book, listOf(offer.due), vm, { reviewing = null }, meeting.movement, offer.due)
    }
}

@Composable
private fun OneSuggestion(
    meeting: Meeting,
    offer: ReturnSuggestion,
    review: () -> Unit,
    ignore: () -> Unit,
) {
    val question = if (meeting.paying) R.string.sh_movement_is_payment else R.string.sh_movement_is_return
    SharedRow(
        title = stringResource(question, offer.contact.name),
        subtitle = "${placeOf(meeting.book, offer.due)} · ${duePhrase(offer.due.signed)}",
        leading = { PersonBadge(offer.contact.name, offer.contact.id) },
        showSeparator = false,
    )
    Row(
        Modifier.fillMaxWidth().padding(
            start = CentsDimens.rowHorizontalPadding + CentsDimens.badgeSize + CentsDimens.spacingM,
            end = CentsDimens.rowHorizontalPadding,
        ),
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingXl),
    ) {
        Action(R.string.sh_movement_review, CentsTheme.colors.accentText, review)
        Action(R.string.sh_movement_ignore, CentsTheme.colors.secondaryLabel, ignore)
    }
}

@Composable
private fun SeveralSuggestions(
    meeting: Meeting,
    offers: List<ReturnSuggestion>,
    review: (String) -> Unit,
    ignore: () -> Unit,
) {
    Column(Modifier.padding(top = CentsDimens.spacingM)) {
        val question = if (meeting.paying) R.string.sh_movement_are_payments else R.string.sh_movement_are_returns
        PartTitle(stringResource(question), Inset)
        offers.forEach { offer ->
            SharedRow(
                title = offer.contact.name,
                subtitle = "${placeOf(meeting.book, offer.due)} · ${duePhrase(offer.due.signed)}",
                leading = { PersonBadge(offer.contact.name, offer.contact.id) },
                showChevron = true,
                onClick = { review(offer.due.key) },
            )
        }
        Row(Inset) { Action(R.string.sh_movement_ignore, CentsTheme.colors.secondaryLabel, ignore) }
    }
}

@Composable
private fun Action(
    label: Int,
    color: Color,
    onClick: () -> Unit,
) = Text(stringResource(label), Modifier.tappable(onClick), style = CentsTheme.typography.callout, color = color)
