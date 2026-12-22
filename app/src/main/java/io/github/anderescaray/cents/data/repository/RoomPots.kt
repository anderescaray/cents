package io.github.anderescaray.cents.data.repository

import androidx.room.withTransaction
import io.github.anderescaray.cents.data.local.CentsDatabase
import io.github.anderescaray.cents.data.local.dao.PotRow
import io.github.anderescaray.cents.data.local.entity.PotEntity
import io.github.anderescaray.cents.domain.model.AccountType
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.model.PotSummary
import io.github.anderescaray.cents.domain.model.Reservation
import io.github.anderescaray.cents.domain.model.SavingsPot
import io.github.anderescaray.cents.domain.repository.PotRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import javax.inject.Inject

class RoomPots
    @Inject
    constructor(
        private val database: CentsDatabase,
    ) : PotRepository {
        private val pots = database.potDao()

        override fun observe(accountId: Long): Flow<List<SavingsPot>> =
            pots.observe(accountId).map { rows -> rows.map { it.toDomain() } }.distinctUntilChanged()

        override suspend fun reminders(): List<SavingsPot> = pots.monthly().map { it.toDomain() }

        override suspend fun replace(
            accountId: Long,
            before: SavingsPot?,
            after: SavingsPot?,
        ): Boolean =
            database.withTransaction {
                val balance = database.accountDao().balanceOf(accountId)
                val account =
                    database.accountDao().findById(accountId)?.takeIf { !it.archived && it.type != AccountType.BROKER }
                if (account == null || balance == null) return@withTransaction false
                val current = PotSummary(Money(balance, account.currency), pots.of(accountId).map { it.toDomain() })
                val accepted = current.accepts(before, after)
                when {
                    !accepted -> Unit
                    after != null -> pots.save(after.toEntity(accountId, account.currency))
                    before != null -> pots.delete(before.id)
                }
                accepted
            }
    }

private fun PotSummary.accepts(
    before: SavingsPot?,
    after: SavingsPot?,
): Boolean {
    val id = before?.id ?: after?.id
    val previous = before?.reserved(balance.currency) ?: Money.zero(balance.currency)
    val updated = after?.reserved(balance.currency) ?: Money.zero(balance.currency)
    val grows = updated.minorUnits > previous.minorUnits
    return id != null &&
        pots.find { it.id == id } == before &&
        (!updated.isNegative || updated.minorUnits >= previous.minorUnits) &&
        !(grows && (free + previous - updated).isNegative)
}

private fun PotRow.toDomain() =
    SavingsPot(
        id = pot.id,
        name = pot.name,
        target = pot.targetMinor?.let { Money(it, pot.currency) },
        monthly = pot.monthlyMinor?.let { Money(it, pot.currency) },
        changes =
            Json.decodeFromString<List<List<Long>>>(pot.changes).map { (day, delta) ->
                Reservation(LocalDate.ofEpochDay(day), Money(delta, pot.currency))
            },
        spent = spentMinor.takeIf { it != 0L }?.let { Money(it, pot.currency) },
    )

private fun SavingsPot.toEntity(
    accountId: Long,
    currency: String,
) = PotEntity(
    id = id,
    accountId = accountId,
    name = name,
    targetMinor = target?.minorUnits,
    monthlyMinor = monthly?.minorUnits,
    currency = currency,
    changes = Json.encodeToString(changes.map { listOf(it.day.toEpochDay(), it.delta.minorUnits) }),
)
