package io.github.anderescaray.cents.data.local

import io.github.anderescaray.cents.data.local.entity.PotEntity
import io.github.anderescaray.cents.data.repository.RoomTransactionRepository
import io.github.anderescaray.cents.domain.model.TransactionKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class SharedMigrationTest {
    @Test
    fun `v16 keeps its split movement, its group and every figure the reports show`() =
        runTest {
            val old = MigrationTestDatabase()
            old.createVersion(16)
            old.writeRaw(
                "INSERT INTO categories (id, name, kind, colorArgb, archived, sortOrder, createdAt) " +
                    "VALUES (1, 'Food', 'EXPENSE', 0, 0, 0, 0), (2, 'Home', 'EXPENSE', 0, 0, 1, 0)",
                "INSERT INTO movement_groups (id, name, archived, createdAt) VALUES (1, 'Trip', 0, 0)",
                "UPDATE transactions SET categoryId = 1, groupId = 1 WHERE id = 1",
                "INSERT INTO category_allocations (transactionId, position, categoryId, amountMinor) " +
                    "VALUES (1, 0, 1, 2000), (1, 1, 2, 550)",
            )
            val db = old.openWithMigrations()
            try {
                assertEquals(2_550L, moneyIn(db))
                val day = LocalDate.ofEpochDay(20_684)
                val totals =
                    db
                        .transactionDao()
                        .observeTotalsByCategory(
                            TransactionKind.EXPENSE,
                            day,
                            day,
                            null,
                        ).first()
                assertEquals(listOf(2_000L, 550L), totals.map { it.totalMinor })
                assertEquals(
                    2_550L,
                    db
                        .transactionDao()
                        .observeTotalsBetween(day, day)
                        .first()
                        .expenseMinor,
                )
                assertNull(checkNotNull(db.groupDao().findById(1)).spaceId)
                assertTrue(db.sharedDao().spaces().isEmpty())
            } finally {
                db.close()
            }
        }

    @Test
    fun `v15 can keep a pot, and deleting the pot leaves what was paid from it`() =
        runTest {
            val old = MigrationTestDatabase()
            old.createVersion(15)
            val db = old.openWithMigrations()
            try {
                db.potDao().save(PotEntity("p", 1, "Travel", null, null, "EUR", "[]"))
                val repo = RoomTransactionRepository(db.transactionDao(), db, Clock.systemUTC())
                repo.updateTransaction(checkNotNull(repo.findById(1)).copy(potId = "p"))
                assertEquals(
                    2_550L,
                    db
                        .potDao()
                        .of(1)
                        .single()
                        .spentMinor,
                )
                db.potDao().delete("p")
                assertNull(checkNotNull(repo.findById(1)).potId)
                assertEquals(2_550L, moneyIn(db))
            } finally {
                db.close()
            }
        }
}
