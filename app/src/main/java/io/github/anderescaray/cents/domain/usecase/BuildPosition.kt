package io.github.anderescaray.cents.domain.usecase

import io.github.anderescaray.cents.domain.model.Holding
import io.github.anderescaray.cents.domain.model.HoldingValue
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.model.Position
import io.github.anderescaray.cents.domain.model.Sale
import io.github.anderescaray.cents.domain.model.Trade
import io.github.anderescaray.cents.domain.model.TradeSide
import io.github.anderescaray.cents.domain.model.ValueStep
import io.github.anderescaray.cents.domain.model.divideRoundingHalfUp
import java.math.BigInteger
import java.time.Instant

/**
 * What an asset's purchases, sales and typed values add up to (`DECISIONS.md` D40).
 *
 * A fold over the days something happened, in order, carrying two numbers: what the asset is
 * **worth** and what it **cost**.
 *
 * - A **purchase** adds its amount to both: money put in is worth what was paid until someone
 *   says otherwise.
 * - A **value** replaces the worth. It says nothing about cost.
 * - A **sale** takes its amount out of the worth, and takes cost out in the proportion of the
 *   worth it sold. Selling everything, or as much as the asset was worth, takes all of it.
 *   What the sale made is its amount minus the cost it took.
 *
 * **Within one day, a purchase and the value count in the order they were entered**, then sales.
 * A purchase entered after the day's value adds to it, and a value typed after a purchase already
 * has the purchase in it. Where the order is unknown — entered at the same moment, or restored
 * from a file that did not carry it — the purchase comes first. Sales always come after the value,
 * so a sale on the day of a value is measured against it; that is also what the values the v15
 * migration made on sale days mean. One value per day is kept, the last one written.
 *
 * **Why Kotlin, not SQL** (`CLAUDE.md` §5): what a sale removes depends on everything before it,
 * which is a fold, and the list is as long as the owner's own record of one asset.
 *
 * Amounts in another currency than the asset's are left out rather than added (rule 2); only an
 * install that predates D2 could hold one.
 */
fun positionOf(
    holding: Holding,
    trades: List<Trade>,
    values: List<HoldingValue>,
): Position {
    val currency = holding.currency
    val ownTrades = trades.filter { it.amount.currency == currency }
    val ownValues = values.filter { it.value.currency == currency }
    val tradesByDay = ownTrades.groupBy { it.date }
    val valueByDay = ownValues.groupBy { it.date }.mapValues { (_, day) -> day.maxBy { it.id } }
    val days = (tradesByDay.keys + valueByDay.keys).sorted()

    val running = Running(holding)
    val steps = mutableListOf<ValueStep>()
    for (day in days) {
        entriesOf(tradesByDay[day].orEmpty(), valueByDay[day]).forEach(running::add)
        steps += ValueStep(day, Money(running.worth, currency))
    }
    return Position(
        holding = holding,
        value = Money(running.worth, currency),
        cost = Money(running.cost, currency),
        sales = running.sales,
        steps = steps,
        lastValuedOn = ownValues.maxOfOrNull { it.date },
        trades = ownTrades.sortedWith(compareBy({ it.date }, { it.id })),
        values = ownValues.sortedWith(compareBy({ it.date }, { it.id })),
    )
}

/** What the asset is worth and cost so far, and the sales on the way, as each entry is added. */
private class Running(
    private val holding: Holding,
) {
    var worth = 0L
    var cost = 0L
    val sales = mutableListOf<Sale>()

    fun add(entry: DayEntry) {
        when (entry) {
            is DayEntry.Valued -> worth = entry.value.value.minorUnits
            is DayEntry.Traded -> if (entry.trade.side == TradeSide.BUY) buy(entry.trade) else sell(entry.trade)
        }
    }

    private fun buy(trade: Trade) {
        worth += trade.amount.minorUnits
        cost += trade.amount.minorUnits
    }

    private fun sell(trade: Trade) {
        val received = trade.amount.minorUnits
        val emptied = trade.sellsAll || worth <= 0 || received >= worth
        val removed = if (emptied) cost else proportion(cost, received, worth)
        cost -= removed
        worth = if (emptied) 0 else worth - received
        sales += Sale(holding = holding, trade = trade, cost = Money(removed, holding.currency))
    }
}

/**
 * One day's trades and value, in the order they count: purchases and the value by when they were
 * entered, a purchase first where that does not tell them apart, and then the sales, each by id.
 */
private fun entriesOf(
    trades: List<Trade>,
    value: HoldingValue?,
): List<DayEntry> {
    val (buys, sells) = trades.sortedBy { it.id }.partition { it.side == TradeSide.BUY }
    val bought = buys.map(DayEntry::Traded) + listOfNotNull(value?.let(DayEntry::Valued))
    val inOrder = bought.sortedWith(compareBy(nullsFirst(), DayEntry::enteredAt).thenBy(DayEntry::rank))
    return inOrder + sells.map(DayEntry::Traded)
}

private sealed interface DayEntry {
    val enteredAt: Instant?

    /** Where it goes among entries entered at the same moment: a purchase before the value. */
    val rank: Int

    class Traded(
        val trade: Trade,
    ) : DayEntry {
        override val enteredAt get() = trade.enteredAt
        override val rank get() = 0
    }

    class Valued(
        val value: HoldingValue,
    ) : DayEntry {
        override val enteredAt get() = value.enteredAt
        override val rank get() = 1
    }
}

/** [whole] × [part] / [of], rounded half up, without overflowing on the way. */
private fun proportion(
    whole: Long,
    part: Long,
    of: Long,
): Long = divideRoundingHalfUp(BigInteger.valueOf(whole) * BigInteger.valueOf(part), BigInteger.valueOf(of))
