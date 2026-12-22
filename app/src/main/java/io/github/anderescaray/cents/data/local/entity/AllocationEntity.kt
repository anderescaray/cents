package io.github.anderescaray.cents.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/** Present only on split movements. The first allocation also labels the original transaction. */
@Entity(
    tableName = "category_allocations",
    primaryKeys = ["transactionId", "position"],
    indices = [
        Index(value = ["categoryId", "transactionId"], unique = true),
    ],
    foreignKeys = [
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["transactionId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
)
data class AllocationEntity(
    val transactionId: Long,
    val position: Int,
    val categoryId: Long,
    val amountMinor: Long,
)
