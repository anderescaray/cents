package io.github.anderescaray.cents.household

import kotlin.math.abs

/** Two phones hear the same bank notification within moments, not minutes; this is generous. */
private const val SAME_PURCHASE_MS = 5 * 60_000L

/** Far enough apart that the same amount twice is only a coincidence. */
private const val LOOKS_ALIKE_MS = 30 * 60_000L

private fun HouseEntry.near(
    other: HouseEntry,
    window: Long,
) = abs(capturedAt - other.capturedAt) <= window

private fun HouseEntry.sameMoney(other: HouseEntry) =
    kind == other.kind && accountId == other.accountId && cents == other.cents && by != other.by

/**
 * Combines two entries only when the evidence is the bank's own: the same notification, about the
 * same account and amount, on two members' phones, moments apart. One phone hearing it twice is
 * two purchases. Every phone works this out alike from the same entries, so nothing is written.
 */
internal fun List<HouseEntry>.combined(): Map<HouseEntry, HouseEntry> {
    val groups = mutableListOf<MutableList<HouseEntry>>()
    filter { it.source.isNotBlank() && !it.distinct }
        .sortedWith(compareBy(HouseEntry::capturedAt, HouseEntry::id))
        .forEach { entry ->
            val home =
                groups.firstOrNull { group ->
                    group.all { it.sameMoney(entry) && it.source == entry.source && it.near(entry, SAME_PURCHASE_MS) }
                }
            if (home == null) groups += mutableListOf(entry) else home += entry
        }
    return buildMap {
        groups.filter { it.size > 1 }.forEach { group ->
            // The one somebody has already filed is worth more than one waiting.
            val kept = group.minWith(compareBy({ it.category.isBlank() }, { it.id }))
            (group - kept).forEach { put(it, kept) }
        }
    }
}

/**
 * Same money, same account, about the same time, from two members: perhaps one purchase announced
 * in two ways, or captured by one and typed by the other. Never combined without being asked.
 */
internal fun List<HouseEntry>.suspects(): List<Pair<HouseEntry, HouseEntry>> {
    val spending = filter { (it.kind == HouseKind.EXPENSE || it.kind == HouseKind.INCOME) && !it.distinct }
    val captured = spending.filter { it.source.isNotBlank() }
    return captured
        .flatMap { entry ->
            spending
                .filter { other ->
                    entry.sameMoney(other) && other.source != entry.source &&
                        if (other.source.isBlank()) {
                            other.date == entry.date
                        } else {
                            entry.id < other.id && entry.near(other, LOOKS_ALIKE_MS)
                        }
                }.map { entry to it }
        }
}
