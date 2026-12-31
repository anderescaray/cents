package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.Household
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class Metadata(
    val name: String,
    val isHouse: Boolean = false,
    val icon: String = "",
)

internal val bookJson = Json { ignoreUnknownKeys = true }

private const val HEADER = "space"
private const val BUDGET = "budget"
private const val MEMBER = "member/"
internal const val EXPENSE = "expense/"
internal const val ENTRY = "entry/"
private const val CATEGORY = "category/"
private const val RULE = "rule/"
private const val CLAIM = "claim/"
private const val MERGE = "merge/"
internal const val GONE = "gone/"
internal const val DELETED = "null"

/** Goes up with every new kind of record. Phones that did not know it skipped the ones they were sent. */
internal const val RECORD_KINDS = 1

/** Marks a charge written by a rule, whose id every phone works out the same. */
internal const val GENERATED = "rule:"

/** A record only an administrator may write: what the space is, who is who in it, and who is out. */
internal fun isGuarded(id: String) = id == HEADER || id.startsWith(MERGE) || id.startsWith(GONE)

/** Every record as a value that can be compared, encoded only when asked. */
internal fun Space.items(): Map<String, () -> String> = encoders().mapValues { it.value.second }

private fun Space.encoders(): Map<String, Pair<Any, () -> String>> =
    buildMap {
        fun <T : Any> add(
            id: String,
            value: T,
            encode: (T) -> String,
        ) = put(id, value to { encode(value) })
        add(HEADER, Metadata(name, isHouse, icon)) { bookJson.encodeToString(it) }
        if (budget != 0L) add(BUDGET, budget) { it.toString() }
        members.forEach { (id, name) -> add(MEMBER + id, name) { bookJson.encodeToString(it) } }
        expenses.forEach { (id, expense) -> add(EXPENSE + id, expense) { bookJson.encodeToString(it) } }
        household.entries.forEach { entry -> add(ENTRY + entry.id, entry) { bookJson.encodeToString(it) } }
        categories.forEach { (id, category) -> add(CATEGORY + id, category) { bookJson.encodeToString(it) } }
        rules.forEach { (id, rule) -> add(RULE + id, rule) { bookJson.encodeToString(it) } }
        claims.forEach { (id, target) -> add(CLAIM + id, target) { bookJson.encodeToString(it) } }
        merges.forEach { (id, person) -> add(MERGE + id, person) { bookJson.encodeToString(it) } }
        gone.forEach { id -> add(GONE + id, true) { it.toString() } }
    }

internal fun memberRecord(person: String) = MEMBER + person

internal fun expenseRecord(id: String) = EXPENSE + id

internal fun Space.recordIds(): Set<String> = encoders().keys

/** What a space is made of when it is stored or sent. [Space.local] is not in it, by design. */
internal fun Space.records(): Map<String, String> = items().mapValues { it.value() }

/** What changed since [previous], with [DELETED] for what is gone. */
internal fun Space.changesSince(previous: Space?): Map<String, String> {
    if (previous === this) return emptyMap()
    val before = previous?.encoders().orEmpty()
    val after = encoders()
    return buildMap {
        after.forEach { (id, item) -> if (before[id]?.first != item.first) put(id, item.second()) }
        (before.keys - after.keys).forEach { put(it, DELETED) }
    }
}

/** A record another version of the app wrote, or a damaged one, is left out rather than fatal. */
internal fun decodeSpace(
    spaceId: String,
    records: Map<String, String>,
    local: LocalState = LocalState(),
): Space {
    val live = records.filterValues { it != DELETED }
    val header = live[HEADER]?.let { decode<Metadata>(it) } ?: Metadata("")
    return Space(
        id = spaceId,
        name = header.name,
        isHouse = header.isHouse,
        icon = header.icon,
        members = live.items(MEMBER),
        expenses = live.items(EXPENSE),
        household =
            Household(
                live.items<HouseEntry>(ENTRY).values.sortedWith(compareBy(HouseEntry::recordedAt, HouseEntry::id)),
            ),
        categories = live.items(CATEGORY),
        rules = live.items(RULE),
        budget = live[BUDGET]?.toLongOrNull() ?: 0L,
        claims = live.items(CLAIM),
        merges = live.items(MERGE),
        gone = live.items<Boolean>(GONE).keys,
        local = local,
    )
}

private inline fun <reified T : Any> decode(value: String): T? =
    try {
        bookJson.decodeFromString<T>(value)
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

private inline fun <reified T : Any> Map<String, String>.items(prefix: String): Map<String, T> =
    buildMap {
        this@items.forEach { (id, value) ->
            if (id.startsWith(prefix)) decode<T>(value)?.let { put(id.removePrefix(prefix), it) }
        }
    }
