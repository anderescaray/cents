package io.github.anderescaray.cents.shared

import android.content.Intent
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.ButtonStyle
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.components.LocalHideAmounts
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme

internal const val REMINDER_TEXT_TAG = "sharedReminderText"

/**
 * A short message about [due], for the owner to change and to send with whatever app they choose.
 * It carries the name the space already knows, the amount and the space, and nothing else.
 */
@Composable
internal fun ReminderSheet(
    space: Space,
    due: Due,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val hidden = LocalHideAmounts.current
    // Sending an amount the owner has hidden takes seeing it first, on purpose.
    var shown by remember { mutableStateOf(!hidden) }
    var edited by rememberSaveable { mutableStateOf<String?>(null) }
    val amount = if (shown) euros(due.cents) else displayEuros(due.cents)
    val text =
        edited ?: stringResource(R.string.sh_payments_reminder, space.members[due.other].orEmpty(), amount, space.name)
    PanelSheet(stringResource(R.string.sh_payments_remind_title), close, dirty = edited != null) {
        CentsListSection(footer = stringResource(R.string.sh_payments_remind_note)) {
            if (shown) {
                CentsTextField(
                    text,
                    { edited = it },
                    stringResource(R.string.sh_payments_remind_title),
                    Modifier.testTag(REMINDER_TEXT_TAG),
                    multiline = true,
                )
            } else {
                Text(
                    text,
                    Modifier.padding(CentsDimens.spacingL),
                    style = CentsTheme.typography.body,
                    color = CentsTheme.colors.secondaryLabel,
                )
            }
        }
        if (!shown) {
            CentsButton(
                stringResource(R.string.sh_payments_show_amount),
                { shown = true },
                Modifier.screenMargin(),
                style = ButtonStyle.TINTED,
            )
        }
        CentsButton(
            stringResource(R.string.sh_payments_share_reminder),
            {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text.trim())
                context.startActivity(Intent.createChooser(send, null))
                close()
            },
            Modifier.screenMargin(),
            enabled = shown && text.isNotBlank(),
        )
    }
}
