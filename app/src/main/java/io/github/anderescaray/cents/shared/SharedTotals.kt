package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.household.HouseKind
import java.time.LocalDate

/**
 * What is still to come in and to go out, kept apart. Twenty owed each way nets to nothing and is
 * still two payments, so only [settled] may be told as *all settled*, never a [net] of zero.
 */
data class Pending(
    val incoming: Long = 0L,
    val outgoing: Long = 0L,
) {
    val net: Long get() = Math.subtractExact(incoming, outgoing)
    val settled: Boolean get() = incoming == 0L && outgoing == 0L
    val bothWays: Boolean get() = incoming > 0L && outgoing > 0L

    operator fun plus(other: Pending) =
        Pending(Math.addExact(incoming, other.incoming), Math.addExact(outgoing, other.outgoing))
}

/**
 * One suggested payment the owner takes part in, and the space it belongs to. Every total in Shared
 * is a sum of these, each counted once, so no two screens can disagree.
 */
data class Due(
    val spaceId: String,
    val payment: Payment,
    /** True when it is paid to the owner. */
    val incoming: Boolean,
    /** Between two people, outside any space. */
    val direct: Boolean = false,
    val archived: Boolean = false,
) {
    val other: String get() = if (incoming) payment.from else payment.to
    val cents: Long get() = payment.cents

    /** Positive when they owe the owner, negative when the owner owes them. */
    val signed: Long get() = if (incoming) cents else -cents
    val key: String get() = "$spaceId/${payment.from}/${payment.to}"
}

/** The payments the owner takes part in, and what they come to altogether. */
fun Iterable<Due>.pending(): Pending =
    fold(Pending()) { sum, due ->
        sum + if (due.incoming) Pending(incoming = due.cents) else Pending(outgoing = due.cents)
    }

/** Everything pending for the owner, archived spaces included: putting a space away pays nobody. */
class SharedTotals(
    val dues: List<Due>,
    contact: (String) -> String,
) {
    val pending: Pending = dues.pending()
    val archived: Pending = dues.filter { it.archived }.pending()
    private val bySpace = dues.groupBy { it.spaceId }
    private val byContact = dues.groupBy { contact(it.other) }

    fun inSpace(spaceId: String): Pending = bySpace[spaceId].orEmpty().pending()

    /** What stands with the person shown as [contact], one entry per space and per alias. */
    fun duesWith(contact: String): List<Due> = byContact[contact].orEmpty()

    fun with(contact: String): Pending = duesWith(contact).pending()
}

/** Built once per book: ask for [SharedBook.totals], which keeps it. */
internal fun SharedBook.computeTotals(): SharedTotals =
    SharedTotals(
        dues =
            ordered.flatMap { space ->
                space
                    .payments()
                    .filter { selfId == it.from || selfId == it.to }
                    .map { Due(space.id, it, incoming = it.to == selfId, space.direct, space.archived) }
            },
        contact = ::contact,
    )

/**
 * What the owner put down for purchases less what shops gave them back, and their share of
 * everything. Neither counts a payment between people, so neither says what is pending.
 */
data class SpaceFigures(
    val paid: Long,
    val share: Long,
)

fun Space.figures(self: String): SpaceFigures =
    SpaceFigures(
        paid =
            expenses.values
                .filter {
                    !it.settlement && it.payer == self
                }.sumOf { if (it.refund) -it.cents else it.cents },
        share = spent(self),
    )

/** What one record does to the owner: their share of it, and how it moves their balance. */
data class Effect(
    val share: Long,
    /** Positive: the others will give this much more back. Negative: the owner will owe this much more. */
    val change: Long,
)

fun SharedExpense.effectOn(self: String): Effect {
    val sign = if (refund) -1L else 1L
    val own = shares[self] ?: 0L
    val put = if (payer == self) cents else 0L
    return Effect(share = if (settlement) 0L else sign * own, change = sign * Math.subtractExact(put, own))
}

/** What a payment of some amount would leave of a [Due]. */
data class PaymentPreview(
    /** Signed as [Due.signed]. */
    val before: Long,
    val after: Long,
    /** What the due actually takes. */
    val settled: Long,
    /** What is left over once the due is paid. It is never settled silently. */
    val excess: Long,
)

fun Due.preview(cents: Long): PaymentPreview {
    require(cents >= 0)
    val settled = minOf(cents, this.cents)
    val left = this.cents - settled
    return PaymentPreview(signed, if (incoming) left else -left, settled, cents - settled)
}

enum class ActivityKind { EXPENSE, REFUND, PAYMENT, JOINT }

/** The last thing that happened in a space, by the day it happened and never by when it was synced. */
data class Activity(
    val date: LocalDate,
    val kind: ActivityKind,
)

private val setup = setOf(HouseKind.OPEN, HouseKind.PLAN, HouseKind.BUDGET, HouseKind.POT, HouseKind.CLOSE_POT)

fun Space.lastActivity(): Activity? {
    val shared =
        expenses.values.maxWithOrNull(compareBy(SharedExpense::date, SharedExpense::id))?.let {
            val kind =
                when {
                    it.settlement -> ActivityKind.PAYMENT
                    it.refund -> ActivityKind.REFUND
                    else -> ActivityKind.EXPENSE
                }
            Activity(it.day, kind)
        }
    val joint =
        household.ledger.lastOrNull { it.kind !in setup }?.let {
            Activity(LocalDate.parse(it.date), ActivityKind.JOINT)
        }
    return listOfNotNull(shared, joint).maxByOrNull { it.date }
}

/**
 * The payments already made that rest on [expense]: without it, somebody would have paid back more
 * than they owed that day. They have to be looked at before it can be taken out.
 *
 * Read day by day, with the expense and without it. Today's balance alone cannot say it: what was
 * settled long before, or offset since, would look as if it rested on this one.
 */
fun Space.settledBy(expense: SharedExpense): List<SharedExpense> {
    if (expense.settlement) return emptyList()
    val real = mutableMapOf<String, Long>()
    val without = mutableMapOf<String, Long>()
    val resting = mutableListOf<SharedExpense>()
    expenses.values
        .sortedWith(compareBy(SharedExpense::date, SharedExpense::settlement, SharedExpense::id))
        .forEach { record ->
            val rests = record.settlement && overpays(record, without) > overpays(record, real)
            real.apply(record)
            // One that rests on it goes with it, so that it hides none of the ones after.
            if (rests) {
                resting += record
            } else if (record.id != expense.id) {
                without.apply(record)
            }
        }
    return resting.asReversed()
}

/** How far [payment] goes past what was owed, on whichever side it does most. */
private fun Space.overpays(
    payment: SharedExpense,
    standing: Map<String, Long>,
): Long {
    val to = payment.shares.keys.single()
    // In a direct ledger the owner's own balance mixes people whose debts never offset.
    val owner = local.owner.takeIf { direct }
    val paid = if (payment.payer == owner) 0L else (standing[payment.payer] ?: 0L) + payment.cents
    val received = if (to == owner) 0L else payment.cents - (standing[to] ?: 0L)
    return maxOf(paid, received).coerceIn(0L, payment.cents)
}

private fun MutableMap<String, Long>.apply(record: SharedExpense) {
    (record.shares.keys + record.payer).forEach { who ->
        this[who] = Math.addExact(this[who] ?: 0L, record.effectOn(who).change)
    }
}
