package io.github.anderescaray.cents.household

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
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
    val ledger: List<HouseEntry> get() {
        val removed = entries.filter { it.kind == HouseKind.VOID }.mapTo(mutableSetOf()) { it.destination }
        return entries
            .filter { it.kind != HouseKind.VOID && it.id !in removed }
            .sortedWith(compareBy(HouseEntry::date, HouseEntry::recordedAt, HouseEntry::id))
    }

    val accounts: List<JointAccount> get() =
        ledger
            .filter { it.kind == HouseKind.OPEN }
            .map { JointAccount(it.accountId, it.name) }

    val categories: List<String> get() = ledger.map { it.category }.filter { it.isNotBlank() }.distinct()

    val balanceCents: Long get() = ledger.sumOf { it.cashChange(it.accountId).takeUnlessTransfer(it.kind) }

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
}

private fun Long.takeUnlessTransfer(kind: HouseKind): Long = if (kind == HouseKind.TRANSFER) 0L else this

/** Rate changes only apply from their own month onward. Newer credits cover older obligations first. */
fun List<HouseEntry>.contribution(
    memberId: String,
    through: YearMonth,
): Contribution {
    val rows = filter { it.memberId == memberId && it.month <= through }
    val plans = rows.filter { it.kind == HouseKind.PLAN }
    val due =
        plans
            .mapIndexed { index, plan ->
                val end = plans.getOrNull(index + 1)?.month ?: through.plusMonths(1)
                ChronoUnit.MONTHS.between(plan.month, end) * plan.cents
            }.sum()
    val rate = plans.lastOrNull()?.cents ?: 0L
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
