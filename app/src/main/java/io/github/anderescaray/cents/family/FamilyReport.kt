package io.github.anderescaray.cents.family

import io.github.anderescaray.cents.domain.model.LinkRole
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.model.TransactionDetails
import io.github.anderescaray.cents.domain.model.TransactionFilter
import io.github.anderescaray.cents.domain.model.TransactionKind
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
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject

/** How far back a reader sees. Enough for a year against the one before, and small enough to send. */
private const val MONTHS_SHARED = 24L

@Serializable
data class Figure(
    val label: String,
    val cents: Long,
    val emoji: String = "",
)

@Serializable
data class CashFlow(
    val date: String,
    val account: String,
    val category: String,
    /** Negative for spending, and already less what other people paid back. */
    val cents: Long,
    val emoji: String = "",
    /** Money between the family's own pockets: it moved, but nobody earned or spent it. */
    val internal: Boolean = false,
)

/** What one person lets another see. Read-only by construction: it is a copy, not the books. */
@Serializable
data class FamilyReport(
    val name: String,
    val total: Long,
    val accounts: List<Figure> = emptyList(),
    val investments: List<Figure> = emptyList(),
    val budgets: List<Figure> = emptyList(),
    val recurring: List<Figure> = emptyList(),
    val movements: List<CashFlow> = emptyList(),
    val currency: String = "EUR",
) {
    init {
        require(currency == "EUR")
    }

    internal fun of(month: YearMonth) = movements.filter { it.date.startsWith("$month-") }

    internal fun income(month: YearMonth) = of(month).filter { !it.internal && it.cents > 0 }.sumOf { it.cents }

    internal fun expenses(month: YearMonth) = -of(month).filter { !it.internal && it.cents < 0 }.sumOf { it.cents }

    internal fun categories(month: YearMonth): List<Figure> =
        of(month)
            .filter { !it.internal && it.cents < 0 }
            .groupBy { it.category }
            .map { (name, rows) -> Figure(name, -rows.sumOf { it.cents }, rows.first().emoji) }
            .sortedByDescending { it.cents }
}

internal data class FamilyTotals(
    val worth: Long,
    val income: Long,
    val expenses: Long,
)

/** The joint accounts once, and everybody's own on top. Money between the two cancels out. */
internal fun consolidate(
    household: Household,
    reports: List<FamilyReport>,
    month: YearMonth,
): FamilyTotals {
    val joint = household.ledger.filter { it.month == month }
    return FamilyTotals(
        worth = household.balanceCents + reports.sumOf { it.total },
        income = joint.filter { it.kind == HouseKind.INCOME }.sumOf { it.cents } + reports.sumOf { it.income(month) },
        expenses = joint.sumOf { it.spent } + reports.sumOf { it.expenses(month) },
    )
}

/**
 * Builds what the owner shows from their own books. Written out field by field rather than taken
 * from a backup, so that nothing goes along by accident: not the notes, which hold what the bank
 * wrote, nor the groups, their limits or anybody else's spaces.
 */
class FamilyProjection
    @Inject
    constructor(
        private val accounts: AccountRepository,
        private val investments: PortfolioRepository,
        private val budgets: BudgetRepository,
        private val categories: CategoryRepository,
        private val recurring: RecurringRuleRepository,
        private val transactions: TransactionRepository,
        private val clock: Clock,
    ) {
        internal suspend fun snapshot(name: String): FamilyReport {
            val balances = accounts.observeAccountsWithBalances().first().filter { it.balance.isEuro }
            val positions = investments.observePositions().first().filter { it.isOpen && it.value.isEuro }
            val labels = categories.observeAllCategories().first().associateBy { it.id }
            val since = LocalDate.now(clock).withDayOfMonth(1).minusMonths(MONTHS_SHARED - 1)
            return FamilyReport(
                name = name,
                total = netWorthOf(balances, positions)?.total?.minorUnits ?: 0L,
                accounts = balances.map { Figure(it.account.name, it.balance.minorUnits) },
                investments = positions.map { Figure(it.holding.name, it.value.minorUnits) },
                budgets =
                    budgets.observeBudgets().first().filter { it.limit.isEuro }.map {
                        val category = labels[it.categoryId]
                        Figure(category?.name.orEmpty(), it.limit.minorUnits, category?.emoji.orEmpty())
                    },
                recurring =
                    recurring.observeRules().first().filter { it.active && it.amount.isEuro }.map {
                        val sign = if (it.kind == TransactionKind.EXPENSE) -1 else 1
                        Figure(it.name, sign * it.amount.minorUnits)
                    },
                movements =
                    transactions
                        .observeTransactions(
                            TransactionFilter(from = since),
                        ).first()
                        .mapNotNull(::flow),
            )
        }

        private fun flow(item: TransactionDetails): CashFlow? {
            val row = item.transaction
            if (row.movesNoIncomeOrExpense || !row.amount.isEuro) return null
            val kept = row.amount.minorUnits - (item.refunded?.minorUnits ?: 0L)
            return CashFlow(
                date = row.date.toString(),
                account = item.accountName,
                category = item.categoryName.orEmpty(),
                cents = if (row.kind == TransactionKind.EXPENSE) -kept else kept,
                emoji = item.categoryEmoji.orEmpty(),
                internal = item.linkRole in betweenPockets,
            )
        }

        private companion object {
            val betweenPockets = setOf(LinkRole.ADVANCE, LinkRole.CONTRIBUTION, LinkRole.RECEIVED)
        }
    }

private val Money.isEuro get() = currency == "EUR"
