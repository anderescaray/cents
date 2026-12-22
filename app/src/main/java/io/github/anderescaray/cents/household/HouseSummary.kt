package io.github.anderescaray.cents.household

import java.time.YearMonth

internal data class PotPosition(
    val name: String,
    val saved: Long,
    val target: Long,
)

internal data class AccountSummary(
    val rows: List<HouseEntry>,
    val balance: Long,
    val pots: Map<String, PotPosition>,
) {
    val free = balance - pots.values.sumOf { it.saved }
}

internal fun List<HouseEntry>.summary(accountId: String): AccountSummary {
    val rows = filter { it.accountId == accountId || it.destination == accountId }
    val pots = mutableMapOf<String, PotPosition>()
    rows.forEach { row ->
        when (row.kind) {
            HouseKind.POT -> pots[row.pot] = PotPosition(row.name, 0, row.cents)
            HouseKind.CLOSE_POT -> pots.remove(row.pot)
            else -> pots[row.pot]?.let { pots[row.pot] = it.copy(saved = it.saved + row.reserved) }
        }
    }
    return AccountSummary(rows, rows.sumOf { it.cashChange(accountId) }, pots)
}

internal data class HouseReport(
    val categories: Map<String, Long>,
    val budgets: Map<String, Long>,
    val groups: Map<String, Long>,
) {
    val spent = categories.values.sum()
}

/** Caps apply to the entire household and continue until changed. Groups span multiple months. */
internal fun List<HouseEntry>.report(month: YearMonth): HouseReport {
    val budgets =
        filter { it.kind == HouseKind.BUDGET && it.month <= month }
            .associate { it.category to it.cents }
            .filterValues { it > 0 }
    val byCategory =
        filter { it.spent > 0 && it.month == month }
            .groupBy { it.category }
            .mapValues { it.value.sumOf(HouseEntry::spent) }
    val groups =
        filter { it.group.isNotBlank() && it.spent > 0 }
            .groupBy { it.group }
            .mapValues { it.value.sumOf(HouseEntry::spent) }
    return HouseReport(byCategory, budgets, groups)
}
