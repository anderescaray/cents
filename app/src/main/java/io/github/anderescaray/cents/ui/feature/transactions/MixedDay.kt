package io.github.anderescaray.cents.ui.feature.transactions

import io.github.anderescaray.cents.domain.model.TransactionDetails
import io.github.anderescaray.cents.shared.JointRow
import io.github.anderescaray.cents.shared.ONLY_MINE
import io.github.anderescaray.cents.shared.SharedGlance
import java.time.LocalDate

/** One day of the list, with the joint accounts' movements after the owner's own. */
internal data class MixedDay(
    val date: LocalDate,
    val items: List<TransactionDetails>,
    val joint: List<JointRow>,
)

internal fun TransactionsUiState.days(
    shared: SharedGlance,
    withJoint: Boolean,
    account: String?,
): List<MixedDay> {
    val rows =
        if (!withJoint || account == ONLY_MINE) {
            emptyList()
        } else {
            shared.movements.filter { (account == null || it.entry.accountId == account) && it.matches(query) }
        }
    val own = if (withJoint && account != null && account != ONLY_MINE) emptyList() else days
    val joint = rows.groupBy { it.date }
    val personal = own.associateBy { it.date }
    return (personal.keys + joint.keys).sortedDescending().map { date ->
        MixedDay(date, personal[date]?.items.orEmpty(), joint[date].orEmpty())
    }
}
