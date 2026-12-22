package io.github.anderescaray.cents.family

import io.github.anderescaray.cents.domain.repository.AccountRepository
import io.github.anderescaray.cents.domain.repository.BudgetRepository
import io.github.anderescaray.cents.domain.repository.CategoryRepository
import io.github.anderescaray.cents.domain.repository.PortfolioRepository
import io.github.anderescaray.cents.domain.repository.RecurringRuleRepository
import io.github.anderescaray.cents.domain.repository.TransactionRepository
import io.github.anderescaray.cents.domain.usecase.netWorthOf
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.household.Household
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import java.time.YearMonth
import javax.inject.Inject

@Serializable
internal data class Figure(
    val label: String,
    val cents: Long,
)

@Serializable
internal data class CashFlow(
    val date: String,
    val label: String,
    val cents: Long,
    val source: String,
)

@Serializable
internal data class FamilyReport(
    val name: String,
    val total: Long,
    val accounts: List<Figure>,
    val investments: List<Figure>,
    val budgets: List<Figure>,
    val recurring: List<Figure>,
    val movements: List<CashFlow>,
    val currency: String = "EUR",
) {
    init {
        require(currency == "EUR")
    }
}

internal data class FamilyTotals(
    val worth: Long,
    val income: Long,
    val expenses: Long,
)

internal fun consolidate(
    household: Household,
    reports: List<FamilyReport>,
    month: YearMonth,
): FamilyTotals {
    val ledger = household.ledger
    val joint = ledger.filter { it.month == month }
    val advances = ledger.filter { it.kind == HouseKind.ADVANCE }.mapTo(hashSetOf()) { it.id }
    val personal =
        reports.flatMap { it.movements }.filter {
            it.date.startsWith("$month-") && "advance:${it.source}" !in advances
        }
    return FamilyTotals(
        household.balanceCents + reports.sumOf { it.total },
        joint.filter { it.kind == HouseKind.INCOME }.sumOf { it.cents } +
            personal.sumOf { it.cents.coerceAtLeast(0) },
        joint.sumOf { it.spent } - personal.sumOf { it.cents.coerceAtMost(0) },
    )
}

/** A purpose-built projection. Never serialize a backup, private notes, capture data or group records. */
class FamilyProjection
    @Inject
    constructor(
        private val accounts: AccountRepository,
        private val investments: PortfolioRepository,
        private val budgets: BudgetRepository,
        private val categories: CategoryRepository,
        private val recurring: RecurringRuleRepository,
        private val transactions: TransactionRepository,
    ) {
        internal suspend fun snapshot(
            self: String,
            name: String,
        ): FamilyReport {
            val balances = accounts.observeAccountsWithBalances().first()
            val positions = investments.observePositions().first().filter { it.isOpen }
            val labels = categories.observeAllCategories().first().associate { it.id to it.name }
            val total = netWorthOf(balances, positions)?.total
            require(total?.currency == "EUR" || (balances.isEmpty() && positions.isEmpty()))
            return FamilyReport(
                name = name,
                total = total?.minorUnits ?: 0L,
                accounts = balances.map { Figure(it.account.name, it.balance.minorUnits) },
                investments = positions.map { Figure(it.holding.name, it.value.minorUnits) },
                budgets =
                    budgets.observeBudgets().first().filter { it.limit.currency == "EUR" }.map {
                        Figure(labels[it.categoryId].orEmpty(), it.limit.minorUnits)
                    },
                recurring =
                    recurring.observeRules().first().filter { it.active && it.amount.currency == "EUR" }.map {
                        Figure(it.name, it.amount.minorUnits)
                    },
                movements =
                    transactions.observeTransactions().first().mapNotNull { item ->
                        val row = item.transaction
                        if (row.movesNoIncomeOrExpense || row.amount.currency != "EUR") return@mapNotNull null
                        val label = listOfNotNull(item.accountName, item.categoryName).joinToString(" · ")
                        CashFlow(row.date.toString(), label, row.signedAmount.minorUnits, "$self-${row.id}")
                    },
            )
        }
    }
