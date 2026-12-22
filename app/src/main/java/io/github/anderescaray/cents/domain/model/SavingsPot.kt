package io.github.anderescaray.cents.domain.model

import java.time.LocalDate

/** A change in the allocation of existing money. Never posted as a movement. */
data class Reservation(
    val day: LocalDate,
    val delta: Money,
)

data class SavingsPot(
    val id: String,
    val name: String,
    val target: Money?,
    val monthly: Money?,
    /** What was set aside and released by hand. */
    val changes: List<Reservation>,
    /** Movements paid from it, which come off it by themselves. */
    val spent: Money? = null,
) {
    fun reserved(currency: String): Money =
        changes.fold(-(spent ?: Money.zero(currency))) { total, entry -> total + entry.delta }

    fun adjust(
        day: LocalDate,
        delta: Money,
    ): SavingsPot {
        require(!(reserved(delta.currency) + delta).isNegative)
        return if (delta.isZero) this else copy(changes = changes + Reservation(day, delta))
    }
}

/** A deficit remains visible until the owner decides which allocation to reduce. */
data class PotSummary(
    val balance: Money,
    val pots: List<SavingsPot>,
) {
    val free = pots.fold(balance) { remaining, pot -> remaining - pot.reserved(balance.currency) }
    val deficit = if (pots.isNotEmpty() && free.isNegative && free != balance) -free else null

    fun canAdjust(
        pot: SavingsPot,
        delta: Money,
    ): Boolean =
        if (delta.isNegative) {
            !(pot.reserved(balance.currency) + delta).isNegative
        } else {
            delta.isZero || !(free - delta).isNegative
        }
}
