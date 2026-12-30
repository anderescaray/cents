package io.github.anderescaray.cents.shared

import androidx.compose.runtime.saveable.Saver
import io.github.anderescaray.cents.domain.model.Frequency
import io.github.anderescaray.cents.ui.util.AmountEntry
import io.github.anderescaray.cents.ui.util.DecimalEntry
import kotlinx.serialization.Serializable
import java.time.LocalDate

/** How a total is shared out. */
internal enum class SplitMode { EQUAL, AMOUNTS, PERCENT, WEIGHTS }

/** Why a split cannot be saved yet. */
internal sealed interface SplitProblem {
    data object NoTotal : SplitProblem

    data object Nobody : SplitProblem

    /** Nothing passes between the owner and anybody, and outside a space that is all there is to say. */
    data object NoOthers : SplitProblem

    /** What is left to share out, or with [over] what was shared out too much. */
    data class Rest(
        val amount: Long,
        val mode: SplitMode,
        val over: Boolean,
    ) : SplitProblem

    /** Somebody is in it with nothing typed. Nothing is a part too, but it has to be meant. */
    data class Blank(
        val who: String,
    ) : SplitProblem

    data class Percent(
        val who: String,
    ) : SplitProblem

    data class Weight(
        val who: String,
    ) : SplitProblem
}

/**
 * Who takes part and in what way, as it is being typed. The one split there is: a space, people
 * outside any space and a movement of the bank all go through it.
 *
 * Each way of splitting keeps what was typed in it, so going to another and back loses nothing.
 * Whoever has nothing typed takes an even part of what the others leave: say what one of two pays
 * and the rest is the other's.
 */
