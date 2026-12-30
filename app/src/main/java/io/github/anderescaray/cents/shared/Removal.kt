package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import java.time.LocalDate

/** Whether taking [person] out of the space leaves their name on what already happened. */
internal fun Space.keepsHistoryOf(person: String): Boolean = !forgettingPhones(person).isUnused(person)

/**
 * The space without [person]. Somebody nothing depends on is simply gone. Anybody else keeps their
 * expenses and what is still to be paid, because it happened, but is offered for nothing new, and
 * nothing that comes round charges them again.
 */
internal fun Space.expel(
    person: String,
    today: LocalDate,
    by: String,
): Space {
    val left =
        forgettingPhones(person).copy(claims = claims.filter { (who, entry) -> who != person && entry != person })
    if (left.isUnused(person)) return left.copy(members = members - person, gone = gone - person)
    // Rules are stored under the entry they were written with, which may since have been merged.
    val involved = resolved.rules.filterValues { it.payer == person || person in it.shares }.keys
    val stopped =
        rules.mapValues { (id, rule) ->
            val live = rule.end == null || LocalDate.parse(rule.end) > today
            if (id in involved && live) rule.copy(end = today.toString()) else rule
        }
    val plans =
        resolved.household.ledger
            .filter { it.kind == HouseKind.PLAN && it.memberId == person }
            .associateBy { it.accountId }
            .values
            .filter { it.cents > 0 }
    return plans.fold(left.copy(gone = gone + person, rules = stopped)) { space, plan ->
        val date = maxOf(today, LocalDate.parse(plan.date)).toString()
        space.save(HouseEntry(HouseKind.PLAN, plan.accountId, 0, date, memberId = person, by = by))
    }
}

/** Before the service says so, as if their phones were already out. */
internal fun Space.forgettingPhones(person: String) = local { copy(peers = peers.filter { it.person != person }) }

/** [person] back among those something new can be split with. */
internal fun Space.readmit(
    person: String,
    name: String,
): Space = copy(members = members + (person to name), gone = gone - person)

/**
 * Takes [contact] off this phone's list of people. What they share a space for stays as it was, and
 * they come back to the list by themselves if anything is ever pending with them.
 */
internal fun SharedBook.forget(contact: ContactEntry): SharedBook {
    val ledger = spaces[DIRECT_LEDGER_ID]
    val unused = contact.memberIds.filterTo(mutableSetOf()) { ledger?.isUnused(it) == true }
    val left = if (ledger == null) spaces else spaces + (ledger.id to ledger.copy(members = ledger.members - unused))
    val still = contact.memberIds.filter { id -> left.values.any { id in it.members } }
    return copy(spaces = left, settings = settings.copy(hidden = settings.hidden + still))
}
