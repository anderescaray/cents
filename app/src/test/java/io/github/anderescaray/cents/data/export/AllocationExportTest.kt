package io.github.anderescaray.cents.data.export

import io.github.anderescaray.cents.domain.model.Backup
import io.github.anderescaray.cents.domain.model.BackupCategory
import io.github.anderescaray.cents.domain.model.BackupTransaction
import io.github.anderescaray.cents.domain.model.CategoryAllocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class AllocationExportTest {
    @Test
    fun `JSON keeps a single receipt and CSV totals the same cents in separate category rows`() {
        val categories =
            listOf("Food", "Hygiene").mapIndexed { index, name ->
                BackupCategory(index + 1L, name, "EXPENSE", 0, null, false, index)
            }
        val transaction =
            BackupTransaction(
                id = 1,
                accountId = 1,
                categoryId = 1,
                kind = "EXPENSE",
                amountMinor = 10_000,
                currency = "EUR",
                date = 1,
                note = null,
                transferId = null,
                tradeId = null,
                allocations = listOf(CategoryAllocation(1, 8001), CategoryAllocation(2, 1999)),
            )
        val backup = Backup(16, Instant.EPOCH, emptyList(), categories, listOf(transaction), emptyList(), emptyList())
        val parsed = BackupReader.parse(BackupWriter.toJson(backup), 16)
        assertEquals(BackupParse.Restorable(backup), parsed)
        val rows =
            BackupWriter
                .toCsv(backup)
                .lineSequence()
                .drop(1)
                .filter(String::isNotBlank)
                .toList()
        assertEquals(2, rows.size)
        assertTrue(rows[0].contains(",Food,EXPENSE,80.01,"))
        assertTrue(rows[1].contains(",Hygiene,EXPENSE,19.99,"))
    }
}
