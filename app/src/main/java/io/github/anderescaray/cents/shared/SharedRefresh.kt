package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.family.FamilySharing
import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import kotlinx.coroutines.flow.first
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Something another member did, worth telling the owner about. */
internal data class SpaceNews(
    val space: Space,
    val alert: SpaceAlert,
    val id: String,
    val who: String,
    val title: String,
    val cents: Long = 0L,
)

/** The whole round: charges fallen due, what changed in every space, and who may see what. */
@Singleton
class SharedRefresh
    @Inject
    constructor(
        private val store: SharedStore,
        private val family: FamilySharing,
    ) {
        /** What arrived, and the spaces that could not be reached. */
        internal data class Round(
            val news: List<SpaceNews>,
            val failed: Set<String>,
        )

        internal suspend fun all(): Round {
            store.generate()
            if (!store.configured) return Round(emptyList(), emptySet())
            val before = store.data.first()
            val failed = store.refreshAll().toMutableSet()
            val after = store.data.first()
            after.spaces.values.filter { it.linked && it.isHouse }.forEach { space ->
                if (space.local.lost) {
                    family.forget(space.id)
                } else {
                    try {
                        family.refresh(
                            space.id,
                            space.local.user,
                            space.members[after.selfId].orEmpty(),
                            space.local.peers,
                        )
                    } catch (_: IOException) {
                        failed += space.id
                    }
                }
            }
            return Round(newsBetween(before, after), failed)
        }
    }

/** What [after] has that [before] did not, and that somebody else did. */
internal fun newsBetween(
    before: SharedBook,
    after: SharedBook,
): List<SpaceNews> =
    after.spaces.values.flatMap { space ->
        val previous = before.spaces[space.id]
        // A space seen for the first time is all new, and none of it is news.
        if (previous == null || previous.name.isBlank() || space.archived) {
            emptyList()
        } else {
            (
                space.newExpenses(previous, after.selfId) + space.newEntries(previous, after.selfId) +
                    space.newMembers(previous, after.selfId)
            ).filter { it.alert in space.local.alerts }
        }
    }

private fun Space.newExpenses(
    previous: Space,
    self: String,
): List<SpaceNews> =
    expenses.values
        .filter { it.id !in previous.expenses && it.by.isNotBlank() && it.by != self }
        .filter { !it.settlement || self in it.shares || it.payer == self }
        .map { expense ->
            val alert = if (expense.settlement) SpaceAlert.PAYMENT else SpaceAlert.EXPENSE
            SpaceNews(this, alert, expense.id, members[expense.by].orEmpty(), expense.title, expense.cents)
        }

private fun Space.newEntries(
    previous: Space,
    self: String,
): List<SpaceNews> {
    val known = previous.household.entries.mapTo(mutableSetOf()) { it.id }
    // The owner's own bank has already told them about these.
    val heard = household.combined.flatMap { (hidden, kept) -> listOf(hidden, kept) }.groupBy { it.source }

    fun announced(entry: HouseEntry) = heard[entry.source].orEmpty().any { it.by == self }
    return household.ledger
        .filter { it.id !in known && it.by.isNotBlank() && it.by != self && !announced(it) }
        .filter { it.kind == HouseKind.EXPENSE || it.kind == HouseKind.INCOME || it.kind == HouseKind.DEPOSIT }
        .map { entry ->
            val alert = if (entry.kind == HouseKind.DEPOSIT) SpaceAlert.PAYMENT else SpaceAlert.EXPENSE
            SpaceNews(this, alert, entry.id, members[entry.by].orEmpty(), entry.name, entry.cents)
        }
}

private fun Space.newMembers(
    previous: Space,
    self: String,
): List<SpaceNews> {
    val before = previous.local.peers.mapTo(mutableSetOf()) { it.person }
    return local.peers
        .filter { it.person !in before && it.person != self }
        .distinctBy { it.person }
        .map { SpaceNews(this, SpaceAlert.MEMBER, it.user, members[it.person].orEmpty(), "") }
}
