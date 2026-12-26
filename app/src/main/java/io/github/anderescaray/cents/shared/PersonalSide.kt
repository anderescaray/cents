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
    // Household reimbursements and personal settlements pay down different debts.
    // movements() returns each queue oldest first, including across month boundaries.
    val expenses =
        dao
            .movements(spaceId, LinkRole.EXPENSE)
            .associate { paid ->
                val expense = space.expenses[records[paid.id]]
                val others = expense?.let { it.cents - (it.shares[selfId] ?: 0L) } ?: 0L
                paid.id to minOf(paid.amountMinor, others)
            }.toMutableMap()
    val advances = dao.movements(spaceId, LinkRole.ADVANCE).associate { it.id to it.amountMinor }.toMutableMap()
    val reimbursements = space.household.entries.mapTo(mutableSetOf()) { it.id }
    received.forEach { refund ->
        val record = records[refund.id] ?: return@forEach
        val left =
            when {
                record in reimbursements -> advances
                space.expenses[record]?.settlement == true -> expenses
                else -> return@forEach
            }
        var amount = refund.amountMinor
        left.keys.forEach { expense ->
            val covered = minOf(amount, left.getValue(expense))
            if (covered > 0) {
                dao.save(RefundEntity(expense, refund.id, covered))
                left[expense] = left.getValue(expense) - covered
                amount -= covered
            }
        }
    }
}

/** What was put into a joint account, which is filed under the household's own category meanwhile. */
internal val putIn = setOf(LinkRole.ADVANCE, LinkRole.CONTRIBUTION)

/** Unties a movement of the owner's from its record, back under the category it had. */
internal suspend fun CentsDatabase.letGo(
    transactionId: Long,
    clock: Clock,
) {
    val dao = sharedDao()
    val link = dao.link(transactionId) ?: return
    dao.unlink(transactionId)
    dao.forgetRefunds(transactionId)
    val movement = transactionDao().findById(transactionId)?.takeIf { link.role in putIn } ?: return
    val before = link.categoryId?.takeIf { categoryDao().findById(it) != null }
    transactionDao().update(movement.copy(categoryId = before, updatedAt = clock.instant()))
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
