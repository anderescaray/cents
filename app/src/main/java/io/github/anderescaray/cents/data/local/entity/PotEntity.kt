package io.github.anderescaray.cents.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Money set aside inside an account. It moves nothing: the account's balance does not know.
 *
 * [changes] is every reservation and withdrawal as JSON, `[[epochDay, cents], …]`: it is only ever
 * read and written whole, with the pot it belongs to.
 */
@Entity(
    tableName = "pots",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["accountId"])],
)
data class PotEntity(
    @PrimaryKey
    val id: String,
    val accountId: Long,
    val name: String,
    val targetMinor: Long?,
    val monthlyMinor: Long?,
    val currency: String,
    val changes: String,
)
