package io.github.anderescaray.cents.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import io.github.anderescaray.cents.data.local.entity.RefundEntity
import io.github.anderescaray.cents.data.local.entity.SharedLinkEntity
import io.github.anderescaray.cents.data.local.entity.SharedSettingsEntity
import io.github.anderescaray.cents.data.local.entity.SpaceEntity
import io.github.anderescaray.cents.data.local.entity.SpaceRecordEntity
import io.github.anderescaray.cents.data.local.entity.TransactionEntity
import io.github.anderescaray.cents.domain.model.LinkRole
import io.github.anderescaray.cents.domain.model.SharedLink
import io.github.anderescaray.cents.domain.model.TransactionKind
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** Spaces, their records, and what ties them to the personal ledger. */
@Suppress("TooManyFunctions")
@Dao
interface SharedDao {
    @Query("SELECT * FROM shared_spaces ORDER BY rowid")
    fun observeSpaces(): Flow<List<SpaceEntity>>

    @Query("SELECT * FROM shared_spaces ORDER BY rowid")
    suspend fun spaces(): List<SpaceEntity>

    @Query("SELECT * FROM shared_records WHERE spaceId = :spaceId")
    suspend fun records(spaceId: String): List<SpaceRecordEntity>

    @Query("SELECT * FROM shared_settings WHERE id = 0")
    fun observeSettings(): Flow<SharedSettingsEntity?>

    @Query("SELECT * FROM shared_settings WHERE id = 0")
    suspend fun settings(): SharedSettingsEntity?

    @Upsert
    suspend fun save(settings: SharedSettingsEntity)

    @Upsert
    suspend fun save(space: SpaceEntity)

    @Upsert
    suspend fun save(records: List<SpaceRecordEntity>)

    @Query("DELETE FROM shared_records WHERE spaceId = :spaceId AND id = :id")
    suspend fun deleteRecord(
        spaceId: String,
        id: String,
    )

    @Query("DELETE FROM shared_spaces WHERE id = :id")
    suspend fun deleteSpace(id: String)

    @Upsert
    suspend fun save(link: SharedLinkEntity)

    @Upsert
    suspend fun save(refund: RefundEntity)

    @Query("SELECT * FROM shared_links ORDER BY transactionId")
    fun observeLinks(): Flow<List<SharedLinkEntity>>

    @Query("SELECT * FROM shared_links ORDER BY transactionId")
    suspend fun links(): List<SharedLinkEntity>

    @Query("SELECT * FROM shared_links WHERE transactionId = :transactionId")
    suspend fun link(transactionId: Long): SharedLinkEntity?

    @Query("SELECT * FROM shared_links WHERE spaceId = :spaceId AND recordId = :recordId")
    suspend fun linksTo(
        spaceId: String,
        recordId: String,
    ): List<SharedLinkEntity>

    /** Movements that could be the one the owner means: the same money, not part of a space yet. */
    @Query(
        """
        SELECT * FROM transactions
        WHERE kind = :kind AND amountMinor = :cents AND currency = 'EUR' AND transferId IS NULL AND tradeId IS NULL
          AND date BETWEEN :from AND :to AND id NOT IN (SELECT transactionId FROM shared_links)
        ORDER BY date DESC, id DESC LIMIT 5
        """,
    )
    suspend fun alike(
        kind: TransactionKind,
        cents: Long,
        from: LocalDate,
        to: LocalDate,
    ): List<TransactionEntity>

    /** What [transactionId] brought back, or was brought back for it: no longer, once it is unlinked. */
    @Query("DELETE FROM expense_refunds WHERE expenseId = :transactionId OR refundId = :transactionId")
    suspend fun forgetRefunds(transactionId: Long)

    @Query("DELETE FROM shared_links WHERE transactionId = :transactionId")
    suspend fun unlink(transactionId: Long)

    @Query("SELECT * FROM expense_refunds ORDER BY expenseId, refundId")
    suspend fun refunds(): List<RefundEntity>

    @Query("SELECT * FROM expense_refunds ORDER BY expenseId, refundId")
    fun observeRefunds(): Flow<List<RefundEntity>>

    @Query("SELECT * FROM expense_refunds WHERE expenseId = :id OR refundId = :id")
    suspend fun refundsOf(id: Long): List<RefundEntity>

    @Transaction
    suspend fun linkOf(id: Long): SharedLink? {
        val link = link(id) ?: return null
        val refunds =
            refundsOf(id).associate {
                (if (it.expenseId == id) it.refundId else it.expenseId) to
                    it.amountMinor
            }
        return SharedLink(link.spaceId, link.recordId, link.role, refunds, link.categoryId)
    }

    /** Puts back what deleting movement [id] took with it. */
    @Transaction
    suspend fun restore(
        id: Long,
        link: SharedLink,
    ) {
        save(SharedLinkEntity(id, link.spaceId, link.recordId, link.role, link.categoryId))
        link.refunds.filterKeys { link(it) != null }.forEach { (other, amount) ->
            val received = link.role == LinkRole.RECEIVED
            save(RefundEntity(if (received) other else id, if (received) id else other, amount))
        }
    }

    @Query("DELETE FROM shared_spaces")
    suspend fun deleteSpaces()

    @Query("DELETE FROM shared_links")
    suspend fun deleteLinks()

    @Query("DELETE FROM expense_refunds")
    suspend fun deleteRefunds()

    /** The owner's own movements of [role] in [spaceId], oldest first. */
    @Query(
        """
        SELECT t.* FROM transactions t INNER JOIN shared_links l ON l.transactionId = t.id
        WHERE l.spaceId = :spaceId AND l.role = :role ORDER BY t.date, t.id
        """,
    )
    suspend fun movements(
        spaceId: String,
        role: LinkRole,
    ): List<TransactionEntity>

    @Query(
        """
        DELETE FROM expense_refunds WHERE refundId IN
        (SELECT transactionId FROM shared_links WHERE spaceId = :spaceId AND role = 'RECEIVED')
        """,
    )
    suspend fun clearRefunds(spaceId: String)
}
