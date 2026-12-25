package io.github.anderescaray.cents.shared

import androidx.room.withTransaction
import io.github.anderescaray.cents.data.local.CentsDatabase
import io.github.anderescaray.cents.data.local.entity.SharedLinkEntity
import io.github.anderescaray.cents.data.local.entity.TransactionEntity
import io.github.anderescaray.cents.domain.model.LinkRole
import io.github.anderescaray.cents.domain.model.SharedLink
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** Where a payment shows up in the owner's own books, if it does. */
sealed interface Booking {
    /** Only in the space: cash, or an account this app does not keep. */
    data object None : Booking

    /** A new movement in one of the owner's accounts. */
    data class Record(
        val accountId: Long,
        val categoryId: Long? = null,
        val note: String = "",
    ) : Booking

    /** A movement that is already there, captured from the bank or typed. */
    data class Existing(
        val transactionId: Long,
    ) : Booking
}

/** A movement of the owner's that might be the one meant. */
data class Alike(
    val id: Long,
    val note: String,
    val date: LocalDate,
)

/** Something deleted from a space, whole, and the movements it was tied to. */
class Erased internal constructor(
    internal val spaceId: String,
    internal val expense: SharedExpense?,
    internal val entry: HouseEntry?,
    internal val links: Map<Long, SharedLink>,
)

/** What was confirmed is not what the books say any more: it has to be looked at again. */
class Stale : IllegalStateException("Changed since it was shown")

/** Payments already made rest on it, and have to be settled first. */
class StillSettled : IllegalStateException("Payments rest on it")

/** What one confirmed payment wrote, and what it takes to take all of it back. */
class Recorded internal constructor(
    internal val records: List<Pair<String, String>>,
    /** The movement made for it, when it was not the bank's already. */
    internal val created: Long? = null,
)

/** A standalone debt between the owner and one person, outside any bank movement or space. */
data class DirectDebt(
    val personId: String,
    val personName: String,
    val cents: Long,
    val title: String,
    val owesMe: Boolean,
    val date: LocalDate? = null,
)

/** How what was paid over a debt is kept: under whose name, and as what. */
data class ExcessDebt(
    val personName: String,
    val title: String,
    val youLabel: String,
)

/** An existing personal bank movement being assigned to people outside shared spaces. */
data class DirectMovement(
    val transactionId: Long,
    val cents: Long,
    val title: String,
    val date: LocalDate,
)

/**
 * Where the owner's own books and a space meet. The movement is the bank's and is never touched:
 * what is written is that it belongs to a space, and as what (`docs/shared-finances.md`).
 *
 * Over detekt's function limit: one function per way a movement and a space can meet.
 */
