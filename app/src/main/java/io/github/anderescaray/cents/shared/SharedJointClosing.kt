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
    )
}

/** Whether the first joint account can be added here. What the space is belongs to an administrator. */
internal val Space.canOpenAccount: Boolean
    get() = !direct && household.accounts.isEmpty() && (isHouse || admin)

/** With its first joint account, or one more. The page of the accounts comes with it. */
internal fun Space.withAccount(opened: HouseEntry): Space = copy(isHouse = isHouse || admin).save(opened)

/** An administrator can delete any account. Anybody else, one that nothing has been written on yet. */
internal fun Space.canDeleteAccount(id: String): Boolean =
    admin || household.entries.none { it.kind != HouseKind.OPEN && it.touches(id) }
