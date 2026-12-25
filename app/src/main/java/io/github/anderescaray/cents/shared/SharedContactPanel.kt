package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsSheet
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme

/**
 * A sheet whose cards float on the canvas, as they do on a screen. With [dirty], every way out of it
 * asks first. What is typed must be held outside [content]: refusing to leave draws the sheet again.
 */
@Composable
internal fun PanelSheet(
    title: String,
    close: () -> Unit,
    closeLabel: String = stringResource(R.string.action_cancel),
    dirty: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var asking by remember { mutableStateOf(false) }
    // Dragged down and then kept, the sheet would stay where the finger left it. A new one does not.
    var opened by remember { mutableIntStateOf(0) }
    val scroll = rememberScrollState()
    key(opened) {
        CentsSheet(title, { if (dirty) asking = true else close() }, closeLabel) {
            val canvas = CentsTheme.colors.groupedBackground
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        // On past its own edge, so that the strip under the gesture bar is canvas too.
                        .drawBehind { drawRect(canvas, size = Size(size.width, size.height * 2)) }
                        .verticalScroll(scroll)
                        .padding(vertical = CentsDimens.sectionSpacing),
                verticalArrangement = Arrangement.spacedBy(CentsDimens.sectionSpacing),
                content = content,
            )
        }
    }
    if (asking) {
        CentsAlert(
            title = stringResource(R.string.sh_contacts_discard),
            message = stringResource(R.string.sh_contacts_discard_note),
            confirmLabel = stringResource(R.string.sh_contacts_discard_yes),
            onConfirm = {
                asking = false
                close()
            },
            onDismiss = {
                asking = false
                opened++
            },
            dismissLabel = stringResource(R.string.sh_contacts_discard_no),
            destructive = true,
        )
    }
}
