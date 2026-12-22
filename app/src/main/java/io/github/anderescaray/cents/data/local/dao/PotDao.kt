package io.github.anderescaray.cents.data.local.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Query
import androidx.room.Upsert
import io.github.anderescaray.cents.data.local.entity.PotEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PotDao {
    @Query("$WITH_SPENT WHERE p.accountId = :accountId ORDER BY p.rowid")
    fun observe(accountId: Long): Flow<List<PotRow>>

    @Query("$WITH_SPENT WHERE p.accountId = :accountId ORDER BY p.rowid")
    suspend fun of(accountId: Long): List<PotRow>

    @Query(
        "$WITH_SPENT INNER JOIN accounts a ON a.id = p.accountId " +
            "WHERE p.monthlyMinor IS NOT NULL AND a.archived = 0 ORDER BY p.rowid",
    )
    suspend fun monthly(): List<PotRow>

    @Query("SELECT * FROM pots ORDER BY rowid")
    suspend fun all(): List<PotEntity>

    @Query("SELECT * FROM pots WHERE id = :id")
    suspend fun find(id: String): PotEntity?

    @Upsert
    suspend fun save(pot: PotEntity)

    @Query("DELETE FROM pots WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM pots")
    suspend fun deleteAll()
}

private const val WITH_SPENT =
    "SELECT p.*, COALESCE((SELECT SUM(t.amountMinor) FROM transactions t WHERE t.potId = p.id), 0) AS spentMinor " +
        "FROM pots p"

data class PotRow(
    @Embedded val pot: PotEntity,
    /** Movements that were paid from it. */
    val spentMinor: Long,
)
