package io.github.anderescaray.cents.data.pots

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.anderescaray.cents.data.local.dao.AccountDao
import io.github.anderescaray.cents.data.local.entity.AccountEntity
import io.github.anderescaray.cents.domain.model.AccountType
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.model.PotSummary
import io.github.anderescaray.cents.domain.model.Reservation
import io.github.anderescaray.cents.domain.model.SavingsPot
import io.github.anderescaray.cents.domain.repository.PotRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import javax.inject.Inject

class DataStorePots
    @Inject
    constructor(
        private val store: DataStore<Preferences>,
        private val accounts: AccountDao,
    ) : PotRepository {
        override fun observe(accountId: Long): Flow<List<SavingsPot>> =
            combine(accounts.observeById(accountId), store.data) { account, prefs ->
                account?.let { prefs.pots(it) }.orEmpty()
            }.distinctUntilChanged()

        override suspend fun reminders(): List<SavingsPot> {
            val prefs = store.data.first()
            return accounts
                .observeActive()
                .first()
                .filter { it.type != AccountType.BROKER }
                .flatMap { prefs.pots(it) }
                .filter { it.monthly != null }
        }

        override suspend fun replace(
            accountId: Long,
            before: SavingsPot?,
            after: SavingsPot?,
        ): Boolean {
            var saved = false
            store.edit { prefs ->
                val account = accounts.findById(accountId) ?: return@edit
                if (account.archived || account.type == AccountType.BROKER) return@edit
                val balance = accounts.balanceOf(accountId) ?: return@edit
                val summary = PotSummary(Money(balance, account.currency), prefs.pots(account))
                val next = summary.replacing(before, after) ?: return@edit
                if (next.isEmpty()) {
                    prefs.remove(account.potKey)
                } else {
                    prefs[account.potKey] = Json.encodeToString(next.map { it.record() })
                }
                saved = true
            }
            return saved
        }
    }

private fun PotSummary.replacing(
    before: SavingsPot?,
    after: SavingsPot?,
): List<SavingsPot>? {
    val id = before?.id ?: after?.id ?: return null
    val stale = pots.find { it.id == id } != before
    val previous = before?.reserved(balance.currency) ?: Money.zero(balance.currency)
    val updated = after?.reserved(balance.currency) ?: Money.zero(balance.currency)
    val exceedsFree = updated.minorUnits > previous.minorUnits && (free + previous - updated).isNegative
    return when {
        stale || updated.isNegative || exceedsFree -> null
        after == null -> pots.filterNot { it.id == id }
        before == null -> pots + after
        else -> pots.map { if (it.id == id) after else it }
    }
}

// A different account restored under a reused integer ID must not inherit these reservations.
private val AccountEntity.potKey
    get() = stringPreferencesKey("pots.v1.$id.${createdAt.toEpochMilli()}.$currency")

private fun Preferences.pots(account: AccountEntity): List<SavingsPot> =
    this[account.potKey]
        ?.let { raw ->
            Json.decodeFromString<List<PotRecord>>(raw).map { it.model(account.currency) }
        }.orEmpty()

@Serializable
private data class PotRecord(
    val id: String,
    val name: String,
    val target: Long?,
    val monthly: Long?,
    val entries: List<Entry>,
) {
    fun model(currency: String) =
        SavingsPot(
            id,
            name,
            target?.let { Money(it, currency) },
            monthly?.let { Money(it, currency) },
            entries.map { Reservation(LocalDate.ofEpochDay(it.day), Money(it.delta, currency)) },
        )
}

@Serializable
private data class Entry(
    val day: Long,
    val delta: Long,
)

private fun SavingsPot.record() =
    PotRecord(
        id,
        name,
        target?.minorUnits,
        monthly?.minorUnits,
        changes.map { Entry(it.day.toEpochDay(), it.delta.minorUnits) },
    )
