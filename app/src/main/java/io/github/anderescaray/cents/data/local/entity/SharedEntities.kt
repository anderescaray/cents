package io.github.anderescaray.cents.data.local.entity

import androidx.room.DatabaseView
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.anderescaray.cents.domain.model.LinkRole
import io.github.anderescaray.cents.domain.model.TransactionKind
import java.time.LocalDate

/** A space, with what this phone alone knows about it. [version] is another number after every write. */
@Entity(tableName = "shared_spaces")
data class SpaceEntity(
    @PrimaryKey
    val id: String,
    val state: String,
    val version: Long,
)

/** One record of a space, in the same shape it is sealed and sent in. */
@Entity(
    tableName = "shared_records",
    primaryKeys = ["spaceId", "id"],
    foreignKeys = [
        ForeignKey(
            entity = SpaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["spaceId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class SpaceRecordEntity(
    val spaceId: String,
    val id: String,
    val value: String,
)

/** Who the owner is in every space, and how they like their list. A single row. */
@Entity(tableName = "shared_settings")
data class SharedSettingsEntity(
    @PrimaryKey
    val id: Int = 0,
    val selfId: String,
    val value: String,
)

/**
 * What a personal movement is to a space.
 *
 * It outlives the space on purpose, so there is no foreign key to one: leaving a trip must not turn
 * a repayment into income after the fact.
 */
@Entity(
    tableName = "shared_links",
    foreignKeys = [
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["transactionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["spaceId", "recordId"])],
)
data class SharedLinkEntity(
    @PrimaryKey
    val transactionId: Long,
    val spaceId: String,
    /** The expense, settlement or joint entry it matches in the space. */
    val recordId: String,
    val role: LinkRole,
    /** The category it had before it was linked, for undoing that. */
    val categoryId: Long? = null,
)

/** How much of what [refundId] brought back pays for [expenseId]. */
@Entity(
    tableName = "expense_refunds",
    primaryKeys = ["expenseId", "refundId"],
    foreignKeys = [
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["expenseId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["refundId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["refundId"])],
)
data class RefundEntity(
    val expenseId: Long,
    val refundId: Long,
    val amountMinor: Long,
)

/**
 * What every income and expense report adds up: one row per category of each movement.
 *
 * Left out are transfers and the cash of trades, which are neither earned nor spent, and what other
 * people paid back. That comes off the expense it pays for instead, in that expense's own month and
 * spread over its categories to the cent. A balance never reads this: the money did move.
 */
@DatabaseView(viewName = "report_rows", value = REPORT_ROWS)
data class ReportRow(
    val id: Long,
    val accountId: Long,
    val groupId: Long?,
    val kind: TransactionKind,
    val date: LocalDate,
    val categoryId: Long?,
    val amountMinor: Long,
)

internal const val REPORT_ROWS = """
SELECT id, accountId, groupId, kind, date, categoryId,
       part - (refunded * (prior + part) / total - refunded * prior / total) AS amountMinor
FROM (
    SELECT t.id AS id, t.accountId AS accountId, t.groupId AS groupId, t.kind AS kind, t.date AS date,
           COALESCE(p.categoryId, t.categoryId) AS categoryId,
           COALESCE(p.amountMinor, t.amountMinor) AS part,
           t.amountMinor AS total,
           COALESCE((SELECT SUM(e.amountMinor) FROM category_allocations e
                     WHERE e.transactionId = t.id AND e.position < p.position), 0) AS prior,
           COALESCE((SELECT SUM(r.amountMinor) FROM expense_refunds r WHERE r.expenseId = t.id), 0) AS refunded
    FROM transactions t
    LEFT JOIN category_allocations p ON p.transactionId = t.id
    WHERE t.transferId IS NULL AND t.tradeId IS NULL
      AND NOT EXISTS (SELECT 1 FROM shared_links l WHERE l.transactionId = t.id AND l.role = 'RECEIVED')
)
WHERE refunded < total
"""
