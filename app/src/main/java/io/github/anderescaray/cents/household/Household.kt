package io.github.anderescaray.cents.household

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

/** One id per operation so two devices can append independently without replacing a balance. */
@Serializable
data class HouseEntry(
    val kind: HouseKind,
    val accountId: String,
    val cents: Long,
    val date: String,
    val name: String = "",
    val memberId: String = "",
    val category: String = "",
    val group: String = "",
    val pot: String = "",
    val destination: String = "",
    val id: String = UUID.randomUUID().toString(),
    val currency: String = "EUR",
    val recordedAt: Long = System.currentTimeMillis(),
    /** Who wrote it down, so that their own phone does not announce it to them. */
    val by: String = "",
    /** On a captured movement: what its notification comes to, hashed. Never the text itself. */
    val source: String = "",
    /** On a captured movement: when the bank announced it. */
    val capturedAt: Long = 0L,
    /** Somebody said this is not the same purchase as the one it was combined with. */
    val distinct: Boolean = false,
    /** An account's own mark. */
    val emoji: String = "",
) {
    init {
        require(cents >= 0 && currency == "EUR" && accountId.isNotBlank())
        LocalDate.parse(date)
    }

    val month: YearMonth get() = YearMonth.from(LocalDate.parse(date))

    val spent: Long get() =
        when (kind) {
            HouseKind.EXPENSE, HouseKind.ADVANCE -> cents
            else -> 0L
        }

    fun cashChange(account: String): Long =
        when {
            kind == HouseKind.TRANSFER && destination == account -> {
                cents
            }

            accountId != account -> {
                0L
            }

            else -> {
                when (kind) {
                    HouseKind.OPEN, HouseKind.INCOME, HouseKind.DEPOSIT, HouseKind.REPAY -> cents
                    HouseKind.TRANSFER, HouseKind.EXPENSE, HouseKind.PERSONAL, HouseKind.REFUND -> -cents
                    else -> 0L
                }
            }
        }

    val credit: Long get() =
        when (kind) {
            HouseKind.ADVANCE, HouseKind.DEPOSIT, HouseKind.WAIVE -> cents
            HouseKind.REFUND -> -cents
            else -> 0L
        }

    val reserved: Long get() =
        when (kind) {
            HouseKind.RESERVE -> cents
            HouseKind.RELEASE, HouseKind.EXPENSE -> -cents
            else -> 0L
        }
}

@Serializable
enum class HouseKind {
    OPEN,
    EXPENSE,
    INCOME,
    TRANSFER,
    DEPOSIT,
    ADVANCE,
    REFUND,
    PERSONAL,
    REPAY,
    PLAN,
    WAIVE,
    BUDGET,
    RESERVE,
    RELEASE,
    POT,
    CLOSE_POT,
    VOID,
}

data class JointAccount(
    val id: String,
    val name: String,
    val emoji: String = "",
)

data class Contribution(
    val monthly: Long,
    val previousDue: Long,
    val due: Long,
    val credit: Long,
    val personalDebt: Long,
)

@Serializable
data class Household(
    val entries: List<HouseEntry> = emptyList(),
) {
    /** Live entries with their duplicates still in, which only the review needs. */
    private val live: List<HouseEntry> by lazy {
        val removed = entries.filter { it.kind == HouseKind.VOID }.mapTo(mutableSetOf()) { it.destination }
        entries.filter { it.kind != HouseKind.VOID && it.id !in removed }
    }

    /** One bank movement two phones heard: what was hidden, and the entry that stands for both. */
    val combined: Map<HouseEntry, HouseEntry> by lazy { live.combined() }

    val ledger: List<HouseEntry> by lazy {
        (live - combined.keys).sortedWith(compareBy(HouseEntry::date, HouseEntry::recordedAt, HouseEntry::id))
    }

    /** Pairs that look like one purchase without being certain. Somebody has to say. */
    val suspects: List<Pair<HouseEntry, HouseEntry>> by lazy { ledger.suspects() }

    val accounts: List<JointAccount> by lazy {
        ledger.filter { it.kind == HouseKind.OPEN }.map { JointAccount(it.accountId, it.name, it.emoji) }
    }

    val categories: List<String> get() = ledger.map { it.category }.filter { it.isNotBlank() }.distinct()

    /** Only of the accounts still here: something can arrive about one that was deleted meanwhile. */
    val balanceCents: Long by lazy { accounts.map { it.id }.distinct().sumOf(::balance) }

    fun balance(accountId: String): Long = ledger.sumOf { it.cashChange(accountId) }

    fun advance(
        accountId: String,
        memberId: String,
        cents: Long,
        date: LocalDate,
        category: String,
        sourceId: String,
    ): Household {
        require(memberId.isNotBlank() && sourceId.isNotBlank() && cents > 0)
        require(accounts.any { it.id == accountId })
        val id = "advance:$sourceId"
        if (entries.any { it.id == id }) return this
        return append(
            HouseEntry(
                HouseKind.ADVANCE,
                accountId,
                cents,
                date.toString(),
                memberId = memberId,
                category = category,
                id = id,
            ),
        )
    }

    fun append(entry: HouseEntry): Household = copy(entries = entries + entry)

    /** Adds [entry], or replaces the one with its id. */
    fun put(entry: HouseEntry): Household =
        if (entries.none { it.id == entry.id }) {
            append(entry)
        } else {
            copy(entries = entries.map { if (it.id == entry.id) entry else it })
        }
}

