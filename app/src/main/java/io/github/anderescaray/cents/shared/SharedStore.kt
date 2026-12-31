package io.github.anderescaray.cents.shared

import androidx.room.withTransaction
import io.github.anderescaray.cents.data.local.CentsDatabase
import io.github.anderescaray.cents.data.local.entity.GroupEntity
import io.github.anderescaray.cents.data.local.entity.SharedSettingsEntity
import io.github.anderescaray.cents.data.local.entity.SpaceEntity
import io.github.anderescaray.cents.data.local.entity.SpaceRecordEntity
import io.github.anderescaray.cents.sharedsync.SharedSync
import io.github.anderescaray.cents.sharedsync.SyncRefused
import io.github.anderescaray.cents.sharedsync.WriteMode
import io.github.anderescaray.cents.sharedsync.recover
import io.github.anderescaray.cents.sharedsync.refreshRecovery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.io.IOException
import java.time.Clock
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/** A space still out of step after this many exchanges in a row waits for the next refresh. */
private const val MAX_ROUNDS = 200

/**
 * Every space, on this phone. Each edit is one database transaction that writes only the records
 * that changed and queues them for the service, so a phone that dies half way has either all of an
 * edit or none of it, and never one it forgot to send.
 */
@Suppress("TooManyFunctions")
@Singleton
class SharedStore
    @Inject
    constructor(
        private val database: CentsDatabase,
        internal val transport: SharedSync,
        private val clock: Clock,
    ) {
        private val dao = database.sharedDao()
        private val initial by lazy { SharedBook(newId()) }
        private val decoded = ConcurrentHashMap<String, Pair<Long, Space>>()

        /** One conversation with the service at a time, so that batches go out in order. */
        private val network = Mutex()
        val configured get() = transport.configured

        /** What the screens show, with every confirmed person under one name. */
        val data: Flow<SharedBook> =
            combine(dao.observeSpaces(), dao.observeSettings()) { _, _ -> }
                .map { load() }
                .map { book -> book.copy(spaces = book.spaces.mapValues { it.value.resolved }) }
                // Worked out here, off the main thread, and kept with the book.
                .onEach { it.totals }
                .flowOn(Dispatchers.IO)

        /** The book as it is stored, which is what an edit has to start from. */
        internal suspend fun load(): SharedBook =
            database.withTransaction {
                val settings = dao.settings()
                val rows = dao.spaces()
                decoded.keys.retainAll(rows.mapTo(mutableSetOf()) { it.id })
                SharedBook(
                    selfId = settings?.selfId ?: initial.selfId,
                    spaces = rows.associate { it.id to it.decode() },
                    settings = settings?.let { bookJson.decodeFromString(it.value) } ?: BookSettings(),
                )
            }

        private suspend fun SpaceEntity.decode(): Space {
            decoded[id]?.let { (seen, space) -> if (seen == version) return space }
            val records = dao.records(id).associate { it.id to it.value }
            return decodeSpace(id, records, bookJson.decodeFromString(state)).also { decoded[id] = version to it }
        }

        /** [queue] is false only for what came from the service, which must not be sent back. */
        internal suspend fun edit(
            queue: Boolean = true,
            transform: suspend (SharedBook) -> SharedBook,
        ): SharedBook =
            withContext(Dispatchers.IO) {
                database.withTransaction {
                    val before = load()
                    val after = transform(before)
                    (before.spaces.keys - after.spaces.keys).forEach { dao.deleteSpace(it) }
                    val written =
                        after.spaces.mapValues { (id, space) ->
                            val previous = before.spaces[id]
                            if (space === previous) space else write(space, previous, queue)
                        }
                    if (dao.settings() == null || before.selfId != after.selfId || before.settings != after.settings) {
                        dao.save(
                            SharedSettingsEntity(
                                selfId = after.selfId,
                                value = bookJson.encodeToString(after.settings),
                            ),
                        )
                    }
                    written.filter { (id, space) -> space !== before.spaces[id] }.forEach { (id, space) ->
                        database.reconcile(id, space.resolved, after.selfId)
                    }
                    after.copy(spaces = written)
                }
            }

        private suspend fun write(
            space: Space,
            previous: Space?,
            queue: Boolean,
        ): Space {
            val changed = space.changesSince(previous)
            val queued = if (queue) space.queue(changed, previous?.recordIds()) else space
            val next = queued.withPersonalSide(previous)
            dao.save(SpaceEntity(space.id, bookJson.encodeToString(next.local), Random.nextLong()))
            val (gone, kept) = changed.entries.partition { it.value == DELETED }
            dao.save(kept.map { SpaceRecordEntity(space.id, it.key, it.value) })
            gone.forEach { dao.deleteRecord(space.id, it.key) }
            // Deleted on another phone: the owner's movement stays, and is no longer that record.
            if (!queue && previous != null) {
                (previous.recordNames - space.recordNames)
                    .flatMap { dao.linksTo(space.id, it) }
                    .forEach { database.letGo(it.transactionId, clock) }
            }
            return next
        }

        /** A trip has its group among the personal ones, and a household its contribution category. */
        private suspend fun Space.withPersonalSide(previous: Space?): Space {
            if (household.accounts.isEmpty()) {
                if (!direct && name.isNotBlank()) keepGroup(previous)
                return this
            }
            // Only the first time, as with a trip's group: a category the owner deleted is not made again.
            return if (previous?.household?.accounts.isNullOrEmpty()) withContributions(database, clock) else this
        }

        private suspend fun Space.keepGroup(previous: Space?) {
            val group = database.groupDao().ofSpace(id)
            when {
                group != null && (group.name != name || group.archived != archived) -> {
                    database.groupDao().update(group.copy(name = name, archived = archived))
                }

                // Only the first time: a group the owner deleted stays deleted.
                group == null && !isHouse && previous?.name.isNullOrBlank() -> {
                    database.groupDao().insert(
                        GroupEntity(name = name, createdAt = clock.instant(), archived = archived, spaceId = id),
                    )
                }
            }
        }

        suspend fun update(
            spaceId: String,
            change: suspend (Space) -> Space,
        ) {
            edit { book ->
                val space = book.spaces.getValue(spaceId)
                book.copy(spaces = book.spaces + (spaceId to change(space)))
            }
        }

        suspend fun configure(change: (BookSettings) -> BookSettings) {
            edit { it.copy(settings = change(it.settings)) }
        }

        suspend fun add(space: Space) {
            edit { book ->
                require(space.id !in book.spaces)
                val own = space.members[book.selfId]
                book.copy(
                    spaces = book.spaces + (space.id to space),
                    settings = if (own == null || space.direct) book.settings else book.settings.copy(name = own),
                )
            }
        }

        suspend fun associate(
            person: String,
            other: String?,
        ) {
            edit { book -> if (other == null) book.unlink(person) else book.link(person, other) }
        }

        /** Whether [spaceId] has its group among the personal ones. */
        suspend fun hasGroup(spaceId: String): Boolean = database.groupDao().ofSpace(spaceId) != null

        /**
         * Takes [space] off this phone, and this phone, or everyone when [destroy], out of it. The
         * group it made goes with it, or stays archived as one of the owner's own with [keepGroup].
         * Its movements stay either way. The id of a group that was deleted is returned.
         */
        suspend fun remove(
            space: Space,
            destroy: Boolean = false,
            keepGroup: Boolean = false,
        ): Long? =
            network.withLock {
                if (space.linked && !space.local.lost) transport.depart(space.id, destroy)
                var deleted: Long? = null
                edit { book ->
                    val groups = database.groupDao()
                    groups.ofSpace(space.id)?.let {
                        if (keepGroup) {
                            groups.update(it.copy(archived = true, spaceId = null))
                        } else {
                            groups.deleteById(it.id)
                            deleted = it.id
                        }
                    }
                    book.copy(spaces = book.spaces - space.id)
                }
                // It is gone already. A copy that could not be brought up to date is by the next refresh.
                if (configured) {
                    try {
                        refreshRecovery()
                    } catch (_: IOException) {
                        Unit
                    }
                }
                deleted
            }

        /** Shares the space for the first time if it is not shared yet, and gives a code for it. */
        suspend fun invite(id: String): String =
            network.withLock {
                val space = load().spaces.getValue(id)
                require(space.admin && !space.direct)
                if (!space.linked) {
                    transport.open(id)
                    update(id) { it.local { copy(linked = true, admin = true, dirty = it.recordIds()) } }
                }
                exchange(id)
                transport.invite(id)
            }

        suspend fun join(
            code: String,
            name: String,
        ): String =
            network.withLock {
                require(name.isNotBlank())
                val id = transport.join(code)
                // Written down before anything else is asked of the network: the code is spent.
                edit(queue = false) { book ->
                    val known = book.spaces[id] ?: Space(id, "", emptyMap())
                    val joined =
                        known.copy(members = known.members + (book.selfId to name.trim())).local {
                            copy(
                                linked = true,
                                lost = false,
                                admin = false,
                                cursor = 0L,
                                dirty = dirty + memberRecord(book.selfId),
                            )
                        }
                    book.copy(spaces = book.spaces + (id to joined), settings = book.settings.copy(name = name.trim()))
                }
                exchange(id)
                id
            }

        suspend fun revoke(id: String) = network.withLock { transport.revokeInvite(id) }

        suspend fun refresh(id: String) = network.withLock { exchange(id) }

        suspend fun setAdmin(
            id: String,
            user: String,
            admin: Boolean,
        ) = network.withLock {
            transport.setAdmin(id, user, admin)
            exchange(id)
        }

        /** Disconnects a phone. What the person paid and owes stays: it happened. */
        suspend fun disconnect(
            id: String,
            user: String,
        ) = network.withLock {
            transport.removeMember(id, user)
            exchange(id)
        }

        /**
         * Takes [person] out of the space, and their phones with them. Only a phone needs the service:
         * a name is taken out here and sent like any other change.
         */
        suspend fun expel(
            id: String,
            person: String,
        ) = without(id, person) { space, self -> space.expel(person, LocalDate.now(clock), self) }

        /** From here on [entry] is [who], whose phone is the only one of the two that stays. */
        suspend fun same(
            id: String,
            entry: String,
            who: String,
        ) = without(id, entry) { space, _ -> space.forgettingPhones(entry).confirm(entry, who) }

        private suspend fun without(
            id: String,
            person: String,
            change: (Space, String) -> Space,
        ) = network.withLock {
            require(person != load().selfId)
            val phones = load().spaces.getValue(id).connected
            if (person in phones) {
                // First what they wrote last, which decides whether anything keeps their name.
                exchange(id)
                val latest = load()
                // Nobody loses their phone to a change that could not be made afterwards.
                change(latest.spaces.getValue(id), latest.selfId)
                latest
                    .spaces
                    .getValue(id)
                    .local.peers
                    .filter { it.person == person }
                    .forEach { transport.removeMember(id, it.user) }
            }
            edit { it.replace(change(it.spaces.getValue(id), it.selfId)) }
            if (person in phones) {
                // They are out already, and the rest is queued: the next refresh sends it.
                try {
                    exchange(id)
                } catch (_: IOException) {
                    Unit
                }
            }
        }

        /** Takes [contact] off the list of people, on this phone only. */
        internal suspend fun forget(contact: ContactEntry) {
            edit { it.forget(contact) }
        }

        /** Becomes the person a lost phone was, in every space it was in. */
        suspend fun recover(code: String): String =
            network.withLock {
                require(load().spaces.values.none { it.linked && !it.local.lost })
                val recovered = transport.recover(code)
                edit(queue = false) { book ->
                    val here = book.spaces.mapValues { it.value.asPerson(book.selfId, recovered.person) }
                    val shared =
                        recovered.spaces.associateWith { id ->
                            (
                                here[id] ?: Space(
                                    id,
                                    "",
                                    emptyMap(),
                                )
                            ).local { LocalState(linked = true, pinned = pinned, favorite = favorite) }
                        }
                    book.copy(selfId = recovered.person, spaces = here + shared)
                }
                recovered.spaces.forEach { exchange(it) }
                recovered.spaces.firstOrNull().orEmpty()
            }

        /** Writes the shared charges that have fallen due. Every phone may, and only one counts. */
        suspend fun generate(today: LocalDate = LocalDate.now(clock)) {
            if (load().spaces.values.none { it.due(today).isNotEmpty() }) return
            edit { book -> book.copy(spaces = book.spaces.mapValues { it.value.generate(today) }) }
        }

        internal suspend fun refreshRecovery() = transport.refreshRecovery(load().selfId)

        private suspend fun exchange(id: String) {
            repeat(MAX_ROUNDS) {
                if (!step(id)) return
            }
        }

        /** Sends one batch and takes in one page. True while there is more of either. */
        private suspend fun step(id: String): Boolean {
            val book =
                edit(queue = false) { book ->
                    val space = book.spaces[id]
                    if (space == null || !space.linked ||
                        space.local.lost
                    ) {
                        book
                    } else {
                        book.replace(space.readAgain().nextBatch())
                    }
                }
            val space = book.spaces[id]?.takeIf { it.linked && !it.local.lost }
            return when {
                space == null -> {
                    false
                }

                !transport.holds(id) -> {
                    lose(id)
                    false
                }

                else -> {
                    converse(book, space)
                }
            }
        }

        private suspend fun converse(
            book: SharedBook,
            space: Space,
        ): Boolean {
            val id = space.id
            val answer =
                try {
                    transport.exchange(id, book.selfId, space.local.cursor, space.local.outbox)
                } catch (refused: SyncRefused) {
                    if (!refused.denied) throw refused
                    return denied(space)
                }
            val next = edit(queue = false) { it.replace(it.spaces.getValue(id).receive(answer)) }.spaces.getValue(id)
            return answer.more || !answer.accepted || next.pending
        }

        /**
         * A refusal is either about one change only an administrator may make, or about this phone
         * altogether. Asking without the changes tells which.
         */
        private suspend fun denied(space: Space): Boolean {
            val batch = space.local.outbox
            val guarded =
                batch
                    ?.changes
                    .orEmpty()
                    .filterValues { it.mode == WriteMode.GUARD }
                    .keys
            if (batch == null || guarded.isEmpty()) {
                lose(space.id)
                return false
            }
            edit(queue = false) { book ->
                val current = book.spaces.getValue(space.id)
                // From the beginning, so that what was refused goes back to what everyone else has.
                val left = (batch.changes.keys - guarded).toSet()
                book.replace(current.local { copy(outbox = null, dirty = dirty + left - guarded, cursor = 0L) })
            }
            return true
        }

        private suspend fun lose(id: String) {
            transport.forget(id)
            edit(queue = false) { it.replace(it.spaces.getValue(id).local { copy(lost = true, outbox = null) }) }
        }

        private fun SharedBook.replace(space: Space) = copy(spaces = spaces + (space.id to space))

        /** Everything shared, brought up to date. The ones that failed are returned. */
        internal suspend fun refreshAll(): Set<String> {
            val failed = mutableSetOf<String>()
            data.first().spaces.values.filter { it.linked && !it.local.lost }.forEach { space ->
                // One space that cannot be reached must not keep the others waiting.
                try {
                    refresh(space.id)
                } catch (_: IOException) {
                    failed += space.id
                }
            }
            if (failed.isEmpty() && configured) network.withLock { refreshRecovery() }
            return failed
        }
    }
