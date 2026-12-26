package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind

/** Whether [entry] is about the joint account [id], on either side of it. */
private fun HouseEntry.touches(id: String) = accountId == id || (kind == HouseKind.TRANSFER && destination == id)

/**
 * The space without its joint account [id] and everything written on it. A transfer with another
 * account that stays is kept, because the money did move in that one.
 */
internal fun Space.withoutAccount(id: String): Space {
    val others = household.accounts.mapTo(mutableSetOf()) { it.id } - id
    val entries =
        household.entries.filter { entry ->
            !entry.touches(id) ||
                (entry.kind == HouseKind.TRANSFER && (entry.accountId in others || entry.destination in others))
        }
    return copy(
        household = household.copy(entries = entries),
        rules = rules.filterValues { it.accountId != id },
        // What the space is belongs to an administrator. With no account left, its page goes too.
        isHouse = isHouse && (others.isNotEmpty() || !admin),
    )
}

/** An administrator can delete any account. Anybody else, one that nothing has been written on yet. */
internal fun Space.canDeleteAccount(id: String): Boolean =
    admin || household.entries.none { it.kind != HouseKind.OPEN && it.touches(id) }
