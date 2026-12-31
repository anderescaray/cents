package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import java.time.LocalDate
import java.time.YearMonth

/** Marks where a contribution ends because its person was taken out, and not because anybody agreed it. */
internal const val STOPPED = "stopped:"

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
    return resolved.household.ledger
        .filter { it.kind == HouseKind.PLAN && it.memberId == person }
        .groupBy { it.accountId }
        .values
        .fold(left.copy(gone = gone + person, rules = stopped)) { space, rates ->
            space.stopContribution(person, rates, today, by)
        }
}

/**
 * Ends what [person] puts into one account every month, whose [rates] come oldest first. This month
 * still counts once its day has come, and a change agreed for later never happens.
 */
private fun Space.stopContribution(
    person: String,
    rates: List<HouseEntry>,
    today: LocalDate,
    by: String,
): Space {
    val month = YearMonth.from(today)
    val current = rates.lastOrNull { it.month <= month }
    val due =
        current != null &&
            minOf(LocalDate.parse(current.date).dayOfMonth, month.lengthOfMonth()) <= today.dayOfMonth
    val end = if (due) month.plusMonths(1).atDay(1) else today
    val (before, later) = rates.partition { it.month < YearMonth.from(end) }
    val cancelled = later.fold(this) { space, plan -> space.without(plan.id) }
    val last = before.lastOrNull()
    if (last == null || last.cents == 0L) return cancelled
    val stop = HouseEntry(HouseKind.PLAN, last.accountId, 0, end.toString(), memberId = person, by = by)
    return cancelled.save(stop.copy(id = STOPPED + stop.id))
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
