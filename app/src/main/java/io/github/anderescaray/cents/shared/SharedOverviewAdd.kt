package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.IconBadge
import io.github.anderescaray.cents.ui.theme.CentsTheme

/**
 * What can be added from where the owner is, the likeliest first and always spelled out: the same
 * button adds a movement of their own everywhere else, so that is the last thing it offers here.
 */
@Composable
internal fun AddSheet(
    /** The space on screen, if there is one. */
    space: Space?,
    page: SpacePage?,
    people: Boolean,
    spaces: List<Space>,
    invites: Boolean,
    actions: AddActions,
    close: () -> Unit,
) = OnboardingSheet(stringResource(R.string.sh_overview_add), close, stringResource(R.string.action_cancel)) {
    Column {
        when {
            space != null -> {
                ExpenseTo(space, page == SpacePage.ACCOUNT) { actions.expense(space) }
            }

            people -> {
                AddRow(R.string.sh_overview_add_debt, R.string.sh_overview_add_debt_note, R.drawable.ic_shared_person) {
                    actions.debt()
                }
            }

            spaces.isEmpty() -> {
                val note = R.string.sh_overview_create_or_join.takeIf { invites }
                AddRow(R.string.sh_createflow_create, note, R.drawable.ic_shared_trip, open = actions::createSpace)
            }

            else -> {
                spaces.forEach { each -> ExpenseTo(each, account = false) { actions.expense(each) } }
                AddRow(R.string.sh_createflow_create, null, R.drawable.ic_shared_trip, open = actions::createSpace)
            }
        }
        AddRow(
            R.string.sh_overview_add_own,
            R.string.sh_overview_add_own_note,
            R.drawable.ic_wallet,
            last = true,
            open = actions::movement,
        )
    }
}

/** What the capsule's add button can lead to from Shared. */
internal interface AddActions {
    fun expense(space: Space)

    fun createSpace()

    fun debt()

    fun movement()
}

/** Beside a joint account an expense could be either, so there it says it leaves the account alone. */
@Composable
private fun ExpenseTo(
    space: Space,
    account: Boolean,
    open: () -> Unit,
) {
    val title = if (account) R.string.sh_overview_add_split else R.string.sh_overview_add_expense
    OpenRow(
        stringResource(title, space.name),
        subtitle = if (account) stringResource(R.string.sh_overview_add_split_note) else null,
        leading = { SpaceBadge(space) },
        onClick = open,
    )
}

@Composable
private fun AddRow(
    title: Int,
    note: Int?,
    icon: Int,
    last: Boolean = false,
    open: () -> Unit,
) = OpenRow(
    stringResource(title),
    subtitle = note?.let { stringResource(it) },
    leading = { IconBadge(icon, CentsTheme.colors.accent) },
    last = last,
    onClick = open,
)
