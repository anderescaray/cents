package io.github.anderescaray.cents.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.IconBadge
import io.github.anderescaray.cents.ui.theme.CentsTheme
import java.time.LocalDate

/** How many of its expenses still come round by themselves. A joint account's have their own list. */
internal fun Space.recurring(today: LocalDate = LocalDate.now()): Int =
    rules.values.count { it.accountId.isBlank() && it.next(today) != null }

/** The charges that come round, one tap away instead of standing between the owner and the list. */
@Composable
internal fun RecurringRow(
    space: Space,
    vm: SharedViewModel,
) {
    val live = remember(space) { space.recurring() }
    var open by rememberSaveable { mutableStateOf(false) }
    CentsListSection {
        SharedRow(
            stringResource(R.string.sh_detail_recurring, live),
            leading = { IconBadge(R.drawable.ic_shared_repeat, CentsTheme.colors.accent) },
            showChevron = true,
            showSeparator = false,
        ) { open = true }
    }
    if (open) {
        OnboardingSheet(stringResource(R.string.sh_detail_recurring_title), { open = false }) { SpaceRules(space, vm) }
    }
}
