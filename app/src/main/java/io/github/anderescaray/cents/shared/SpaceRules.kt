package io.github.anderescaray.cents.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.feature.recurring.frequencyLabel
import io.github.anderescaray.cents.ui.util.medium
import java.time.LocalDate

/** What comes round by itself. Turning one off leaves what it already wrote where it is. */
@Composable
internal fun SpaceRules(
    space: Space,
    vm: SharedViewModel,
    joint: Boolean = false,
) {
    val today = LocalDate.now()
    val live = space.rules.values.filter { it.accountId.isNotBlank() == joint && it.next(today) != null }
    if (live.isEmpty()) return
    var stopping by remember { mutableStateOf<SharedRule?>(null) }
    CentsListSection(header = stringResource(R.string.sh_recurring)) {
        live.forEachIndexed { index, rule ->
            CentsListRow(
                title = rule.title,
                subtitle =
                    listOfNotNull(frequencyLabel(rule.frequency, rule.everyDays), rule.next(today)?.medium())
                        .joinToString(" · "),
                value = displayEuros(rule.cents),
                leading = { space.CategoryMark(rule.category) },
                showSeparator = index != live.lastIndex,
                onClick = { stopping = rule },
            )
        }
    }
    stopping?.let { rule ->
        CentsAlert(
            title = rule.title,
            message = stringResource(R.string.sh_recurring_stop_note),
            confirmLabel = stringResource(R.string.sh_recurring_stop),
            onConfirm = {
                stopping = null
                vm.change(space) { it.copy(rules = it.rules + (rule.id to rule.copy(end = today.toString()))) }
            },
            onDismiss = { stopping = null },
            dismissLabel = stringResource(R.string.sh_close),
            destructive = true,
        )
    }
}
