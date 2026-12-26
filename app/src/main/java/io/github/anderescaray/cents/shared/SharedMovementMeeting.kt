package io.github.anderescaray.cents.shared

import androidx.compose.runtime.saveable.Saver
import io.github.anderescaray.cents.domain.model.Transaction
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.household.contribution
import kotlinx.serialization.Serializable
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** Where the owner is in saying what a movement is. Nothing is written before the last one is confirmed. */
@Serializable
internal sealed interface MovementStep {
    @Serializable
    data object Closed : MovementStep

    @Serializable
    data object Menu : MovementStep

    /** What it is already tied to. */
    @Serializable
    data object Linked : MovementStep

    @Serializable
    data object Where : MovementStep

    /** With no [space], between people outside any. */
    @Serializable
    data class Split(
        val space: String?,
    ) : MovementStep

    @Serializable
    data object People : MovementStep

    @Serializable
    data class Person(
        val contact: String,
    ) : MovementStep

    @Serializable
    data class Loan(
        val contact: String,
    ) : MovementStep

    @Serializable
    data class Pay(
        val contact: String,
        val due: String,
    ) : MovementStep

    @Serializable
    data object Existing : MovementStep

    @Serializable
    data class Joint(
        val space: String,
        val kind: HouseKind,
    ) : MovementStep

    companion object {
        val Saver =
            Saver<MovementStep, String>({ bookJson.encodeToString(serializer(), it) }, {
                bookJson.decodeFromString(serializer(), it)
            })
    }
}

/** Something written in a space by hand that this movement could be the bank's side of. */
internal data class Match(
    val space: Space,
    val expense: SharedExpense,
) {
    val key get() = "${space.id}/${expense.id}"
}

/** What a movement could be to one household, and what stands there for it. */
internal data class JointOption(
    val space: Space,
    val kind: HouseKind,
    val owed: Long? = null,
)

/** A movement of the owner's, next to everything it could belong to. */
internal class Meeting(
    val book: SharedBook,
    val movement: Transaction,
    links: Map<String, Long>,
) {
    val cents = movement.amount.minorUnits
    val paying = movement.kind == TransactionKind.EXPENSE
    val note = movement.note?.trim().orEmpty()
    val contacts = book.contacts()

    /** What it is already tied to, and where that is written. */
    val record: String? = links.entries.find { it.value == movement.id }?.key
    val linked: Space? = record?.let { id -> book.spaces.values.find { id in it.recordNames } }

    private val open = book.ordered.filter { !it.archived && !it.local.lost }

    /** The spaces it can be split in. */
    val spaces = open.filterNot { it.direct }

    val matches: List<Match> =
        open
            .flatMap { space -> space.expenses.values.map { Match(space, it) } }
            .filter { it.expense.cents == cents && it.expense.id !in links && couldBe(it.expense) }
            .sortedByDescending { it.expense.date }

    val suggestions: List<ReturnSuggestion> = book.suggestReturns(movement, links.values.toSet())

    fun contact(id: String) = contacts.find { it.id == id }

    /** What it could be paying, with this person: only what goes the way the money went. */
    fun duesWith(contact: String): List<Due> =
        book.totals.duesWith(contact).filter {
            it.incoming != paying &&
                !book.spaces
                    .getValue(it.spaceId)
                    .local.lost
        }

    /** A debt can only start where nothing individual is pending the other way. */
    fun canStartDebt(contact: String): Boolean =
        book.directBalanceWith(contact).let {
            if (paying) {
                it >= 0L
            } else {
                it <=
                    0L
            }
        }

    /** The people the owner has, as a ledger outside any space. It is not written until it is used. */
    fun individual(): Space =
        Space(
            id = DIRECT_LEDGER_ID,
            name = "",
            members = mapOf(book.selfId to book.settings.name) + contacts.associate { it.id to it.name },
            local = LocalState(direct = true, owner = book.selfId),
        )

    /** What the bank's money can be to each household. */
    fun joint(): List<JointOption> = spaces.filter { it.household.accounts.isNotEmpty() }.flatMap(::jointIn)

    private fun jointIn(space: Space): List<JointOption> {
        val position = space.household.ledger.contribution(book.selfId, YearMonth.from(movement.date))
        val given = listOf(HouseKind.ADVANCE, HouseKind.DEPOSIT).filter { paying }.map { JointOption(space, it) }
        val back =
            if (paying) {
                JointOption(space, HouseKind.REPAY, position.personalDebt)
            } else {
                JointOption(space, HouseKind.REFUND, position.credit)
            }
        return given + listOf(back).filter { (it.owed ?: 0L) >= cents }
    }

    /** An income is only ever a payment: the ledger ties nothing else to money that came in. */
    private fun couldBe(expense: SharedExpense): Boolean {
        val near = ChronoUnit.DAYS.between(expense.day, movement.date) in -NEAR..NEAR
        val mine = if (paying) expense.payer == book.selfId else expense.settlement && book.selfId in expense.shares
        return near && mine && !expense.refund
    }

    private companion object {
        const val NEAR = 7L
    }
}
