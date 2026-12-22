package io.github.anderescaray.cents.shared

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.anderescaray.cents.family.FamilySharing
import io.github.anderescaray.cents.sharedsync.SharedSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import javax.inject.Inject
import javax.inject.Singleton

private val Context.sharedSpaces by preferencesDataStore(name = "shared_spaces")
private val ledger = stringPreferencesKey("ledger_v1")

@Singleton
class SharedStore
    @Inject
    constructor(
        @ApplicationContext context: Context,
        internal val transport: SharedSync,
        private val family: FamilySharing,
    ) {
        private val storage = context.sharedSpaces
        private val initial by lazy { SharedBook(newId()) }
        internal val network = Mutex()
        val configured get() = transport.configured

        private fun read(raw: String?): SharedBook = raw?.let { bookJson.decodeFromString<SharedBook>(it) } ?: initial

        val data: Flow<SharedBook> = storage.data.map { read(it[ledger]) }.flowOn(Dispatchers.IO)

        internal suspend fun edit(transform: (SharedBook) -> SharedBook) =
            withContext(Dispatchers.IO) {
                storage.edit { prefs -> prefs[ledger] = bookJson.encodeToString(transform(read(prefs[ledger]))) }
                Unit
            }

        suspend fun update(
            spaceId: String,
            change: (Space) -> Space,
        ) = edit { book ->
            val old = book.spaces.getValue(spaceId)
            val next = change(old)
            book.copy(spaces = book.spaces + (spaceId to next.markChanges(old)))
        }

        suspend fun add(space: Space) =
            edit { book ->
                require(space.id !in book.spaces)
                book.copy(spaces = book.spaces + (space.id to space))
            }

        suspend fun associate(
            person: String,
            other: String?,
        ) = edit { book ->
            if (other == null) book.copy(aliases = book.aliases - person) else book.link(person, other)
        }

        suspend fun remove(space: Space) =
            network.withLock {
                if (space.linked) {
                    if (space.owner) transport.delete(space.id) else transport.leave(space.id)
                    if (space.isHouse) family.forget(space.id)
                }
                edit { it.copy(spaces = it.spaces - space.id) }
            }

        suspend fun invite(id: String): String =
            network.withLock {
                val space = data.first().spaces.getValue(id)
                require(space.owner && !space.direct)
                val code = transport.invite(id)
                if (!space.linked) update(id) { it.copy(linked = true, dirty = it.records().keys.toSet()) }
                exchange(id)
                code
            }

        suspend fun join(
            code: String,
            name: String,
        ): String =
            network.withLock {
                val id = transport.join(code.trim())
                val book = data.first()
                if (id !in book.spaces) {
                    val remote = decodeSpace(id, transport.exchange(id, emptyMap()))
                    val joined = remote.copy(members = remote.members + (book.selfId to name))
                    add(joined.markChanges(remote))
                }
                id
            }

        suspend fun revoke(id: String) = network.withLock { transport.revokeInvite(id) }

        suspend fun refresh(id: String) = network.withLock { exchange(id) }

        private suspend fun exchange(id: String) =
            withContext(Dispatchers.IO) {
                val snapshot = data.first().spaces[id] ?: return@withContext
                if (!snapshot.linked) return@withContext
                val records = snapshot.records()
                val sent = snapshot.dirty.associateWith { key -> records[key] ?: DELETED }
                val response = transport.exchange(id, sent)
                edit { book ->
                    val merged = book.spaces.getValue(id).mergeResponse(sent, response)
                    book.copy(spaces = book.spaces + (id to merged))
                }
                if (snapshot.isHouse) {
                    val self = data.first().selfId
                    family.sync(id, self, snapshot.members.getValue(self))
                }
            }
    }
