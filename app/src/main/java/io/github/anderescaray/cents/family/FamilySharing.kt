package io.github.anderescaray.cents.family

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.anderescaray.cents.sharedsync.Peer
import io.github.anderescaray.cents.sharedsync.SecretStore
import io.github.anderescaray.cents.sharedsync.SharedSync
import io.github.anderescaray.cents.sharedsync.SyncRefused
import io.github.anderescaray.cents.sharedsync.SyncVault
import io.github.anderescaray.cents.sharedsync.sealFor
import io.github.anderescaray.cents.sharedsync.text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
internal data class Shown(
    val version: String,
    val report: FamilyReport,
)

/** One household's private views, from this phone's side. */
@Serializable
internal data class Views(
    /** The phones the owner lets look, and what each was last sent. Blank when nothing has been. */
    val readers: Map<String, String> = emptyMap(),
    /** What others let the owner see, by the phone it came from. */
    val shown: Map<String, Shown> = emptyMap(),
)

/**
 * Letting one member of a household see one's own finances: per person, one way, and read-only.
 *
 * Belonging to the household gives nobody any of it. Each copy is sealed to the one phone chosen,
 * with a key the household does not have, and the service checks the grant again on every read. A
 * grant is only ever made from [grant]: one this phone does not remember giving is taken back.
 *
 * Over detekt's function limit: granting, revoking and reading share one lock and one file.
 */
@Suppress("TooManyFunctions")
@Singleton
class FamilySharing internal constructor(
    secrets: () -> SecretStore,
    private val transport: SharedSync,
    private val projection: FamilyProjection,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        transport: SharedSync,
        projection: FamilyProjection,
    ) : this({ SyncVault(context, "-family") }, transport, projection)

    private val vault by lazy(secrets)
    private val lock = Mutex()
    private val current = MutableStateFlow<Map<String, Views>>(emptyMap())

    internal fun observe(space: String): Flow<Views> =
        current
            .onStart { guarded { load(space) } }
            .map { it[space] ?: Views() }

    /** The owner's own, for adding up with everybody else's. It goes nowhere. */
    internal suspend fun own(name: String): FamilyReport = withContext(Dispatchers.IO) { projection.snapshot(name) }

    internal suspend fun grant(
        space: String,
        peer: Peer,
        self: String,
        name: String,
    ) = guarded {
        val report = projection.snapshot(name).encoded()
        put(space, self, peer, report, isNew = true)
        val views = load(space)
        save(space, views.copy(readers = views.readers + (peer.user to report.digest())))
    }

    internal suspend fun revoke(
        space: String,
        self: String,
        reader: String,
    ) = guarded {
        // Forgotten here first: if the answer is lost, the next refresh takes the grant back.
        val views = load(space)
        save(space, views.copy(readers = views.readers - reader))
        drop(space, self, reader)
    }

    /** Stops looking at what [writer] shares, and forgets it. */
    internal suspend fun stopSeeing(
        space: String,
        self: String,
        writer: String,
    ) = guarded {
        drop(space, writer, self)
        val views = load(space)
        save(space, views.copy(shown = views.shown - writer))
    }

    suspend fun forget(space: String) = guarded { save(space, Views()) }

    /** Sends what changed to who may see it, and takes in, or drops, what others show. */
    internal suspend fun refresh(
        space: String,
        self: String,
        name: String,
        peers: List<Peer>,
    ) = guarded {
        val local = load(space)
        val answer =
            try {
                transport
                    .call(
                        "views",
                        buildJsonObject {
                            put("room", space)
                            put("known", JsonObject(local.shown.mapValues { JsonPrimitive(it.value.version) }))
                        },
                    ).jsonObject
            } catch (refused: SyncRefused) {
                // Out of the household is out of everything it showed.
                if (refused.denied) save(space, Views())
                throw refused
            }
        val allowed = answer.getValue("readers").jsonArray.mapTo(mutableSetOf()) { it.text() }
        val shown = received(space, answer.getValue("writers").jsonObject, local)
        save(space, Views(local.readers.filterKeys { it in allowed }, shown))
        // Persist revoked views before any further network call can fail.
        (allowed - local.readers.keys).forEach { drop(space, self, it) }
        publish(space, self, name, peers)
    }

    private suspend fun received(
        space: String,
        writers: JsonObject,
        local: Views,
    ): Map<String, Shown> =
        buildMap {
            writers.forEach { (writer, row) ->
                val sealed = row.jsonObject["payload"]?.jsonPrimitive?.contentOrNull
                val report = sealed?.let { read(space, writer, it) }
                when {
                    report != null -> put(writer, Shown(row.jsonObject.getValue("version").text(), report))
                    sealed == null -> local.shown[writer]?.let { put(writer, it) }
                }
            }
        }

    /** Null for a copy this phone cannot read, which must not hide the others. */
    private suspend fun read(
        space: String,
        writer: String,
        sealed: String,
    ): FamilyReport? =
        runCatching {
            val plain = GZIPInputStream(transport.openMine(purpose(space, writer), sealed).inputStream()).readBytes()
            Json.decodeFromString<FamilyReport>(plain.decodeToString())
        }.getOrNull()

    private suspend fun publish(
        space: String,
        self: String,
        name: String,
        peers: List<Peer>,
    ) {
        val views = load(space)
        val readers = peers.filter { it.user in views.readers }
        if (readers.isEmpty()) return
        val report = projection.snapshot(name).encoded()
        val digest = report.digest()
        readers.filter { views.readers[it.user] != digest }.forEach { peer ->
            if (put(space, self, peer, report, isNew = false)) {
                val latest = load(space)
                save(space, latest.copy(readers = latest.readers + (peer.user to digest)))
            }
        }
    }

    private suspend fun put(
        space: String,
        self: String,
        peer: Peer,
        report: ByteArray,
        isNew: Boolean,
    ): Boolean =
        transport
            .call(
                "view_put",
                buildJsonObject {
                    put("room", space)
                    put("target", peer.user)
                    put("sealed", sealFor(peer.key, purpose(space, self), report.zipped()))
                    put("is_new", isNew)
                },
            ).jsonPrimitive.boolean

    private suspend fun drop(
        space: String,
        from: String,
        to: String,
    ) {
        transport.call(
            "view_drop",
            buildJsonObject {
                put("room", space)
                put("from_member", from)
                put("to_member", to)
            },
        )
    }

    private suspend fun <T> guarded(action: suspend () -> T): T =
        withContext(Dispatchers.IO) { lock.withLock { action() } }

    private fun load(space: String): Views =
        current.value[space] ?: (vault[space]?.let { Json.decodeFromString<Views>(it) } ?: Views()).also { views ->
            current.update { it + (space to views) }
        }

    private fun save(
        space: String,
        views: Views,
    ) {
        if (current.value[space] == views) return
        vault[space] = if (views == Views()) null else Json.encodeToString(views)
        current.update { it + (space to views) }
    }
}

private fun purpose(
    space: String,
    writer: String,
) = "view/$space/$writer"

private fun FamilyReport.encoded() = Json.encodeToString(this).toByteArray()

private fun ByteArray.digest() =
    MessageDigest.getInstance("SHA-256").digest(this).joinToString("") { "%02x".format(it) }

private fun ByteArray.zipped(): ByteArray =
    ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(this) } }.toByteArray()
