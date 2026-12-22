package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.data.local.CentsDatabase
import io.github.anderescaray.cents.data.local.entity.CategoryEntity
import io.github.anderescaray.cents.data.local.entity.RefundEntity
import io.github.anderescaray.cents.domain.model.CategoryKind
import io.github.anderescaray.cents.domain.model.LinkRole
import java.time.Clock

/** The blue of the palette categories choose from. */
private const val CONTRIBUTIONS_COLOR = 0xFF007AFF.toInt()

/**
 * Spreads what people paid the owner back over what the owner paid for them, oldest first, so that
 * a dinner in August ends up costing its share in August whenever the others settle.
 *
 * No expense is brought below the owner's own share. Anything over that is money returned that no
 * expense here accounts for: it stays out of the reports, and is nobody's income either.
 */
internal suspend fun CentsDatabase.reconcile(
    spaceId: String,
    space: Space,
    selfId: String,
) {
    val dao = sharedDao()
    val received = dao.movements(spaceId, LinkRole.RECEIVED)
    dao.clearRefunds(spaceId)
    if (received.isEmpty()) return
    val records = dao.links().associate { it.transactionId to it.recordId }
    val owed =
        dao.movements(spaceId, LinkRole.EXPENSE).associateWith { paid ->
            val expense = space.expenses[records[paid.id]]
            minOf(paid.amountMinor, expense?.let { it.cents - (it.shares[selfId] ?: 0L) } ?: 0L)
        } + dao.movements(spaceId, LinkRole.ADVANCE).associateWith { it.amountMinor }
    val left =
        owed.entries
            .sortedWith(
                compareBy({
                    it.key.date
                }, { it.key.id }),
            ).associate { it.key.id to it.value }
            .toMutableMap()
    received.forEach { refund ->
        var amount = refund.amountMinor
        left.keys.toList().forEach { expense ->
            val covered = minOf(amount, left.getValue(expense))
            if (covered > 0) {
                dao.save(RefundEntity(expense, refund.id, covered))
                left[expense] = left.getValue(expense) - covered
                amount -= covered
            }
        }
    }
}

/** The household with its personal contribution category, made once and called what the space is. */
internal suspend fun Space.withContributions(
    database: CentsDatabase,
    clock: Clock,
): Space {
    val categories = database.categoryDao()
    val known = local.contributions?.let { categories.findById(it) } ?: categories.expenseCalled(name)
    val id =
        known?.id ?: categories.insert(
            CategoryEntity(
                name = name,
                kind = CategoryKind.EXPENSE,
                colorArgb = CONTRIBUTIONS_COLOR,
                iconKey = icon.ifBlank { null },
                createdAt = clock.instant(),
            ),
        )
    return if (id == local.contributions) this else local { copy(contributions = id) }
}
