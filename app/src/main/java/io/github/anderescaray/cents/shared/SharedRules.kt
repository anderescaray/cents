package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.domain.model.Frequency
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.model.RecurringRule
import io.github.anderescaray.cents.domain.model.RuleMode
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.domain.usecase.dueOccurrences
import io.github.anderescaray.cents.domain.usecase.nextOccurrenceAfter
import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import java.time.LocalDate

/** The same calendar the owner's own subscriptions follow. */
private fun SharedRule.schedule() =
    RecurringRule(
        id = 0,
        name = title,
        accountId = 0,
        categoryId = null,
        kind = TransactionKind.EXPENSE,
        amount = Money(cents, "EUR"),
        frequency = frequency,
        intervalDays = everyDays?.takeIf { frequency == Frequency.EVERY_N_DAYS },
        startDate = LocalDate.parse(start),
        endDate = end?.let(LocalDate::parse),
        mode = RuleMode.AUTOMATIC,
        active = true,
        lastGenerated = null,
    )

internal fun SharedRule.next(after: LocalDate): LocalDate? = schedule().nextOccurrenceAfter(after)

private fun SharedRule.chargeId(day: LocalDate) = "$GENERATED$id:$day"

/** The charges that have fallen due and that nobody has written, or deleted, yet. */
internal fun Space.due(today: LocalDate): List<Pair<SharedRule, LocalDate>> {
    if (rules.isEmpty() || local.lost) return emptyList()
    val written = expenses.keys + household.entries.map { it.id } + local.removed
    return rules.values.flatMap { rule ->
        rule
            .schedule()
            .dueOccurrences(today)
            .filter { rule.chargeId(it) !in written }
            .map { rule to it }
    }
}

internal fun Space.generate(today: LocalDate): Space =
    due(today).fold(this) { space, (rule, day) ->
        if (rule.accountId.isBlank()) {
            val charge =
                SharedExpense(
                    id = rule.chargeId(day),
                    title = rule.title,
                    cents = rule.cents,
                    payer = rule.payer,
                    shares = rule.shares,
                    category = rule.category,
                    date = day.toString(),
                )
            space.copy(expenses = space.expenses + (charge.id to charge))
        } else {
            space.save(
                HouseEntry(
                    kind = HouseKind.EXPENSE,
                    accountId = rule.accountId,
                    cents = rule.cents,
                    date = day.toString(),
                    name = rule.title,
                    category = rule.category,
                    id = rule.chargeId(day),
                    // The same on every phone, like everything else in it.
                    recordedAt = day.toEpochDay() * MILLIS_PER_DAY,
                ),
            )
        }
    }

private const val MILLIS_PER_DAY = 86_400_000L
