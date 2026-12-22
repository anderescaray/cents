package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.Household
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class Metadata(
    val name: String,
    val isHouse: Boolean,
    val budget: Long,
)

internal val bookJson = Json { ignoreUnknownKeys = true }

private const val HEADER = "space"
private const val MEMBER = "member/"
private const val EXPENSE = "expense/"
private const val ENTRY = "entry/"
internal const val DELETED = "null"

/** Whitelist fields. Personal budgets, aliases, archive state and ownership never leave this device. */
internal fun Space.records(): Map<String, String> =
    buildMap {
        put(HEADER, bookJson.encodeToString(Metadata(name, isHouse, budget)))
        members.forEach { (id, name) -> put(MEMBER + id, bookJson.encodeToString(name)) }
        expenses.forEach { (id, expense) -> put(EXPENSE + id, bookJson.encodeToString(expense)) }
        household.entries.forEach { entry ->
            put(ENTRY + entry.id, bookJson.encodeToString(entry))
        }
    }

internal fun decodeSpace(
    spaceId: String,
    records: Map<String, String>,
): Space {
    val live = records.filterValues { it != DELETED }
    val header = bookJson.decodeFromString<Metadata>(live.getValue(HEADER))
    val members = live.items<String>(MEMBER)
    val expenses = live.items<SharedExpense>(EXPENSE)
    require(
        expenses.all { (key, expense) ->
            key == expense.id && expense.payer in members && members.keys.containsAll(expense.shares.keys)
        },
    )
    val entries =
        live.items<HouseEntry>(ENTRY).values.sortedWith(
            compareBy(HouseEntry::recordedAt, HouseEntry::id),
        )
    return Space(
        id = spaceId,
        name = header.name,
        members = members,
        isHouse = header.isHouse,
        expenses = expenses,
        household = Household(entries = entries),
        budget = header.budget,
        owner = false,
        linked = true,
    )
}

private inline fun <reified T> Map<String, String>.items(prefix: String) =
    filterKeys { it.startsWith(prefix) }
        .mapKeys { it.key.removePrefix(prefix) }
        .mapValues { bookJson.decodeFromString<T>(it.value) }

internal fun Space.markChanges(previous: Space): Space {
    if (!linked) return this
    val before = previous.records()
    val after = records()
    val changed = (before.keys + after.keys).filter { before[it] != after[it] }
    return copy(dirty = dirty + changed)
}

/** A response can race with a local edit. Acknowledge only what was actually sent. */
internal fun Space.mergeResponse(
    sent: Map<String, String>,
    response: Map<String, String>,
): Space {
    val current = records()
    val outstanding = dirty.filter { key -> (current[key] ?: DELETED) != sent[key] }.toSet()
    val overlay = outstanding.associateWith { key -> current[key] ?: DELETED }
    return decodeSpace(id, response + overlay).copy(
        personalBudget = personalBudget,
        archived = archived,
        owner = owner,
        dirty = outstanding,
    )
}
