package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.searchKey

/** Who the list of people is narrowed to. Somebody owed and owing at once is under both. */
internal enum class PeopleFilter(
    val label: Int,
    /** What an empty list means under it. */
    val nobody: Int,
) {
    ALL(R.string.sh_contacts_all, R.string.sh_people_empty),
    OWE_ME(R.string.sh_contacts_owe_me, R.string.sh_contacts_nobody_owes),
    I_OWE(R.string.sh_contacts_i_owe, R.string.sh_contacts_owe_nobody),
    SETTLED(R.string.sh_contacts_settled, R.string.sh_contacts_nobody_settled),
    ;

    /** *Settled* asks whether anything is pending, never whether it nets to nothing. */
    fun takes(pending: Pending): Boolean =
        when (this) {
            ALL -> true
            OWE_ME -> pending.incoming > 0L
            I_OWE -> pending.outgoing > 0L
            SETTLED -> pending.settled
        }
}

/** One person of the list, and what stands with them. */
internal data class PersonLine(
    val contact: ContactEntry,
    val pending: Pending,
)

/**
 * Everybody in the order the owner gave them. Whoever has no place in it comes after, with something
 * pending first, by the name they have on this phone.
 */
internal fun SharedBook.peopleLines(): List<PersonLine> =
    contacts()
        .map { PersonLine(it, totals.with(it.id)) }
        .sortedWith(
            compareBy({
                placeOf(it.contact.id)
            }, { it.pending.settled }, { it.contact.name.searchKey() }, { it.contact.id }),
        )

/** The lines [filter] takes whose name holds [query], case and accents aside. */
internal fun List<PersonLine>.narrowed(
    query: String,
    filter: PeopleFilter,
): List<PersonLine> {
    val wanted = query.searchKey()
    return filter {
        filter.takes(it.pending) &&
            it.contact.name
                .searchKey()
                .contains(wanted)
    }
}

/** Something recorded that both the owner and one other person are part of. */
internal data class SharedEvent(
    val space: Space,
    val expense: SharedExpense,
    /**
     * What it did to what stands between the two, positive in the owner's favour. Null in a space of
     * more than two, where who pays whom is only settled for the whole group.
     */
    val change: Long?,
) {
    val key: String get() = "${space.id}/${expense.id}"
}

/** Everything the owner and [contact] are both in, newest first, each record once whatever its alias. */
internal fun SharedBook.eventsWith(contact: ContactEntry): List<SharedEvent> =
    spaces.values
        .flatMap { space ->
            val between = space.direct || space.members.size == 2
            space.expenses.values
                .filter { it.involves(setOf(selfId)) && it.involves(contact.memberIds) }
                .map { SharedEvent(space, it, if (between) it.impactWith(contact.memberIds) else null) }
        }.sortedWith(compareByDescending<SharedEvent> { it.expense.date }.thenByDescending { it.expense.id })

private fun SharedExpense.involves(people: Set<String>): Boolean =
    payer in people || shares.any { (id, cents) -> cents > 0L && id in people }

/** The spaces both are in, in the owner's order. */
internal fun SharedBook.spacesWith(contact: ContactEntry): List<Space> =
    ordered.filter { space -> !space.direct && contact.memberIds.any { it in space.members } }

/**
 * Whether [due] is the group's arithmetic rather than a bill: nobody in it bought anything for the
 * one paying, so the two may wonder why it is asked.
 */
internal fun Space.simplifies(due: Due): Boolean =
    !direct && members.size > 2 &&
        expenses.values.none {
            !it.settlement && it.payer == due.payment.to && (it.shares[due.payment.from] ?: 0L) > 0L
        }

/** Other entries whose name could be the same person's: the same name, or one of them only the first. */
internal fun SharedBook.alikeTo(contact: ContactEntry): List<ContactEntry> {
    val name = contact.name.words()
    return contacts().filter { other -> other.id != contact.id && couldBeOne(name, other.name.words()) }
}

private fun couldBeOne(
    one: List<String>,
    other: List<String>,
): Boolean =
    one.isNotEmpty() && other.isNotEmpty() &&
        (one == other || (minOf(one.size, other.size) == 1 && one.first() == other.first()))

internal fun String.words(): List<String> = searchKey().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

/** What stands individually with this very entry, which is what a new debt with it changes. */
internal fun SharedBook.individualWith(personId: String): Long =
    totals.dues.filter { it.spaceId == DIRECT_LEDGER_ID && it.other == personId }.sumOf { it.signed }
