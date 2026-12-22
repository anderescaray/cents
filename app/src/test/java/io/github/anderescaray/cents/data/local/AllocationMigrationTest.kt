package io.github.anderescaray.cents.data.local

import io.github.anderescaray.cents.data.export.BackupParse
import io.github.anderescaray.cents.data.export.BackupReader
import io.github.anderescaray.cents.data.export.BackupWriter
import io.github.anderescaray.cents.data.local.entity.CategoryEntity
import io.github.anderescaray.cents.data.repository.RoomBackupRepository
import io.github.anderescaray.cents.data.repository.RoomTransactionRepository
import io.github.anderescaray.cents.data.repository.TradeCashWriter
import io.github.anderescaray.cents.domain.model.CategoryAllocation
import io.github.anderescaray.cents.domain.model.CategoryKind
import io.github.anderescaray.cents.domain.model.TransactionKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class AllocationMigrationTest {
    @Test
    fun `v15 keeps one bank row through a split, backup restore, edit and undo`() =
        runTest {
            val old = MigrationTestDatabase()
            old.createVersion(15)
            val db = old.openWithMigrations()
            try {
                assertEquals(2_550L, moneyIn(db))
                val dao = db.transactionDao()
                assertTrue(dao.allAllocations().isEmpty())
                val first = db.addCategory("Food")
                val second = db.addCategory("Household")
                val parts = listOf(CategoryAllocation(first, 2_000L), CategoryAllocation(second, 550L))
                val clock = Clock.systemUTC()
                val repo = RoomTransactionRepository(dao, db, clock)
                val original = requireNotNull(repo.findById(1L))
                val split = original.copy(categoryId = first, allocations = parts)
                repo.updateTransaction(split)
                assertEquals(1, dao.count())
                val date = original.date
                assertEquals(2_550L, dao.observeTotalsBetween(date, date).first().expenseMinor)
                val totals = dao.observeTotalsByCategory(TransactionKind.EXPENSE, date, date, null).first()
                assertEquals(listOf(2_000L, 550L), totals.map { it.totalMinor })
                assertEquals(1, db.categoryDao().countTransactions(second))
                val invalid = split.copy(allocations = parts.dropLast(1))
                assertTrue(runCatching { repo.updateTransaction(invalid) }.isFailure)
                assertEquals(split, repo.findById(1L))
                val writer = TradeCashWriter(db.holdingDao(), db.tradeDao(), db.holdingValueDao(), dao, clock)
                val backup = RoomBackupRepository(db, clock, writer)
                val json = BackupWriter.toJson(backup.snapshot())
                repo.deleteTransaction(1L)
                assertTrue(dao.allAllocations().isEmpty())
                repo.restore(listOf(split))
                assertEquals(split, repo.findById(1L))
                repo.updateTransaction(original)
                assertTrue(dao.allAllocations().isEmpty())
                backup.restore((BackupReader.parse(json, CentsDatabase.VERSION) as BackupParse.Restorable).backup)
                assertEquals(split, repo.findById(1L))
            } finally {
                db.close()
            }
        }

    private suspend fun CentsDatabase.addCategory(name: String): Long =
        categoryDao().insert(
            CategoryEntity(name = name, kind = CategoryKind.EXPENSE, colorArgb = 0, createdAt = Instant.EPOCH),
        )
}
