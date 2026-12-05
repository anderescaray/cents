package io.github.anderescaray.cents.ui.feature.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsSheet
import io.github.anderescaray.cents.ui.components.IconBadge
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme

/**
 * What each part of Settings is for, opened from the round *?* in its header.
 *
 * Settings itself shows names and switches only, so it can be scanned; the explanations live here,
 * one per part, in the order the screen shows them and with the same icon where the row has one.
 */
@Composable
internal fun SettingsHelpSheet(onDismiss: () -> Unit) {
    CentsSheet(
        title = stringResource(R.string.settings_help),
        onDismiss = onDismiss,
        closeLabel = stringResource(R.string.action_close),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingL),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = CentsDimens.screenMargin, vertical = CentsDimens.spacingL)
                    .testTag(SETTINGS_HELP_SHEET_TAG),
        ) {
            Text(
                text = stringResource(R.string.settings_help_intro),
                style = CentsTheme.typography.callout,
                color = CentsTheme.colors.secondaryLabel,
            )
            HELP_TOPICS.forEach { topic -> HelpTopicRow(topic) }
        }
    }
}

@Composable
private fun HelpTopicRow(topic: HelpTopic) {
    Row(horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingM)) {
        IconBadge(iconRes = topic.icon, color = CentsTheme.colors.accent)
        Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingXs)) {
            Text(
                text = stringResource(topic.title),
                style = CentsTheme.typography.headline,
                color = CentsTheme.colors.label,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(topic.body),
                style = CentsTheme.typography.callout,
                color = CentsTheme.colors.secondaryLabel,
            )
        }
    }
}

private class HelpTopic(
    @param:StringRes val title: Int,
    @param:StringRes val body: Int,
    @param:DrawableRes val icon: Int,
)

private val HELP_TOPICS =
    listOf(
        HelpTopic(R.string.settings_categories, R.string.settings_help_categories, R.drawable.ic_tab_transactions),
        HelpTopic(R.string.settings_subscriptions, R.string.settings_help_subscriptions, R.drawable.ic_calendar),
        HelpTopic(R.string.settings_groups, R.string.settings_help_groups, R.drawable.ic_tab_home),
        HelpTopic(R.string.settings_capture, R.string.settings_help_capture, R.drawable.ic_arrow_down),
        HelpTopic(R.string.settings_figures_header, R.string.settings_help_figures, R.drawable.ic_wallet),
        HelpTopic(R.string.tab_investments, R.string.settings_help_investment_reminder, R.drawable.ic_tab_investments),
        HelpTopic(R.string.settings_section_data, R.string.settings_help_data, R.drawable.ic_transfer),
        HelpTopic(R.string.drive_backup_section, R.string.settings_help_drive, R.drawable.ic_arrow_up),
        HelpTopic(R.string.settings_language, R.string.settings_help_language, R.drawable.ic_tab_settings),
    )

/** Tags the help's scrolling column, so a test can find a topic in it. */
internal const val SETTINGS_HELP_SHEET_TAG = "settingsHelpSheet"