@Suppress("TooManyFunctions")
@Singleton
class SharedLedger
    @Inject
    constructor(
        private val database: CentsDatabase,
        private val store: SharedStore,
        private val clock: Clock,
    ) {
        private val dao = database.sharedDao()
        private val transactions = database.transactionDao()

        /** Which of the owner's movements each record is, by the record's id. */
        val links: Flow<Map<String, Long>> =
            dao.observeLinks().map { rows -> rows.associate { it.recordId to it.transactionId } }

        /** The owner paid [expense] with movement [transactionId], for everyone in the space. */
        suspend fun share(
            transactionId: Long,
            spaceId: String,
            expense: SharedExpense,
        ) = pay(spaceId, expense, Booking.Existing(transactionId))

        /** Records a standalone debt in the local direct ledger, touching no bank account. */
        suspend fun recordDirectDebt(
            debt: DirectDebt,
            youLabel: String,
        ): Recorded =
            database.withTransaction {
                val book = store.edit { it.withDirectPeople(mapOf(debt.personId to debt.personName), youLabel) }
                val self = book.selfId
                val day = debt.date ?: LocalDate.now(clock)
                val expense =
                    SharedExpense(
                        id = newId(),
                        title = debt.title.trim(),
                        cents = debt.cents,
                        payer = if (debt.owesMe) self else debt.personId,
                        shares = mapOf((if (debt.owesMe) debt.personId else self) to debt.cents),
                        date = day.toString(),
                        by = self,
                    )
                pay(DIRECT_LEDGER_ID, expense, Booking.None)
                Recorded(listOf(DIRECT_LEDGER_ID to expense.id))
            }

        /**
         * Pays [due] down with [cents], if it still stands exactly as it was shown.
         *
         * More than is pending is only taken with [excess], the name it is kept under as a new
         * debt the other way, and never from a movement: one movement is one record.
         */
        suspend fun settleDue(
            due: Due,
            cents: Long,
            date: LocalDate,
            booking: Booking = Booking.None,
            title: String = "",
            excess: ExcessDebt? = null,
        ): Recorded =
            database.withTransaction {
                val preview = due.preview(cents)
                require(preview.excess == 0L || (excess != null && booking == Booking.None))
                val paid = settlePayment(due.spaceId, due.payment, preview.settled, date, booking, title)
                if (preview.excess == 0L || excess == null) return@withTransaction paid
                val debt =
                    DirectDebt(due.other, excess.personName, preview.excess, excess.title, !due.incoming, date)
                Recorded(paid.records + recordDirectDebt(debt, excess.youLabel).records, paid.created)
            }

        /** Part or all of [payment], between any two people of the space, if it is still proposed. */
        suspend fun settlePayment(
            spaceId: String,
            payment: Payment,
            cents: Long,
            date: LocalDate,
            booking: Booking = Booking.None,
            title: String = "",
        ): Recorded =
            database.withTransaction {
                val book = store.load()
                if (payment !in
                    book.spaces[spaceId]
                        ?.resolved
                        ?.payments()
                        .orEmpty()
                ) {
                    throw Stale()
                }
                val settlement = payment.settle(cents, book.selfId, date).copy(title = title.trim())
                val movement = settle(spaceId, settlement, booking)
                Recorded(listOf(spaceId to settlement.id), movement.takeIf { booking is Booking.Record })
            }

        /**
         * A movement that is a new debt and not the paying of one: money lent, or money borrowed.
         * [before] is the balance it was shown on, and nothing may be pending the other way.
         */
        suspend fun newObligation(
            movement: DirectMovement,
            personId: String,
            personName: String,
            before: Long,
            youLabel: String,
        ): Recorded =
            database.withTransaction {
                val kind = transactions.findById(movement.transactionId)?.kind ?: throw Stale()
                val lending = kind == TransactionKind.EXPENSE
                require(if (lending) before >= 0 else before <= 0)
                if (store.load().directBalanceWith(personId) != before) throw Stale()
                val self = store.edit { it.withDirectPeople(mapOf(personId to personName), youLabel) }.selfId
                val record =
                    SharedExpense(
                        id = newId(),
                        title = movement.title.trim(),
                        cents = movement.cents,
                        payer = if (lending) self else personId,
                        shares = mapOf((if (lending) personId else self) to movement.cents),
                        date = movement.date.toString(),
                        by = self,
                    )
                if (lending) {
                    share(movement.transactionId, DIRECT_LEDGER_ID, record)
                } else {
                    store.update(DIRECT_LEDGER_ID) { it.save(record) }
                    val booking = Booking.Existing(movement.transactionId)
                    repay(DIRECT_LEDGER_ID, record.id, paying = false, record.cents, record.date, booking)
                }
                Recorded(listOf(DIRECT_LEDGER_ID to record.id))
            }

        /** Takes back a payment just recorded, and the movement that was made for it. */
        suspend fun undo(recorded: Recorded) {
            database.withTransaction {
                recorded.records.forEach { (space, record) -> takeOut(space, record) }
                recorded.created?.let { transactions.deleteById(it) }
            }
        }

        /** Changes [previous] into [next], if nobody has changed it since it was opened. */
        suspend fun edit(
            spaceId: String,
            previous: SharedExpense,
            next: SharedExpense,
        ) {
            database.withTransaction {
                val space = store.load().spaces[spaceId]
                if (space?.resolved?.expenses?.get(previous.id) != previous) throw Stale()
                // The bank says what a linked one cost. Its movement has to be let go first.
                if (dao.linksTo(spaceId, previous.id).isNotEmpty() && next.cents != previous.cents) throw Stale()
                store.update(spaceId) { it.saveNamed(next) }
            }
        }

        /** Splits an existing bank expense across [people] in the local direct ledger without creating a space. */
        suspend fun shareWithPeople(
            movement: DirectMovement,
            people: Map<String, String>,
            shares: Map<String, Long>,
            youLabel: String,
        ) = database.withTransaction {
            val book = store.edit { it.withDirectPeople(people, youLabel) }
            val self = book.selfId
            val expense =
                SharedExpense(
                    id = newId(),
                    title = movement.title.trim(),
                    cents = movement.cents,
                    payer = self,
                    shares = shares,
                    date = movement.date.toString(),
                    by = self,
                )
            share(movement.transactionId, DIRECT_LEDGER_ID, expense)
        }

        /**
         * Records an existing bank expense given wholly to [personId] in the local direct ledger.
         * Records a settlement when the owner already owed them at least [movement.cents] individually;
         * otherwise records a shared expense so future repayments reconcile against it.
         */
        suspend fun giveToPerson(
            movement: DirectMovement,
            personId: String,
            personName: String,
            youLabel: String,
        ) = database.withTransaction {
            val book = store.edit { it.withDirectPeople(mapOf(personId to personName), youLabel) }
            val self = book.selfId
            val directBalance = book.directBalanceWith(personId)
            val isSettlement = directBalance <= -movement.cents
            val record =
                SharedExpense(
                    id = newId(),
                    title = movement.title.trim(),
                    cents = movement.cents,
                    payer = self,
                    shares = mapOf(personId to movement.cents),
                    settlement = isSettlement,
                    date = movement.date.toString(),
                    by = self,
                )
            if (isSettlement) {
                settle(DIRECT_LEDGER_ID, record, Booking.Existing(movement.transactionId))
            } else {
                share(movement.transactionId, DIRECT_LEDGER_ID, record)
            }
        }

        /** Records an existing bank income received from [personId] in the local direct ledger. */
        suspend fun receiveFromPerson(
            movement: DirectMovement,
            personId: String,
            personName: String,
            youLabel: String,
        ) = database.withTransaction {
            val book = store.edit { it.withDirectPeople(mapOf(personId to personName), youLabel) }
            val self = book.selfId
            val settlement =
                SharedExpense(
                    id = newId(),
                    title = movement.title.trim(),
                    cents = movement.cents,
                    payer = personId,
                    shares = mapOf(self to movement.cents),
                    settlement = true,
                    date = movement.date.toString(),
                    by = self,
                )
            settle(DIRECT_LEDGER_ID, settlement, Booking.Existing(movement.transactionId))
        }

        /** Something the owner paid for the space, and the movement it is in their own books, if any. */
        suspend fun pay(
            spaceId: String,
            expense: SharedExpense,
            booking: Booking,
        ) = database.withTransaction {
            val known = store.load().spaces[spaceId] ?: throw Stale()
            // Somebody may have been taken out of it while the form was open.
            if (!known.members.keys.containsAll(expense.shares.keys + expense.payer)) throw Stale()
            store.update(spaceId) { it.saveNamed(expense) }
            val filed =
                store
                    .load()
                    .spaces
                    .getValue(spaceId)
                    .expenses
                    .getValue(expense.id)
                    .category
            book(booking, TransactionKind.EXPENSE, expense.cents, expense.date)?.let { movement ->
                link(movement, spaceId, expense.id, LinkRole.EXPENSE)
                val group = movement.groupId ?: database.groupDao().ofSpace(spaceId)?.id
                transactions.update(movement.copy(groupId = group, categoryId = personalCategory(movement, filed)))
            }
            reconcile(spaceId)
        }

        /** The category it has, remembered for next time, or the one used last time. */
        private suspend fun personalCategory(
            movement: TransactionEntity,
            spaceCategory: String,
        ): Long? {
            if (spaceCategory.isBlank() || transactions.isSplit(movement.id)) return movement.categoryId
            val used = movement.categoryId
            if (used != null) store.configure { it.copy(categories = it.categories + (spaceCategory to used)) }
            val remembered = store.load().settings.categories[spaceCategory]
            return used ?: remembered?.let { database.categoryDao().findById(it)?.id }
        }

        /** The movements that could be the one a record of [cents] on [date] is about. */
        suspend fun alike(
            cents: Long,
            paying: Boolean,
            date: LocalDate,
        ): List<Alike> =
            dao
                .alike(
                    if (paying) TransactionKind.EXPENSE else TransactionKind.INCOME,
                    cents,
                    date.minusDays(DAYS_NEAR),
                    date.plusDays(DAYS_NEAR),
                ).map { Alike(it.id, it.note.orEmpty(), it.date) }

        /**
         * Ties movement [transactionId] to an expense the space already has. It keeps what the
         * space agreed on, down to who shares it.
         */
        suspend fun attach(
            transactionId: Long,
            spaceId: String,
            expenseId: String,
        ) = database.withTransaction {
            val book = store.load()
            val expense =
                book.spaces
                    .getValue(spaceId)
                    .expenses
                    .getValue(expenseId)
            val booking = Booking.Existing(transactionId)
            if (expense.settlement) {
                val paying = expense.payer == book.selfId
                repay(spaceId, expenseId, paying, expense.cents, expense.date, booking)
            } else {
                pay(spaceId, expense, booking)
            }
        }

        /** The owner paid for something of the household's out of their own pocket. */
        suspend fun advance(
            transactionId: Long,
            spaceId: String,
            entry: HouseEntry,
        ) = database.withTransaction {
            require(entry.kind == HouseKind.ADVANCE)
            val movement = checkNotNull(transactions.findById(transactionId))
            link(movement, spaceId, entry.id, LinkRole.ADVANCE)
            contribution(movement, spaceId)
            store.update(spaceId) { it.saveNamed(entry) }
        }

        /** Money the owner put into a joint account. */
        suspend fun contribute(
            spaceId: String,
            entry: HouseEntry,
            booking: Booking,
        ) = database.withTransaction {
            require(entry.kind == HouseKind.DEPOSIT)
            store.update(spaceId) { it.save(entry) }
            book(booking, TransactionKind.EXPENSE, entry.cents, entry.date)?.let { movement ->
                link(movement, spaceId, entry.id, LinkRole.CONTRIBUTION)
                contribution(movement, spaceId)
            }
        }

        /**
         * A repayment between two people, in the space and, when the owner is one of them, in their
         * books: spending on the day they paid, or less spent back when they paid for the others.
         */
        suspend fun settle(
            spaceId: String,
            settlement: SharedExpense,
            booking: Booking = Booking.None,
        ): Long? =
            database.withTransaction {
                require(settlement.settlement)
                store.update(spaceId) { it.save(settlement) }
                val self = store.load().selfId
                repay(spaceId, settlement.id, settlement.payer == self, settlement.cents, settlement.date, booking)
            }

        /** The household gave the owner back what they advanced, or the owner paid it what they owed. */
        suspend fun repayHousehold(
            spaceId: String,
            entry: HouseEntry,
            booking: Booking,
        ) = database.withTransaction {
            require(entry.kind == HouseKind.REFUND || entry.kind == HouseKind.REPAY)
            store.update(spaceId) { it.save(entry) }
            repay(spaceId, entry.id, entry.kind == HouseKind.REPAY, entry.cents, entry.date, booking)
        }

        private suspend fun repay(
            spaceId: String,
            recordId: String,
            paying: Boolean,
            cents: Long,
            date: String,
            booking: Booking,
        ): Long? {
            val kind = if (paying) TransactionKind.EXPENSE else TransactionKind.INCOME
            val movement = book(booking, kind, cents, date) ?: return null
            link(movement, spaceId, recordId, if (paying) LinkRole.PAID else LinkRole.RECEIVED)
            reconcile(spaceId)
            return movement.id
        }

        /** Takes the movement out of the space's books, and with [erase] out of the space too. */
        suspend fun unlink(
            transactionId: Long,
            erase: Boolean,
        ) = database.withTransaction {
            val link = dao.link(transactionId) ?: return@withTransaction
            dao.unlink(transactionId)
            dao.forgetRefunds(transactionId)
            val movement = transactions.findById(transactionId)
            if (movement != null && link.role in putIn) {
                val before = link.categoryId?.takeIf { database.categoryDao().findById(it) != null }
                transactions.update(movement.copy(categoryId = before, updatedAt = clock.instant()))
            }
            if (erase && link.spaceId in store.load().spaces) {
                store.update(link.spaceId) { space ->
                    space.without(link.recordId)
                }
            }
            reconcile(link.spaceId)
        }

        /**
         * Deletes [recordId] from the space, and hands back what it takes to undo that. Not while
         * payments already made rest on it: those are looked at first.
         */
        suspend fun erase(
            spaceId: String,
            recordId: String,
        ): Erased =
            database.withTransaction {
                val space = store.load().spaces[spaceId]?.resolved ?: throw Stale()
                val expense = space.expenses[recordId]
                if (expense != null && space.settledBy(expense).isNotEmpty()) throw StillSettled()
                takeOut(spaceId, recordId)
            }

        private suspend fun takeOut(
            spaceId: String,
            recordId: String,
        ): Erased =
            database.withTransaction {
                val space = store.load().spaces.getValue(spaceId)
                val movements =
                    dao.linksTo(spaceId, recordId).associate {
                        it.transactionId to
                            checkNotNull(dao.linkOf(it.transactionId))
                    }
                movements.keys.forEach { unlink(it, erase = false) }
                store.update(spaceId) { it.without(recordId) }
                Erased(spaceId, space.expenses[recordId], space.household.entries.find { it.id == recordId }, movements)
            }

        suspend fun restore(erased: Erased) =
            database.withTransaction {
                store.update(erased.spaceId) { space ->
                    val withExpense = erased.expense?.let(space::save) ?: space
                    erased.entry?.let(withExpense::save) ?: withExpense
                }
                erased.links.forEach { (id, link) ->
                    val movement = transactions.findById(id) ?: return@forEach
                    dao.restore(id, link)
                    if (link.role in putIn) contribution(movement, erased.spaceId)
                }
                reconcile(erased.spaceId)
            }

        private suspend fun reconcile(spaceId: String) {
            val book = store.load()
            book.spaces[spaceId]?.let { database.reconcile(spaceId, it.resolved, book.selfId) }
        }

        private suspend fun link(
            movement: TransactionEntity,
            spaceId: String,
            recordId: String,
            role: LinkRole,
        ) {
            if (dao.link(movement.id) != null) throw Stale()
            check(movement.transferId == null && movement.tradeId == null)
            require(movement.kind == if (role == LinkRole.RECEIVED) TransactionKind.INCOME else TransactionKind.EXPENSE)
            dao.save(SharedLinkEntity(movement.id, spaceId, recordId, role, movement.categoryId))
        }

        /** Under the household's own category, whole: what it was spent on is the household's to say. */
        private suspend fun contribution(
            movement: TransactionEntity,
            spaceId: String,
        ) {
            store.update(spaceId) { it.withContributions(database, clock) }
            val category =
                store
                    .load()
                    .spaces
                    .getValue(spaceId)
                    .local.contributions
            transactions.clearAllocations(movement.id)
            transactions.update(movement.copy(categoryId = category, updatedAt = clock.instant()))
        }

        private suspend fun book(
            booking: Booking,
            kind: TransactionKind,
            cents: Long,
            date: String,
        ): TransactionEntity? {
            val id =
                when (booking) {
                    Booking.None -> {
                        return null
                    }

                    is Booking.Existing -> {
                        booking.transactionId
                    }

                    is Booking.Record -> {
                        val account = checkNotNull(database.accountDao().findById(booking.accountId))
                        val now = clock.instant()
                        transactions.insert(
                            TransactionEntity(
                                accountId = account.id,
                                categoryId = booking.categoryId.takeIf { kind == TransactionKind.EXPENSE },
                                kind = kind,
                                amountMinor = cents,
                                currency = account.currency,
                                date = LocalDate.parse(date),
                                note = booking.note.ifBlank { null },
                                createdAt = now,
                                updatedAt = now,
                            ),
                        )
                    }
                }
            // A movement edited or deleted since it was shown is not the one that was confirmed.
            return transactions.findById(id)?.takeIf { it.amountMinor == cents } ?: throw Stale()
        }

        private companion object {
            const val DAYS_NEAR = 7L
            val putIn = setOf(LinkRole.ADVANCE, LinkRole.CONTRIBUTION)
        }
    }

/** Adds [name] to the local direct ledger (creating it if needed) and returns their new member id. */
internal suspend fun SharedStore.addDirectPerson(
    name: String,
    youLabel: String,
): String {
    val clean = name.trim()
    require(clean.isNotBlank())
    val personId = newId()
    edit { book -> book.withDirectPeople(mapOf(personId to clean), youLabel) }
    return personId
}
