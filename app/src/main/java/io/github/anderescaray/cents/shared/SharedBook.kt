package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.household.Household
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.util.UUID

internal fun newId() = UUID.randomUUID().toString()

@Serializable
data class SharedBook(
    val selfId: String,
    val spaces: Map<String, Space> = emptyMap(),
    // Per-device aliases are never sent to any space.
    val aliases: Map<String, String> = emptyMap(),
) {
    fun people(): Map<String, String> =
        spaces.values
            .flatMap { it.members.entries }
            .associate { it.toPair() }
            .minus(selfId)

    fun contact(id: String) = aliases[id] ?: id

    fun link(
        from: String,
        to: String,
    ): SharedBook {
        val target = contact(to)
        if (from == target || selfId in setOf(from, target)) return this
        return copy(aliases = aliases.mapValues { if (it.value == from) target else it.value } + (from to target))
    }

    /** Balances come from each group's suggested payments, not from gross shares. */
    fun balancesWith(person: String): Map<String, Long> =
        spaces
            .mapValues { (_, space) ->
                space.payments().sumOf { payment ->
                    when {
                        payment.from == selfId && contact(payment.to) == person -> -payment.cents
                        payment.to == selfId && contact(payment.from) == person -> payment.cents
                        else -> 0L
                    }
                }
            }.filterValues { it != 0L }
}

@Serializable
data class Space(
    val id: String,
    val name: String,
    val members: Map<String, String>,
    val isHouse: Boolean = false,
    val household: Household = Household(),
    val expenses: Map<String, SharedExpense> = emptyMap(),
    val budget: Long = 0L,
    val currency: String = "EUR",
    // The following fields are strictly local and must never enter the sync payload.
    val personalBudget: Long = 0L,
    val archived: Boolean = false,
    val direct: Boolean = false,
    val owner: Boolean = true,
    val linked: Boolean = false,
    val dirty: Set<String> = emptySet(),
) {
    fun save(expense: SharedExpense): Space {
        require(expense.payer in members && members.keys.containsAll(expense.shares.keys))
        return copy(expenses = expenses + (expense.id to expense))
    }

    fun balances(): Map<String, Long> {
        val result = members.mapValues { 0L }.toMutableMap()
        expenses.values.forEach { expense ->
            result[expense.payer] = Math.addExact(result.getValue(expense.payer), expense.cents)
            expense.shares.forEach { (id, amount) ->
                result[id] = Math.subtractExact(result.getValue(id), amount)
            }
        }
        return result
    }

    fun payments(): List<Payment> {
        val amounts = balances()
        val creditors = amounts.filterValues { it > 0 }.toMutableMap()
        return buildList {
            amounts
                .filterValues { it < 0 }
                .entries
                .sortedWith(
                    compareBy<Map.Entry<String, Long>> { it.value }.thenBy { it.key },
                ).forEach { (debtor, balance) ->
                    var owed = -balance
                    while (owed > 0) {
                        val creditor =
                            creditors.entries.maxWith(
                                compareBy<Map.Entry<String, Long>> { it.value == owed }
                                    .thenBy { it.value }
                                    .thenBy { it.key },
                            )
                        val payment = minOf(creditor.value, owed)
                        add(Payment(debtor, creditor.key, payment))
                        owed -= payment
                        if (creditor.value == payment) {
                            creditors.remove(creditor.key)
                        } else {
                            creditor.setValue(creditor.value - payment)
                        }
                    }
                }
        }
    }
}

data class Payment(
    val from: String,
    val to: String,
    val cents: Long,
) {
    fun settle(amount: Long): SharedExpense {
        require(amount in 1..cents)
        return SharedExpense(newId(), "", amount, from, mapOf(to to amount), settlement = true)
    }
}

@Serializable
data class SharedExpense(
    val id: String,
    val title: String,
    val cents: Long,
    val payer: String,
    val shares: Map<String, Long>,
    val category: String = "",
    val settlement: Boolean = false,
    val date: String = LocalDate.now().toString(),
) {
    init {
        require(cents > 0 && shares.isNotEmpty())
        require(shares.values.all { it >= 0 } && shares.values.fold(0L, Math::addExact) == cents)
        require(!settlement || (shares.size == 1 && payer !in shares))
        LocalDate.parse(date)
    }
}

/** Allocate remainder cents in the same order on every phone. */
fun equalShares(
    cents: Long,
    participants: Set<String>,
): Map<String, Long> {
    require(cents >= 0 && participants.isNotEmpty())
    return participants
        .sorted()
        .mapIndexed { index, id ->
            id to cents / participants.size + if (index < cents % participants.size) 1L else 0L
        }.toMap()
}

internal fun SharedExpense.usesExactShares(): Boolean = shares != equalShares(cents, shares.keys)
