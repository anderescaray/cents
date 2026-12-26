package io.github.anderescaray.cents.household

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class HouseholdTest {
    private val first = "2026-03-01"
    private val month = YearMonth.parse("2026-03")
    private val start = Household().append(HouseEntry(HouseKind.OPEN, "a", 100_000, first, "A"))
    private val plan = start.append(HouseEntry(HouseKind.PLAN, "a", 50_000, first, memberId = "m"))

    @Test
    fun thisMonthsDepositClearsOlderArrears() {
        val april = month.plusMonths(1)
        val part = plan.append(HouseEntry(HouseKind.DEPOSIT, "a", 30_000, "2026-04-01", memberId = "m"))
        assertEquals(mapOf(month to 20_000L), part.ledger.arrears("m", april))
        val paid = part.append(HouseEntry(HouseKind.DEPOSIT, "a", 70_000, "2026-04-02", memberId = "m"))
        assertEquals(emptyMap<YearMonth, Long>(), paid.ledger.arrears("m", april))
        assertEquals(100_000L, paid.ledger.deposited("m", april))
        assertEquals(0L, paid.ledger.deposited("m", month))
        assertEquals(0L, paid.ledger.contribution("m", april).due)
    }

    @Test
    fun anAdvanceCountsOnceAgainstBothTheTargetAndTheBudget() {
        val spent = plan.advance("a", "m", 8_000, LocalDate.parse(first), "Food", "bank-1")
        assertEquals(spent, spent.advance("a", "m", 8_000, LocalDate.parse(first), "Food", "bank-1"))
        assertEquals(42_000L, spent.ledger.contribution("m", month).due)
        assertEquals(8_000L, spent.ledger.report(month).spent)
        assertEquals(100_000L, spent.balanceCents)
        val paid = spent.append(HouseEntry(HouseKind.DEPOSIT, "a", 42_000, first, memberId = "m"))
        assertEquals(0L, paid.ledger.contribution("m", month).due)
        assertEquals(142_000L, paid.balanceCents)
        assertEquals(8_000L, paid.ledger.report(month).spent)
    }

    @Test
    fun changingAMonthlyTargetDoesNotRewritePastDues() {
        val revised = plan.append(HouseEntry(HouseKind.PLAN, "a", 30_000, "2026-04-01", memberId = "m"))
        val status = revised.ledger.contribution("m", month.plusMonths(1))
        assertEquals(50_000L, status.previousDue)
        assertEquals(80_000L, status.due)
        assertEquals(0L, revised.ledger.contribution("other", month).due)
    }

    @Test
    fun surplusCreditsCanBeRepaidOrCarriedAcrossMonths() {
        val paid = plan.advance("a", "m", 80_000, LocalDate.parse(first), "Furniture", "bank-1")
        assertEquals(30_000L, paid.ledger.contribution("m", month).credit)
        assertEquals(20_000L, paid.ledger.contribution("m", month.plusMonths(1)).due)
        val refunded = paid.append(HouseEntry(HouseKind.REFUND, "a", 30_000, first, memberId = "m"))
        assertEquals(50_000L, refunded.ledger.contribution("m", month.plusMonths(1)).due)
        assertEquals(70_000L, refunded.balanceCents)
    }

    @Test
    fun householdTransfersAreNeutralAndVoidOnBothSides() {
        val transfer = HouseEntry(HouseKind.TRANSFER, "a", 25_000, first, destination = "b")
        val sent = start.append(HouseEntry(HouseKind.OPEN, "b", 0, first, "B")).append(transfer)
        assertEquals(75_000L, sent.balance("a"))
        assertEquals(25_000L, sent.balance("b"))
        assertEquals(100_000L, sent.balanceCents)
        val reversed = sent.append(HouseEntry(HouseKind.VOID, "b", 0, first, destination = transfer.id))
        assertEquals(100_000L, reversed.balance("a"))
        assertEquals(0L, reversed.balance("b"))
        assertEquals(reversed, Json.decodeFromString<Household>(Json.encodeToString(reversed)))
    }

    @Test
    fun spendingCanCreateAShortfallWithoutSilentlyTakingMoneyFromOtherPots() {
        val reserved =
            start
                .append(HouseEntry(HouseKind.POT, "a", 100_000, first, pot = "p", recordedAt = 1))
                .append(HouseEntry(HouseKind.RESERVE, "a", 80_000, first, pot = "p", recordedAt = 2))
        assertEquals(start.balanceCents, reserved.balanceCents)
        val spent =
            reserved
                .append(HouseEntry(HouseKind.EXPENSE, "a", 25_000, "2026-03-10", category = "Food"))
                .append(HouseEntry(HouseKind.EXPENSE, "a", 5_000, "2026-03-11", category = "Train", pot = "p"))
        val summary = spent.ledger.summary("a")
        assertEquals(70_000L, spent.balanceCents)
        assertEquals(-5_000L, summary.free)
        assertEquals(75_000L, summary.pots.getValue("p").saved)
        val closed = spent.append(HouseEntry(HouseKind.CLOSE_POT, "a", 0, "2026-03-12", pot = "p"))
        assertEquals(70_000L, closed.ledger.summary("a").free)
    }
}