@Serializable
internal data class SplitDraft(
    val people: Set<String>,
    val mode: SplitMode = SplitMode.EQUAL,
    val typed: Map<SplitMode, Map<String, String>> = emptyMap(),
) {
    fun toggle(id: String) = copy(people = if (id in people) people - id else people + id)

    fun among(ids: Set<String>) = copy(people = people intersect ids)

    fun by(next: SplitMode) = copy(mode = next)

    /** What stands in each person's field. */
    fun values(total: Long): Map<String, String> {
        val own = typed[mode]?.filterKeys { it in people }
        return when {
            own == null -> even(total)
            mode == SplitMode.WEIGHTS -> people.associateWith { own[it] ?: ONE }
            else -> people.associateWith { own[it].orEmpty() } + left(own, total)
        }
    }

    /** What is left once [said] is taken away, between whoever has said nothing. */
    private fun left(
        said: Map<String, String>,
        total: Long,
    ): Map<String, String> {
        val others = people - said.keys
        if (others.isEmpty() || total <= 0L) return emptyMap()
        val percent = mode == SplitMode.PERCENT
        val taken =
            said.values.sumOf {
                if (percent) {
                    (
                        parsePercent(
                            it,
                        ) ?: 0
                    ).toLong()
                } else {
                    AmountEntry.toMinorUnits(it)
                }
            }
        val rest = (if (percent) WHOLE_POINTS.toLong() else total) - taken
        return when {
            rest > 0L -> {
                equalShares(rest, others).mapValues { (_, part) ->
                    if (percent) formatPercent(part.toInt(), AmountEntry.SEPARATOR) else typedCents(part)
                }
            }

            // All of it for one of two is plain. Among more, nothing for somebody has to be meant.
            people.size == 2 -> {
                others.associateWith { "0" }
            }

            else -> {
                emptyMap()
            }
        }
    }

    fun type(
        id: String,
        text: String,
    ): SplitDraft {
        // Typing over an equal part says that one, and the others share what is left.
        if (mode ==
            SplitMode.EQUAL
        ) {
            return SplitDraft(people, SplitMode.AMOUNTS, typed - SplitMode.AMOUNTS).type(id, text)
        }
        val clean =
            when (mode) {
                SplitMode.PERCENT -> DecimalEntry.sanitize(text, PERCENT_DECIMALS, TYPED_DIGITS)
                SplitMode.WEIGHTS -> text.filter { it in '0'..'9' }.take(TYPED_DIGITS)
                else -> AmountEntry.sanitize(text)
            }
        // Between two, the one typed last decides, and the other always has the rest.
        val kept = if (mode != SplitMode.WEIGHTS && people.size == 2) emptyMap() else typed[mode].orEmpty()
        return copy(typed = typed + (mode to kept + (id to clean)))
    }

    private fun even(total: Long): Map<String, String> =
        when {
            people.isEmpty() -> emptyMap()
            mode == SplitMode.PERCENT -> evenPoints(people).mapValues { formatPercent(it.value, AmountEntry.SEPARATOR) }
            mode == SplitMode.WEIGHTS -> people.associateWith { ONE }
            total <= 0L -> people.associateWith { "" }
            else -> equalShares(total, people).mapValues { typedCents(it.value) }
        }

    /** Exactly what each person takes. Empty while the percentages or the weights say nothing yet. */
    fun shares(total: Long): Map<String, Long> {
        if (people.isEmpty() || total <= 0L) return emptyMap()
        return when (mode) {
            SplitMode.EQUAL -> {
                equalShares(total, people)
            }

            SplitMode.AMOUNTS -> {
                values(total).mapValues { AmountEntry.toMinorUnits(it.value) }
            }

            SplitMode.PERCENT -> {
                val points = values(total).mapValues { parsePercent(it.value) ?: 0 }
                if (points.values.sum() == WHOLE_POINTS) percentShares(total, points) else emptyMap()
            }

            SplitMode.WEIGHTS -> {
                val weights = values(total).mapValues { it.value.toIntOrNull() ?: 0 }
                if (weights.values.all { it in WEIGHTS }) weightedShares(total, weights) else emptyMap()
            }
        }
    }

    fun problem(total: Long): SplitProblem? =
        when {
            total <= 0L -> SplitProblem.NoTotal
            people.isEmpty() -> SplitProblem.Nobody
            mode == SplitMode.EQUAL -> null
            else -> typedProblem(values(total), total)
        }

    private fun typedProblem(
        values: Map<String, String>,
        total: Long,
    ): SplitProblem? {
        val wrong =
            when (mode) {
                SplitMode.WEIGHTS -> {
                    values.keys.find { values.getValue(it).toIntOrNull() !in WEIGHTS }?.let(SplitProblem::Weight)
                }

                SplitMode.PERCENT -> {
                    values.keys
                        .find { values.getValue(it).isNotBlank() && parsePercent(values.getValue(it)) == null }
                        ?.let(SplitProblem::Percent)
                }

                else -> {
                    null
                }
            }
        val rest = rest(total)
        return wrong
            ?: SplitProblem.Rest(if (rest < 0) -rest else rest, mode, rest < 0).takeIf { rest != 0L }
            ?: values.keys.find { values.getValue(it).isBlank() }?.let(SplitProblem::Blank)
    }

    companion object {
        /** The split an expense was saved with: as amounts, unless it is the equal one. */
        fun of(expense: SharedExpense) =
            SplitDraft(
                people = expense.shares.keys,
                mode = if (expense.usesExactShares()) SplitMode.AMOUNTS else SplitMode.EQUAL,
                typed =
                    if (expense.usesExactShares()) {
                        mapOf(SplitMode.AMOUNTS to expense.shares.mapValues { typedCents(it.value) })
                    } else {
                        emptyMap()
                    },
            )
    }
}

private const val ONE = "1"
private const val PERCENT_DECIMALS = 2

/** As much of a percentage before its separator, or of a weight, as means anything. */
private const val TYPED_DIGITS = 3

/** Nothing is typed as a zero here: a blank field is somebody whose part is still to be said. */
internal fun typedCents(cents: Long): String = AmountEntry.fromMinorUnits(cents).ifEmpty { "0" }

