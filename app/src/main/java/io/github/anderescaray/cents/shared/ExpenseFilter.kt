package io.github.anderescaray.cents.shared

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import io.github.anderescaray.cents.domain.usecase.CaptureParser
import java.time.LocalDate

/** What a record of a space is, as the list and its filter tell them apart. */
internal enum class RecordType { EXPENSE, REFUND, PAYMENT }

internal val SharedExpense.type: RecordType
    get() =
        when {
            settlement -> RecordType.PAYMENT
            refund -> RecordType.REFUND
            else -> RecordType.EXPENSE
        }

/** What the list of a space is narrowed to. It never changes a balance. */
internal data class ExpenseFilter(
    /** The id of a category of the space, blank for what has none, null for any. */
    val category: String? = null,
    val query: String = "",
    /** Somebody who paid it or takes part in it. */
    val participant: String? = null,
    val payer: String? = null,
    val type: RecordType? = null,
    /** Both days are inside. */
    val from: LocalDate? = null,
    val to: LocalDate? = null,
) {
    /** How many things were chosen, both days counting as one. What is typed is in sight already. */
    val chosen: Int
        get() = listOfNotNull(category, participant, payer, type, from ?: to).size

    val active: Boolean get() = chosen > 0 || query.isNotBlank()

    fun matches(
        expense: SharedExpense,
        members: Map<String, String>,
    ): Boolean = fits(expense) && says(expense, members)

    private fun fits(expense: SharedExpense): Boolean =
        (type == null || type == expense.type) &&
            (payer == null || payer == expense.payer) &&
            (participant == null || participant == expense.payer || participant in expense.shares) &&
            // A payment between people has no category, which is not the same as nobody having given it one.
            (category == null || (!expense.settlement && category == expense.category)) &&
            (from == null || !expense.day.isBefore(from)) &&
            (to == null || !expense.day.isAfter(to))

    private fun says(
        expense: SharedExpense,
        members: Map<String, String>,
    ): Boolean {
        val needle = CaptureParser.fold(query.trim())
        if (needle.isEmpty()) return true
        // A payment is shown by the names on both ends of it, and not by its title.
        val names = if (expense.settlement) expense.shares.keys + expense.payer else setOf(expense.payer)
        val texts = names.mapNotNull(members::get) + expense.title.takeUnless { expense.settlement }.orEmpty()
        return texts.any { needle in CaptureParser.fold(it) }
    }
}

/** The records that pass [filter], newest first and always in the same order. */
internal fun Space.filtered(filter: ExpenseFilter): List<SharedExpense> =
    expenses.values
        .filter { !filter.active || filter.matches(it, members) }
        .sortedWith(compareByDescending(SharedExpense::date).thenBy(SharedExpense::id))

/** What was bought, less what shops gave back. A payment between people is no spending. */
internal fun Iterable<SharedExpense>.bought(): Long =
    filterNot { it.settlement }.fold(0L) { sum, bought ->
        Math.addExact(sum, if (bought.refund) -bought.cents else bought.cents)
    }

internal val ExpenseFilterSaver: Saver<ExpenseFilter, Any> =
    listSaver(
        save = {
            listOf(
                it.category,
                it.query,
                it.participant,
                it.payer,
                it.type?.name,
                it.from?.toString(),
                it.to?.toString(),
            )
        },
        restore = { saved ->
            val left = saved.iterator()
            // In the order they were written down.
            ExpenseFilter(
                category = left.next(),
                query = left.next().orEmpty(),
                participant = left.next(),
                payer = left.next(),
                type = left.next()?.let(RecordType::valueOf),
                from = left.next()?.let(LocalDate::parse),
                to = left.next()?.let(LocalDate::parse),
            )
        },
    )
