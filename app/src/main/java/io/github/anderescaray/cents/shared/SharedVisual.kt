package io.github.anderescaray.cents.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsCard
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme

/** What is still to come in and to go out: the card Shared, a person and a space all open with. */
@Composable
internal fun PendingSummary(
    pending: Pending,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val spoken = spokenPending(pending)
    CentsCard(modifier, onClick = onClick) {
        // One phrase, set inside the card so that a tappable one is still a button.
        Column(
            Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken },
            verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
        ) {
            when {
                pending.settled -> {
                    WithChevron(onClick != null) { AllSettled() }
                }

                pending.bothWays -> {
                    BothWays(pending, onClick != null)
                }

                else -> {
                    WithChevron(onClick != null) {
                        PendingSide(pending.net, CentsTheme.typography.display)
                    }
                }
            }
        }
    }
}

@Composable
private fun spokenPending(pending: Pending): String =
    when {
        pending.settled -> {
            stringResource(R.string.sh_visual_all_settled)
        }

        pending.bothWays -> {
            stringResource(
                R.string.sh_visual_spoken_both,
                displayEuros(pending.incoming),
                displayEuros(pending.outgoing),
                netPhrase(pending),
            )
        }

        pending.incoming > 0L -> {
            stringResource(R.string.sh_visual_spoken_in, displayEuros(pending.incoming))
        }

        else -> {
            stringResource(R.string.sh_visual_spoken_out, displayEuros(pending.outgoing))
        }
    }

@Composable
private fun BothWays(
    pending: Pending,
    chevron: Boolean,
) {
    Halves(
        first = { PendingSide(pending.incoming, CentsTheme.typography.title1) },
        second = { PendingSide(-pending.outgoing, CentsTheme.typography.title1) },
    )
    Box(Modifier.fillMaxWidth().height(CentsDimens.separatorThickness).background(CentsTheme.colors.separator))
    WithChevron(chevron) {
        Text(netPhrase(pending), style = CentsTheme.typography.subhead, color = CentsTheme.colors.secondaryLabel)
    }
}

/** One side: which way in words, and the amount without a sign. */
@Composable
private fun PendingSide(
    signed: Long,
    style: TextStyle,
) {
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingXs)) {
        Text(pendingLabel(signed), style = CentsTheme.typography.footnote, color = CentsTheme.colors.secondaryLabel)
        LeadAmount(displayEuros(if (signed < 0L) -signed else signed), style, pendingColor(signed))
    }
}

@Composable
private fun AllSettled() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
    ) {
        Icon(
            painterResource(R.drawable.ic_shared_settled),
            contentDescription = null,
            tint = CentsTheme.colors.positiveText,
            modifier = Modifier.size(24.dp),
        )
        Text(
            stringResource(R.string.sh_visual_all_settled),
            style = CentsTheme.typography.headline,
            color = CentsTheme.colors.label,
        )
    }
}

@Composable
private fun WithChevron(
    shown: Boolean,
    content: @Composable () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
    ) {
        Box(Modifier.weight(1f)) { content() }
        if (shown) Chevron()
    }
}

@Composable
internal fun Chevron() {
    Icon(
        painterResource(R.drawable.ic_chevron_right),
        contentDescription = null,
        tint = CentsTheme.colors.tertiaryLabel,
        modifier = Modifier.size(16.dp),
    )
}

/** What stands with somebody before and after a payment, both signed as [Due.signed]. */
@Composable
internal fun StepLine(
    before: Long,
    after: Long,
    modifier: Modifier = Modifier,
) {
    val spoken = stringResource(R.string.sh_visual_spoken_step, duePhrase(before), duePhrase(after))
    Halves(
        first = { Step(R.string.sh_visual_before, before) },
        second = { Step(R.string.sh_visual_after, after) },
        modifier = modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken },
    )
}

@Composable
private fun Step(
    label: Int,
    cents: Long,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(label), style = CentsTheme.typography.footnote, color = CentsTheme.colors.secondaryLabel)
        Text(duePhrase(cents), style = CentsTheme.typography.headline, color = pendingColor(cents))
    }
}
