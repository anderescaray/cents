package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.ui.util.AmountEntry

/** State for splitting a single bank expense across selected people in the direct ledger. */
internal data class PeopleSplitState(
    val selfId: String,
    val selectedIds: Set<String> = emptySet(),
    val includeMe: Boolean = true,
    val customSplit: Boolean = false,
    val typed: Map<String, String> = emptyMap(),
) {
    val participants: Set<String>
        get() = if (includeMe) selectedIds + selfId else selectedIds

    fun shares(cents: Long): Map<String, Long> =
        when {
            selectedIds.isEmpty() || participants.isEmpty() -> emptyMap()
            customSplit -> participants.associateWith { AmountEntry.toMinorUnits(typed[it].orEmpty()) }
            else -> equalShares(cents, participants)
        }

    fun canSave(cents: Long): Boolean {
        if (cents <= 0L || selectedIds.isEmpty()) return false
        val computed = shares(cents)
        return computed.values.sum() == cents && selectedIds.any { (computed[it] ?: 0L) > 0L }
    }

    fun togglePerson(id: String): PeopleSplitState =
        copy(selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id)

    fun withCustomSplit(
        enabled: Boolean,
        cents: Long,
    ): PeopleSplitState {
        val seeded =
            if (enabled && participants.isNotEmpty()) {
                equalShares(cents, participants).mapValues { AmountEntry.fromMinorUnits(it.value) }
            } else {
                typed
            }
        return copy(customSplit = enabled, typed = seeded)
    }
}
