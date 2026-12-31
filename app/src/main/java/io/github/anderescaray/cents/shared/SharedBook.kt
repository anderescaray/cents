package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.domain.model.Frequency
import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.household.Household
import io.github.anderescaray.cents.sharedsync.Batch
import io.github.anderescaray.cents.sharedsync.Peer
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.util.UUID

internal fun newId() = UUID.randomUUID().toString()

/** The same text gives the same id on every phone, for things two of them can create at once. */
internal fun stableId(text: String): String = UUID.nameUUIDFromBytes(text.toByteArray()).toString()

/** Stable id for the device-local bilateral direct-people ledger. Never synced to Supabase. */
internal const val DIRECT_LEDGER_ID = "direct-people-ledger"

/** Deduplicated contact visible on this phone: canonical id, display name, and aliased member ids. */
data class ContactEntry(
    val id: String,
    val name: String,
    val memberIds: Set<String>,
)

/** Every space on this phone, and what this phone alone knows about them. */
data class SharedBook(
    /** Who the owner is in every space. Never derived from a name. */
    val selfId: String,
    val spaces: Map<String, Space> = emptyMap(),
    val settings: BookSettings = BookSettings(),
) {
    val aliases get() = settings.aliases

    /** What is pending for the owner, everywhere. The one place every screen takes its figures from. */
    val totals: SharedTotals by lazy { computeTotals() }

    fun people(): Map<String, String> =
        spaces.values
            .sortedByDescending { it.direct }
            .flatMap { it.members.entries }
            .associate { it.toPair() }
            .minus(selfId)

    fun contacts(): List<ContactEntry> {
        val all = people()
        return all.keys
            .groupBy(::contact)
            .filter { (canonical, ids) -> ids.any(::isListed) || !totals.with(canonical).settled }
            .map { (canonical, ids) ->
                val name = all[canonical] ?: all.getValue(ids.first())
                ContactEntry(canonical, name, ids.toSet())
            }.sortedWith(compareBy<ContactEntry> { placeOf(it.id) }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

    /** Not taken off the list by the owner, nor out of every space they were in. */
    private fun isListed(id: String): Boolean = id !in settings.hidden && spaces.values.any { id in it.present }

    /** Where the owner put [person] among the people, under any of their entries, and last if nowhere. */
    fun placeOf(person: String): Int =
        settings.people.indexOfFirst { contact(it) == contact(person) }.takeIf { it >= 0 } ?: Int.MAX_VALUE

    fun contact(id: String) = aliases[id] ?: id

    fun link(
        from: String,
        to: String,
    ): SharedBook {
        val target = contact(to)
        if (from == target || selfId in setOf(from, target)) return this
        val linked = aliases.mapValues { if (it.value == from) target else it.value } + (from to target)
        return copy(settings = settings.copy(aliases = linked))
    }

    fun unlink(person: String): SharedBook = copy(settings = settings.copy(aliases = aliases - person))

    /** Balances come from each group's suggested payments, not from gross shares. */
    fun balancesWith(person: String): Map<String, Long> =
        spaces
            .mapValues { (_, space) ->
                space.payments().sumOf { payment ->
                    when {
                        payment.from == selfId && contact(payment.to) == person -> -payment.cents
                        payment.to == selfId && contact(payment.from) == person -> payment.cents
                        else -> 0L
                    }
                }
            }.filterValues { it != 0L }

    /** Net balance with [person] across direct (outside-space) ledgers only. */
    fun directBalanceWith(person: String): Long =
        balancesWith(person)
            .filterKeys { spaces[it]?.direct == true }
            .values
            .sum()

    /** Ensures the local bilateral direct ledger exists and includes every entry in [people]. */
    internal fun withDirectPeople(
        people: Map<String, String>,
        youLabel: String,
    ): SharedBook {
        val ownerName = settings.name.ifBlank { youLabel }
        val existing = spaces[DIRECT_LEDGER_ID]
        val mergedMembers =
            buildMap {
                if (existing != null) putAll(existing.members)
                putIfAbsent(selfId, ownerName)
                people.forEach { (id, name) ->
                    val clean = name.trim()
                    if (id != selfId && clean.isNotBlank()) putIfAbsent(id, clean)
                }
            }
        val directSpace =
            existing?.copy(
                members = mergedMembers,
                local = existing.local.copy(direct = true, owner = selfId),
            ) ?: Space(
                id = DIRECT_LEDGER_ID,
                name = "",
                members = mergedMembers,
                local = LocalState(direct = true, owner = selfId),
            )
        // Whoever something is written with is on the list again.
        val used = people.keys.mapTo(mutableSetOf(), ::contact)
        return copy(
            spaces = spaces + (DIRECT_LEDGER_ID to directSpace),
            settings = settings.copy(hidden = settings.hidden.filterTo(mutableSetOf()) { contact(it) !in used }),
        )
    }

    /** The spaces in the owner's order: the ones never moved come after, in the order they were made. */
    val ordered: List<Space> get() {
        val place = settings.order.withIndex().associate { it.value to it.index }
        return spaces.values.sortedBy { place[it.id] ?: Int.MAX_VALUE }
    }
}

/** What this phone keeps to itself. None of it is ever sent to a space. */
@Serializable
data class BookSettings(
    /** One person under two entries: the entry, and the one it is shown as. */
    val aliases: Map<String, String> = emptyMap(),
    val order: List<String> = emptyList(),
    /** The personal category last used for each space category. */
    val categories: Map<String, Long> = emptyMap(),
    /** The name typed for the last space, to offer it for the next. */
    val name: String = "",
    /** Spaces listed by what happened last in them rather than in [order]. */
    val byActivity: Boolean = false,
    /** Who the owner last split with in a space, by space, when they asked for it to be remembered. */
    val participants: Map<String, Set<String>> = emptyMap(),
    /** Movements the owner said are not the repayment they looked like. */
    val dismissed: Set<Long> = emptySet(),
    /** People in the order the owner put them, first the one they are with most. */
    val people: List<String> = emptyList(),
    /** Entries taken out of a space that the owner said were not them, though the name is the same. */
    val strangers: Set<String> = emptySet(),
    /** Entries the owner took off the list of people, while nothing is pending with them. */
    val hidden: Set<String> = emptySet(),
)

enum class SpaceAlert { EXPENSE, PAYMENT, MEMBER }

/** One space's settings on this phone. None of it is ever sent. */
@Serializable
data class LocalState(
    val archived: Boolean = false,
    /** Shown on Home. */
    val pinned: Boolean = false,
    /** Kept at the top of Shared, which says nothing about Home. */
    val favorite: Boolean = false,
    /** Two people's debts, listed under the person rather than as a space. */
    val direct: Boolean = false,
    /** Owner id for a bilateral direct-people ledger; non-owner members never owe each other. */
    val owner: String = "",
    /** The owner's own limits for their share, by category. The blank one is for everything. */
    val budgets: Map<String, Long> = emptyMap(),
    val alerts: Set<SpaceAlert> = SpaceAlert.entries.toSet(),
    /** True once the space lives on the service too. */
    val linked: Boolean = false,
    /** The service no longer lets this phone in, or its keys are gone. What it had is kept. */
    val lost: Boolean = false,
    val admin: Boolean = true,
    /** Which of [peers] this phone is. */
    val user: String = "",
    val peers: List<Peer> = emptyList(),
    val cursor: Long = 0L,
    /** The [RECORD_KINDS] this phone knew when it last read the space from the beginning. */
    val kinds: Int = 0,
    /** Records changed here and not yet named in a batch. */
    val dirty: Set<String> = emptySet(),
    val outbox: Batch? = null,
    /** Generated charges somebody deleted, so that no rule writes them again. */
    val removed: Set<String> = emptySet(),
    /** Generated charges changed here, which must replace what the rule wrote. */
    val edited: Set<String> = emptySet(),
    /** The personal category that what the owner puts into this household goes under. */
    val contributions: Long? = null,
    /** What the bank said about joint movements this phone captured. It is never sent. */
    val heard: Map<String, String> = emptyMap(),
)

/** A name and a look shared by the space. An entry names its category by this id. */
@Serializable
data class SpaceCategory(
    val id: String,
    val name: String,
    val emoji: String = "",
    val color: Int = 0,
    val archived: Boolean = false,
)

/**
 * A space as it stands: what everybody in it has, and in [local] what only this phone knows.
 *
 * Over detekt's function limit: one small edit per kind of record, each a copy and nothing else.
 */
@Suppress("TooManyFunctions")
data class Space(
    val id: String,
    val name: String,
    val members: Map<String, String>,
    val isHouse: Boolean = false,
    val icon: String = "",
    val household: Household = Household(),
    val expenses: Map<String, SharedExpense> = emptyMap(),
    val categories: Map<String, SpaceCategory> = emptyMap(),
    val rules: Map<String, SharedRule> = emptyMap(),
    /** A joint limit for the whole life of the space. */
    val budget: Long = 0L,
    /** People who say they are an entry already in the space: who asks, and which entry. */
    val claims: Map<String, String> = emptyMap(),
    /** Entries an administrator confirmed to be a connected person: the entry, and who it is. */
    val merges: Map<String, String> = emptyMap(),
    /** Whoever was taken out and still has a name on something. See [present]. */
    val gone: Set<String> = emptySet(),
    val currency: String = "EUR",
    val local: LocalState = LocalState(),
) {
    val linked get() = local.linked
    val admin get() = !linked || local.admin
    val archived get() = local.archived
    val direct get() = local.direct

    /** Changes that have not reached the service yet. */
    val pending get() = linked && (local.dirty.isNotEmpty() || local.outbox != null)

    fun local(change: LocalState.() -> LocalState) = copy(local = local.change())

    /** The same space, for an owner who was [before] in it and is [now] from here on. */
    internal fun asPerson(
        before: String,
        now: String,
    ): Space =
        if (before == now || before !in members) {
            this
        } else {
            copy(
                members = members + (now to members.getValue(before)),
                merges = merges + (before to now),
                local =
                    local.copy(
                        owner = if (local.owner == before) now else local.owner,
                        peers = local.peers.filter { it.person != before },
                    ),
            )
        }

    fun save(expense: SharedExpense): Space {
        require(expense.payer in members && members.keys.containsAll(expense.shares.keys))
        return copy(expenses = expenses + (expense.id to expense))
    }

    fun remove(expense: SharedExpense): Space = copy(expenses = expenses - expense.id)

    /** Without the expense, payment or joint movement called [record]. */
    fun without(record: String): Space =
        copy(
            expenses = expenses - record,
            household = household.copy(entries = household.entries.filter { it.id != record }),
        )

    /** Saves something whose category was typed, under the category of that name. */
    fun saveNamed(expense: SharedExpense): Space =
        withCategory(expense.category).let { (space, id) -> space.save(expense.copy(category = id)) }

    fun saveNamed(entry: HouseEntry): Space =
        withCategory(entry.category).let { (space, id) -> space.save(entry.copy(category = id)) }

    /** The people with a phone in the space. */
    val connected: Set<String> get() = local.peers.mapTo(mutableSetOf()) { it.person }

    /** Who is in the space now. Somebody taken out who joins again is back without anybody saying so. */
    val present: Map<String, String> by lazy {
        if (gone.isEmpty()) members else members.filterKeys { it !in gone || it in connected }
    }

    /** Whose names are taken: [present], and after them whoever an administrator could bring back. */
    val nameable: Map<String, String> get() = if (admin) present + members.filterKeys { it in gone } else present

    /** Everyone whose name nothing in the space depends on. */
    fun isUnused(person: String): Boolean =
        person !in connected && person !in merges.values &&
            expenses.values.none { it.payer == person || person in it.shares } &&
            rules.values.none { it.payer == person || person in it.shares } &&
            household.entries.none { it.memberId == person }

    fun save(entry: HouseEntry): Space =
        stopsReplacedBy(entry).fold(this) { space, id -> space.without(id) }.let {
            it.copy(household = it.household.put(entry))
        }

    /** What is agreed with somebody who came back stands, whatever was to end when they were taken out. */
    private fun stopsReplacedBy(plan: HouseEntry): List<String> =
        if (plan.kind != HouseKind.PLAN || plan.cents == 0L) {
            emptyList()
        } else {
            resolved.household.entries
                .filter { it.id.startsWith(STOPPED) && it.accountId == plan.accountId && it.date >= plan.date }
                .filter { it.memberId == plan.memberId }
                .map { it.id }
        }

    fun categoryName(id: String): String = categories[id]?.name ?: id

    /** The category called [name], made if there is none. Two phones making it make the same one. */
    fun withCategory(name: String): Pair<Space, String> {
        val clean = name.trim()
        val known =
            categories[name] ?: categories.values.find { it.name.equals(clean, ignoreCase = true) && !it.archived }
        if (known != null || clean.isEmpty()) return this to known?.id.orEmpty()
        val made = SpaceCategory(stableId("$id/category/${clean.lowercase()}"), clean)
        return copy(categories = categories + (made.id to made)) to made.id
    }

    /** What to show and to add up: every confirmed entry under the person it turned out to be. */
    val resolved: Space by lazy { if (merges.isEmpty()) complete() else merged().complete() }

    private fun merged(): Space {
        // An entry whose phone is let in again is somebody apart once more, or it would show nobody as its owner.
        val merges = merges.filterKeys { it !in connected }

        fun who(id: String): String = generateSequence(id) { merges[it] }.take(merges.size + 1).last()

        fun Map<String, Long>.combined() =
            entries.groupBy({ who(it.key) }, { it.value }).mapValues { (_, amounts) -> amounts.sum() }
        return copy(
            members = members.filterKeys { it !in merges },
            expenses =
                expenses
                    .filterValues { !it.settlement || who(it.payer) != who(it.shares.keys.first()) }
                    .mapValues { (_, it) -> it.copy(payer = who(it.payer), shares = it.shares.combined()) },
            rules = rules.mapValues { (_, it) -> it.copy(payer = who(it.payer), shares = it.shares.combined()) },
            household = Household(household.entries.map { it.copy(memberId = who(it.memberId)) }),
            claims = claims.filterValues { it !in merges },
        )
    }

    /** An expense can arrive before, or outlive, the person it names. It still has to add up. */
    private fun complete(): Space {
        val named = expenses.values.flatMapTo(mutableSetOf()) { it.shares.keys + it.payer }
        household.entries.mapNotNullTo(named) { entry -> entry.memberId.takeIf { it.isNotBlank() } }
        val missing = named - members.keys
        return if (missing.isEmpty()) this else copy(members = members + missing.associateWith { "?" })
    }

    fun balances(): Map<String, Long> = standing

    /** Kept with the space, which never changes: a list asks for it once a row. */
    private val standing: Map<String, Long> by lazy {
        val result = members.mapValues { 0L }.toMutableMap()
        expenses.values.forEach { expense ->
            val sign = if (expense.refund) -1 else 1
            result[expense.payer] = Math.addExact(result.getValue(expense.payer), sign * expense.cents)
            expense.shares.forEach { (id, amount) ->
                result[id] = Math.subtractExact(result.getValue(id), sign * amount)
            }
        }
        result
    }

    fun payments(): List<Payment> = proposed

    private val proposed: List<Payment> by lazy {
        val amounts = balances()
        if (direct && local.owner.isNotBlank()) {
            directPayments(amounts, local.owner)
        } else {
            simplifiedPayments(amounts)
        }
    }

    private fun directPayments(
        amounts: Map<String, Long>,
        owner: String,
    ): List<Payment> =
        amounts.entries
            .filter { (id, balance) -> id != owner && balance != 0L }
            .sortedWith(compareBy<Map.Entry<String, Long>> { it.value }.thenBy { it.key })
            .map { (id, balance) ->
                if (balance < 0L) {
                    Payment(from = id, to = owner, cents = -balance)
                } else {
                    Payment(from = owner, to = id, cents = balance)
                }
            }

    private fun simplifiedPayments(amounts: Map<String, Long>): List<Payment> {
        val creditors = amounts.filterValues { it > 0 }.toMutableMap()
        return buildList {
            amounts
                .filterValues { it < 0 }
                .entries
                .sortedWith(
                    compareBy<Map.Entry<String, Long>> { it.value }.thenBy { it.key },
                ).forEach { (debtor, balance) ->
                    var owed = -balance
                    while (owed > 0) {
                        val creditor =
                            creditors.entries.maxWith(
                                compareBy<Map.Entry<String, Long>> { it.value == owed }
                                    .thenBy { it.value }
                                    .thenBy { it.key },
                            )
                        val payment = minOf(creditor.value, owed)
                        add(Payment(debtor, creditor.key, payment))
                        owed -= payment
                        if (creditor.value == payment) {
                            creditors.remove(creditor.key)
                        } else {
                            creditor.setValue(creditor.value - payment)
                        }
                    }
                }
        }
    }

    /** Purchases less what shops gave back, for everyone or, with [person], for their share. */
    fun spent(
        person: String? = null,
        category: String? = null,
    ): Long =
        expenses.values
            .filter { !it.settlement && (category == null || it.category == category) }
            .sumOf { (if (it.refund) -1 else 1) * (if (person == null) it.cents else it.shares[person] ?: 0L) }
}

data class Payment(
    val from: String,
    val to: String,
    val cents: Long,
) {
    fun settle(
        amount: Long,
        by: String = "",
        date: LocalDate = LocalDate.now(),
    ): SharedExpense {
        require(amount in 1..cents)
        return SharedExpense(
            newId(),
            "",
            amount,
            from,
            mapOf(to to amount),
            settlement = true,
            date = date.toString(),
            by = by,
        )
    }
}

@Serializable
data class SharedExpense(
    val id: String,
    val title: String,
    val cents: Long,
    val payer: String,
    val shares: Map<String, Long>,
    val category: String = "",
    val settlement: Boolean = false,
    val date: String = LocalDate.now().toString(),
    /** Money a shop gave back: [payer] received it, and everybody's share goes down. */
    val refund: Boolean = false,
    /** Who wrote it down, so that their own phone does not announce it to them. */
    val by: String = "",
) {
    init {
        require(cents > 0 && shares.isNotEmpty())
        require(shares.values.all { it >= 0 } && shares.values.fold(0L, Math::addExact) == cents)
        require(!settlement || (shares.size == 1 && !refund))
        LocalDate.parse(date)
    }

    val day: LocalDate get() = LocalDate.parse(date)
}

/**
 * A charge that comes round for the space. Every phone writes the ones that have fallen due, each
 * under an id made of the rule and the day, so however many phones do it there is one charge.
 */
@Serializable
data class SharedRule(
    val id: String,
    val title: String,
    val cents: Long,
    /** Who pays it. Blank when a joint account does. */
    val payer: String,
    val shares: Map<String, Long>,
    val frequency: Frequency,
    val start: String,
    val everyDays: Int? = null,
    /** The last day it applies, which is how it is turned off without touching what it wrote. */
    val end: String? = null,
    val category: String = "",
    val accountId: String = "",
) {
    init {
        require(cents > 0 && title.isNotBlank())
        require(accountId.isNotBlank() || shares.values.fold(0L, Math::addExact) == cents)
        LocalDate.parse(start)
        end?.let(LocalDate::parse)
    }
}

/** Allocate remainder cents in the same order on every phone. */
fun equalShares(
    cents: Long,
    participants: Set<String>,
): Map<String, Long> {
    require(cents >= 0 && participants.isNotEmpty())
    return participants
        .sorted()
        .mapIndexed { index, id ->
            id to cents / participants.size + if (index < cents % participants.size) 1L else 0L
        }.toMap()
}

internal fun SharedExpense.usesExactShares(): Boolean = shares != equalShares(cents, shares.keys)

/** Signed effect of this direct entry on what [personIds] owe the owner (+ they owe you, - you owe them). */
internal fun SharedExpense.impactWith(personIds: Set<String>): Long {
    val sign = if (refund) -1L else 1L
    val paidByPerson = if (payer in personIds) cents else 0L
    val personShare = shares.entries.sumOf { (member, amount) -> if (member in personIds) amount else 0L }
    return sign * (personShare - paidByPerson)
}

private val spending = setOf(HouseKind.EXPENSE, HouseKind.ADVANCE)

/** Joint movements nobody has filed yet. */
val Space.unfiled: List<HouseEntry>
    get() = household.ledger.filter { it.kind in spending && it.category.isBlank() }