/** What [memberId] agreed to pay each month up to [through], every account together. */
private fun List<HouseEntry>.commitments(
    memberId: String,
    through: YearMonth,
): Map<YearMonth, Long> {
    val plans = filter { it.kind == HouseKind.PLAN && it.memberId == memberId && it.month <= through }
    return buildMap {
        plans.groupBy { it.accountId }.values.forEach { rates ->
            rates.forEachIndexed { index, plan ->
                // A change applies from its own month onward, and leaves the months before alone.
                val end = rates.getOrNull(index + 1)?.month ?: through.plusMonths(1)
                generateSequence(plan.month) { it.plusMonths(1) }
                    .takeWhile { it < end }
                    .forEach { merge(it, plan.cents, Long::plus) }
            }
        }
    }.filterValues { it > 0 }.toSortedMap()
}

/** What [memberId] still owes, on the day of the month one of their contributions falls due. */
fun List<HouseEntry>.dueOn(
    memberId: String,
    day: LocalDate,
): Long {
    val month = YearMonth.from(day)
    val plans = filter { it.kind == HouseKind.PLAN && it.memberId == memberId && it.month <= month }
    val falls =
        plans.associateBy { it.accountId }.values.any {
            // The 31st falls on the last day of a shorter month.
            it.cents > 0 && minOf(LocalDate.parse(it.date).dayOfMonth, month.lengthOfMonth()) == day.dayOfMonth
        }
    return if (falls) contribution(memberId, month).due else 0L
}

/** The months still short, oldest first. Whatever was paid in covers the oldest ones first. */
fun List<HouseEntry>.missed(
    memberId: String,
    through: YearMonth,
): Map<YearMonth, Long> {
    var credit = filter { it.memberId == memberId && it.month <= through }.sumOf { it.credit }
    return commitments(memberId, through)
        .mapValues { (_, due) ->
            val covered = minOf(due, credit.coerceAtLeast(0))
            credit -= covered
            due - covered
        }.filterValues { it > 0 }
}

internal fun List<HouseEntry>.arrears(
    memberId: String,
    month: YearMonth,
) = missed(memberId, month).filterKeys { it < month }

internal fun List<HouseEntry>.deposited(
    memberId: String,
    month: YearMonth,
) = sumOf { if (it.kind == HouseKind.DEPOSIT && it.memberId == memberId && it.month == month) it.cents else 0L }

/** Newer credits cover older obligations first, and what is left over carries forward. */
fun List<HouseEntry>.contribution(
    memberId: String,
    through: YearMonth,
): Contribution {
    val rows = filter { it.memberId == memberId && it.month <= through }
    val due = commitments(memberId, through).values.sum()
    val rate =
        rows
            .filter { it.kind == HouseKind.PLAN }
            .associate { it.accountId to it.cents }
            .values
            .sum()
    val unpaid = due - rows.sumOf { it.credit }
    val personal = rows.filter { it.kind == HouseKind.PERSONAL }.sumOf { it.cents }
    val repaid = rows.filter { it.kind == HouseKind.REPAY }.sumOf { it.cents }
    return Contribution(
        monthly = rate,
        previousDue = (unpaid - rate).coerceAtLeast(0),
        due = unpaid.coerceAtLeast(0),
        credit = (-unpaid).coerceAtLeast(0),
        personalDebt = personal - repaid,
    )
}

private val zeroAllowed = setOf(HouseKind.BUDGET, HouseKind.PLAN, HouseKind.CLOSE_POT, HouseKind.POT)

internal fun validAmount(
    kind: HouseKind,
    raw: String,
    extra: HouseEntry,
    amount: Long,
): Boolean =
    when (kind) {
        HouseKind.CLOSE_POT -> true
        HouseKind.POT -> extra.name.isNotBlank()
        else -> raw.isNotBlank() && (amount > 0L || kind in zeroAllowed)
    }
