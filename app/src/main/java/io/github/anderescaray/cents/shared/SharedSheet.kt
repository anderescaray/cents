package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsSheet
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme

/**
 * A sheet whose title stays clear of the word that closes it. With large text on a narrow phone the
 * two would be drawn over each other, so the title goes on a line of its own under them.
 */
@Composable
internal fun SharedSheet(
    title: String,
    close: () -> Unit,
    closeLabel: String = stringResource(R.string.action_cancel),
    content: @Composable () -> Unit,
) {
    val fits = titleFits(title, closeLabel)
    CentsSheet(if (fits) title else "", onDismiss = close, closeLabel = closeLabel) {
        Column {
            if (!fits) {
                Heading(
                    title,
                    Modifier
                        .screenMargin()
                        .padding(bottom = CentsDimens.spacingS)
                        .semantics { heading() },
                )
            }
            content()
        }
    }
}

/** Whether a centred [title] clears the word [beside] it. */
@Composable
private fun titleFits(
    title: String,
    beside: String,
): Boolean {
    val measurer = rememberTextMeasurer()
    val style = CentsTheme.typography.headline
    val half =
        with(LocalDensity.current) {
            LocalConfiguration.current.screenWidthDp.dp
                .toPx() / 2
        }
    val margins = with(LocalDensity.current) { (CentsDimens.screenMargin + CentsDimens.spacingS).toPx() }
    val taken = measurer.measure(title, style).size.width / 2 + measurer.measure(beside, style).size.width
    return taken + margins <= half
}
