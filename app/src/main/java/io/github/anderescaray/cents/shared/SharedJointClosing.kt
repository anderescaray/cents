package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind

/** Whether [entry] is about the joint account [id], on either side of it. */
private fun HouseEntry.touches(id: String) = accountId == id || (kind == HouseKind.TRANSFER && destination == id)

/**
 * The space without its joint account [id] and everything written on it. While another one stays, so
 * do a transfer with it, because the money did move there, and the limits, which are for every account.
 */
internal fun Space.withoutAccount(id: String): Space {
    val others = household.accounts.mapTo(mutableSetOf()) { it.id } - id
    val entries =
        household.entries.mapNotNull { entry ->
            when {
                !entry.touches(id) -> entry
                entry.kind == HouseKind.TRANSFER -> entry.takeIf { it.accountId in others || it.destination in others }
                entry.kind == HouseKind.BUDGET -> others.firstOrNull()?.let { entry.copy(accountId = it) }
                else -> null
            }
        }
    return copy(
        household = household.copy(entries = entries),
        rules = rules.filterValues { it.accountId != id },
    )
}

/** Whether the first joint account is still to be added. */
internal val Space.canOpenAccount: Boolean
    get() = !direct && household.accounts.isEmpty()

/** The space, if its joint account [id] is still there: somebody may have deleted it while a form was open. */
internal fun Space.holding(id: String): Space = if (household.accounts.any { it.id == id }) this else throw Stale()

/** An administrator can delete any account. Anybody else, one that nothing has been written on yet. */
internal fun Space.canDeleteAccount(id: String): Boolean =
    admin ||
        (
            household.entries.none { it.kind != HouseKind.OPEN && it.touches(id) } &&
                rules.values.none { it.accountId == id }
        )