/** Everything the form holds while it is being typed. Saved with the screen, so a turn loses nothing. */
@Serializable
internal data class EditorState(
    /** Decided when the form opens, so that saving twice is saving once. */
    val id: String,
    val payer: String,
    val date: String,
    val split: SplitDraft,
    val title: String = "",
    val amount: String = AmountEntry.EMPTY,
    val category: String = "",
    val refund: Boolean = false,
    val repeats: Frequency? = null,
    /** Where it goes in the owner's own books: a movement already there, or a new one. */
    val movementId: Long? = null,
    val accountId: Long? = null,
    val categoryId: Long? = null,
    /** Whether the owner said so. Until then it is the account they use, unless the bank told of it already. */
    val booked: Boolean = false,
    val remember: Boolean = false,
    /** The joint account that pays it. It is then nobody's debt, and nobody's own money. */
    val joint: String? = null,
) {
    val total: Long get() = AmountEntry.toMinorUnits(amount)
    val day: LocalDate get() = LocalDate.parse(date)

    val booking: Booking
        get() =
            when {
                movementId != null -> Booking.Existing(movementId)
                accountId != null -> Booking.Record(accountId, categoryId, title.trim())
                else -> Booking.None
            }

    /** At another amount it is another purchase, and a movement picked for this one is not it any more. */
    fun costing(raw: String) =
        copy(amount = raw, movementId = movementId.takeIf { AmountEntry.toMinorUnits(raw) == total })

    /** [costing], going back to the account [usual] when the movement picked is not it any more. */
    fun costing(
        raw: String,
        usual: Long?,
    ) = costing(raw).let {
        if (movementId != null &&
            it.movementId == null
        ) {
            it.copy(accountId = usual, booked = false)
        } else {
            it
        }
    }

    fun booked(booking: Booking) =
        copy(
            movementId = (booking as? Booking.Existing)?.transactionId,
            accountId = (booking as? Booking.Record)?.accountId,
            categoryId = (booking as? Booking.Record)?.categoryId,
            booked = true,
        )

    /** Paid by the joint account [id], which is given nothing back. */
    fun paidFrom(id: String) = copy(joint = id, refund = false)

    /** A charge that comes round keeps amounts, and is not something a shop gave back. */
    fun repeating(frequency: Frequency?) =
        copy(repeats = frequency, split = if (frequency == null) split else split.inAmounts(total))

    /** What it comes to, or null while something is missing. */
    fun expense(
        previous: SharedExpense?,
        self: String,
    ): SharedExpense? {
        if (total <= 0L || (joint == null && split.problem(total) != null)) return null
        val shares = if (joint == null) split.shares(total) else mapOf(self to total)
        return (previous ?: SharedExpense(id, title, total, payer, shares, by = self)).copy(
            title = title.trim(),
            cents = total,
            payer = if (joint == null) payer else self,
            shares = shares,
            category = category.trim(),
            date = date,
            refund = refund && joint == null,
        )
    }

    /** The first thing in the way of saving it. */
    fun problem(
        self: String,
        direct: Boolean,
    ): SplitProblem? {
        val wrong = split.problem(total)
        return when {
            joint != null -> SplitProblem.NoTotal.takeIf { total <= 0L }
            wrong == SplitProblem.NoTotal -> wrong
            wrong != null -> wrong
            direct && expense(null, self)?.effectOn(self)?.change == 0L -> SplitProblem.NoOthers
            else -> null
        }
    }

    companion object {
        val Saver = Saver<EditorState, String>({ bookJson.encodeToString(it) }, { bookJson.decodeFromString(it) })
    }
}

/** An expense as the form shows it. */
internal fun Space.editing(expense: SharedExpense) =
    EditorState(
        id = expense.id,
        payer = expense.payer,
        date = expense.date,
        split = SplitDraft.of(expense),
        title = expense.title,
        amount = AmountEntry.fromMinorUnits(expense.cents),
        category = categoryName(expense.category),
        refund = expense.refund,
    )

/**
 * A new expense the owner paid. A space starts with everybody in it, or with whoever was
 * [remembered] and is still there. People outside a space are only ever chosen, never assumed.
 */
internal fun Space.newEditor(
    self: String,
    today: LocalDate,
    remembered: Set<String>?,
): EditorState {
    val again = remembered.orEmpty() intersect present.keys
    val people =
        when {
            direct -> setOf(self)
            again.isNotEmpty() -> again
            else -> present.keys
        }
    return EditorState(newId(), self, today.toString(), SplitDraft(people), remember = again.isNotEmpty())
}
