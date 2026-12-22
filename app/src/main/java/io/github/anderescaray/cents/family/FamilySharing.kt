package io.github.anderescaray.cents.family

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.anderescaray.cents.sharedsync.SharedCipher
import io.github.anderescaray.cents.sharedsync.SharedSync
import io.github.anderescaray.cents.sharedsync.SyncVault
import io.github.anderescaray.cents.sharedsync.newSecret
import io.github.anderescaray.cents.sharedsync.openEnvelope
import io.github.anderescaray.cents.sharedsync.seal
import io.github.anderescaray.cents.sharedsync.secret
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

internal const val PRIVATE_PREFIX = "cents-family-v1:"

internal class PrivateTicket(
    room: String,
    token: String,
) {
    private val purpose = "family/v1/$room"
    private val key = SecretKeySpec(secret(token), "AES")
    val proof = SharedCipher(room, token).encrypt(purpose, "").first

    fun encode(report: FamilyReport) = seal(key, purpose, Json.encodeToString(report).toByteArray())

    fun decode(value: String): FamilyReport = Json.decodeFromString(openEnvelope(key, purpose, value).decodeToString())
}

@Serializable
internal data class Reader(
    val token: String,
    val outgoing: Boolean = false,
    val label: String = "",
    val report: FamilyReport? = null,
    val pendingRemoval: Boolean = false,
)

internal typealias Views = Map<String, Reader>

/** Separate keys and recipient-specific permissions. A household member never inherits read grants. */
@Singleton
class FamilySharing
    @Inject
    constructor(
        @ApplicationContext context: Context,
        private val transport: SharedSync,
        internal val projection: FamilyProjection,
    ) {
        private val vault by lazy { SyncVault(context, "-family") }
        private val lock = Mutex()
        internal val current = MutableStateFlow<Map<String, Views>>(emptyMap())
        internal val configured get() = transport.configured

        private suspend fun <T> guarded(action: suspend () -> T) =
            withContext(Dispatchers.IO) {
                lock.withLock { action() }
            }

        private fun load(room: String): Views {
            val existing = current.value[room]
            if (existing != null) return existing
            val data = vault[room]?.let { Json.decodeFromString<Views>(it) }.orEmpty()
            current.update { it + (room to data) }
            return data
        }

        private fun save(
            room: String,
            data: Views,
        ) {
            vault[room] = if (data.isEmpty()) null else Json.encodeToString(data)
            current.update { it + (room to data) }
        }

        suspend fun forget(room: String) = guarded { save(room, emptyMap()) }

        internal suspend fun request(room: String) =
            guarded {
                val token = newSecret()
                val proof = PrivateTicket(room, token).proof
                rpc(room, "request", proof)
                val active = load(room).filterValues { it.outgoing || it.report != null || it.pendingRemoval }
                save(room, active + (proof to Reader(token)))
            }

        internal suspend fun grant(
            room: String,
            token: String,
            label: String,
            report: FamilyReport,
        ) = guarded {
            val ticket = PrivateTicket(room, token)
            require(ticket.proof !in load(room) && label.isNotBlank())
            val payload = ticket.encode(report)
            // Persist the revocation handle before sending, even if the response is lost.
            save(room, load(room) + (ticket.proof to Reader(token, outgoing = true, label = label)))
            rpc(room, "grant", ticket.proof, payload)
        }

        internal suspend fun remove(
            room: String,
            proof: String,
        ) = guarded {
            val before = load(room)
            val row = before.getValue(proof).copy(report = null, pendingRemoval = true)
            save(room, before + (proof to row))
            rpc(room, "remove", proof)
            save(room, before - proof)
        }

        suspend fun sync(
            room: String,
            selfId: String,
            name: String,
        ) {
            if (!configured) return
            try {
                refresh(room, selfId, name)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The household exchange has already succeeded. Show private sync errors in its own sheet.
                failures.update { it + room }
            }
        }

        internal val failures = MutableStateFlow(emptySet<String>())

        internal suspend fun refresh(
            room: String,
            self: String,
            name: String,
        ) = guarded {
            val local = load(room)
            if (local.isNotEmpty()) reconcile(room, local, self, name)
            failures.update { it - room }
        }

        private suspend fun reconcile(
            room: String,
            local: Views,
            self: String,
            name: String,
        ) {
            val remote = rpc(room, "list").jsonObject
            val remaining = local.filterKeys { it in remote }.toMutableMap()
            if (remaining.size != local.size) save(room, remaining.toMap())
            var snapshot: FamilyReport? = null
            for ((proof, link) in remaining.toMap()) {
                val row = remote.getValue(proof).jsonObject
                val ticket = PrivateTicket(room, link.token)
                require(ticket.proof == proof)
                when {
                    link.pendingRemoval -> {
                        rpc(room, "remove", proof)
                        remaining.remove(proof)
                    }

                    link.outgoing -> {
                        check(row.getValue("outgoing").jsonPrimitive.content == "true")
                        val fresh = snapshot ?: projection.snapshot(self, name).also { snapshot = it }
                        rpc(room, "publish", proof, ticket.encode(fresh))
                    }

                    row.getValue("active").jsonPrimitive.content == "true" -> {
                        val report = ticket.decode(row.getValue("payload").jsonPrimitive.content)
                        remaining[proof] = link.copy(report = report)
                    }
                }
            }
            if (remaining != local) save(room, remaining.toMap())
        }

        private suspend fun rpc(
            room: String,
            operation: String,
            proof: String? = null,
            payload: String? = null,
        ) = transport.call(
            "family",
            buildJsonObject {
                put("room", room)
                put("operation", operation)
                put("proof", proof)
                put("sealed", payload)
            },
        )
    }
