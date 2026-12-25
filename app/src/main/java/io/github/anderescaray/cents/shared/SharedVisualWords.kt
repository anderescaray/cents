package io.github.anderescaray.cents.shared

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.theme.CentsTheme

/** Which way [cents] goes, in words and without the figure. Positive is owed to the owner. */
@Composable
internal fun pendingLabel(cents: Long): String =
    stringResource(
        when {
            cents > 0L -> R.string.sh_visual_owed
            cents < 0L -> R.string.sh_visual_owe
            else -> R.string.sh_visual_settled
        },
    )

/** What stands with one person, whose name is already beside it. */
@Composable
internal fun duePhrase(due: Long): String =
    when {
        due > 0L -> stringResource(R.string.sh_visual_due_in, displayEuros(due))
        due < 0L -> stringResource(R.string.sh_visual_due_out, displayEuros(-due))
        else -> stringResource(R.string.sh_visual_settled)
    }

/** What both sides come to. A net of nothing is a figure, never *settled*: both may be pending. */
@Composable
internal fun netPhrase(pending: Pending): String {
    val net = pending.net
    return when {
        net > 0L -> stringResource(R.string.sh_visual_net_in, displayEuros(net))
        net < 0L -> stringResource(R.string.sh_visual_net_out, displayEuros(-net))
        else -> stringResource(R.string.sh_visual_net_zero, displayEuros(0L))
    }
}

@Composable
internal fun pendingColor(cents: Long): Color =
    when {
        cents > 0L -> CentsTheme.colors.positiveText
        cents < 0L -> CentsTheme.colors.destructiveText
        else -> CentsTheme.colors.secondaryLabel
    }
