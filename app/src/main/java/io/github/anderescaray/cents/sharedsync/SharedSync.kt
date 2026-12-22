package io.github.anderescaray.cents.sharedsync

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** How a change is written: over what is there, only if nothing is, or by administrators alone. */
enum class WriteMode(
    internal val wire: String,
) {
    SET("set"),
    NEW("new"),
    GUARD("guard"),
}

@Serializable
data class Change(
    val value: String,
    val mode: WriteMode = WriteMode.SET,
)

/** Changes on their way, named once so that sending them again never writes them twice. */
@Serializable
data class Batch(
    val id: String,
    val changes: Map<String, Change>,
)

/** One connected phone, as the service and its own sealed card agree on it. */
@Serializable
data class Peer(
    val user: String,
    val person: String,
    val admin: Boolean,
    val key: String,
)

data class Received(
    val id: String,
    val value: String,
    val guarded: Boolean,
)

data class Exchange(
    /** False when the batch was sealed with an old key and has to be sent again. */
    val accepted: Boolean,
    val cursor: Long,
    val more: Boolean,
    val records: List<Received>,
    val peers: List<Peer>,
    val self: String,
    val admin: Boolean,
)

@Serializable
private data class Card(
    val person: String,
    val key: String,
)

/** The code was wrong, used or expired. */
class InvalidCode : IOException("Code not valid")

/**
 * Everything the app says to the service about shared spaces, and the keys it takes. Records and
 * keys are sealed before they leave and opened after they arrive; nothing above this class sees a
 * key, and nothing below it sees a record.
 *
 * Over detekt's function limit: one function per thing the service can be asked.
 */
@Suppress("TooManyFunctions")
@Singleton
class SharedSync internal constructor(
    secrets: () -> SecretStore,
    private val server: SyncServer?,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this({ SyncVault(context) }, SyncServer.built)

    private val vault by lazy(secrets)
    private val api by lazy { SupabaseApi(vault, checkNotNull(server)) }
    private val mutex = Mutex()

    /** False in a build with no project. Spaces then stay on this phone, and everything else works. */
    val configured: Boolean = server != null

    /** Whether this phone still holds [space]'s keys: false after the app's data was restored. */
    suspend fun holds(space: String): Boolean = configured && locked { vault[ringName(space)] != null }

    /** Creates [space] on the service, for its first invitation. Safe to repeat. */
    suspend fun open(space: String) =
        locked {
            require(UUID.fromString(space).toString() == space)
            if (vault[ringName(space)] == null) storeRing(space, listOf(newSecret()))
            api.rpc("open", buildJsonObject { put("room", space) })
        }

    suspend fun invite(space: String): String =
        locked {
            val ring = ring(space)
            val code = newSecret()
            val cipher = CodeCipher(code)
            api.rpc(
                "invite",
                buildJsonObject {
                    put("room", space)
                    put("known_epoch", ring.size)
                    put("proof", cipher.proof)
                    put("wrapped", cipher.seal("invite/$space", Json.encodeToString(ring)))
                },
            )
            code
        }

    suspend fun revokeInvite(space: String) {
        locked {
            api.rpc(
                "invite",
                buildJsonObject {
                    put("room", space)
                    put("known_epoch", 0)
                    put("proof", JsonNull)
                    put("wrapped", JsonNull)
                },
            )
        }
    }

    /** Takes an invitation up. Repeating it with the same code after a lost answer is safe. */
    suspend fun join(code: String): String =
        locked {
            val cipher = codeCipher(code)
            val answer = api.rpc("join", buildJsonObject { put("proof", cipher.proof) }) as? JsonObject
            val space = answer?.text("room") ?: throw InvalidCode()
            require(UUID.fromString(space).toString() == space)
            // A new membership has no card, even when this phone still remembers sending one.
            vault[cardName(space)] = null
            storeRing(space, Json.decodeFromString(cipher.open("invite/$space", answer.getValue("wrapped").text())))
            space
        }

    /** Sends [batch], and brings back what changed after [cursor]. [person] is who this phone is. */
    suspend fun exchange(
        space: String,
        person: String,
        cursor: Long,
        batch: Batch?,
    ): Exchange =
        locked {
            val cipher = SharedCipher(space, ring(space))
            // Written down as sent only once it has arrived.
            val identity = "${api.userId()}/$person/${vault.device().public}"
            val card = if (vault[cardName(space)] == identity) null else cardFor(person, cipher)
            val answer =
                api
                    .rpc(
                        "exchange",
                        buildJsonObject {
                            put("room", space)
                            put("since", cursor)
                            put("known_epoch", ring(space).size)
                            put("batch_id", batch?.id)
                            put("changes", batch.sealed(cipher))
                            put("my_card", card)
                        },
                    ).jsonObject
            if (card != null) vault[cardName(space)] = identity
            answer.textOrNull("envelope")?.let { storeRing(space, openRing(space, it)) }
            read(space, answer)
        }

    private fun Batch?.sealed(cipher: SharedCipher) =
        JsonObject(
            this?.changes.orEmpty().entries.associate { (id, change) ->
                val (tag, sealed) = cipher.encrypt(id, change.value)
                tag to JsonArray(listOf(JsonPrimitive(change.mode.wire), JsonPrimitive(sealed)))
            },
        )

    private fun read(
        space: String,
        answer: JsonObject,
    ): Exchange {
        val cipher = SharedCipher(space, ring(space))
        val self = answer.text("self")
        val members = answer.getValue("members").jsonArray.map { it.jsonObject }
        val records =
            answer.getValue("records").jsonArray.map { it.jsonArray }.mapNotNull { (tag, sealed, guarded) ->
                // One damaged row must not keep every later one from arriving.
                runCatching { cipher.decrypt(tag.text(), sealed.text()) }
                    .getOrNull()
                    ?.let { (id, value) -> Received(id, value, guarded.jsonPrimitive.boolean) }
            }
        return Exchange(
            accepted = answer.getValue("accepted").jsonPrimitive.boolean,
            cursor = answer.getValue("seq").jsonPrimitive.long,
            more = answer.getValue("more").jsonPrimitive.boolean,
            records = records,
            peers = members.mapNotNull { it.peer(cipher) },
            self = self,
            admin = members.any { it.text("id") == self && it.isAdmin },
        ).also {
            if (answer.getValue("stale").jsonPrimitive.boolean) {
                val rotated = it.admin && rotate(space, it.peers, members)
                // Keep the durable batch for the next refresh instead of spinning on a stale key.
                if (!it.accepted && !rotated) throw IOException("Waiting for key rotation")
            }
        }
    }

    /** Null while a phone that has just joined has not said who it is. */
    private fun JsonObject.peer(cipher: SharedCipher): Peer? {
        val user = text("id")
        val sealed = textOrNull("card") ?: return null
        val card =
            runCatching { Json.decodeFromString<Card>(cipher.open("card/$user", sealed).decodeToString()) }.getOrNull()
        return card?.let { Peer(user, it.person, isAdmin, it.key) }
    }

    /**
     * Replaces a key that somebody who has gone still knows. Best effort: if the members changed
     * meanwhile the service refuses, and the next exchange tries again.
     */
    private fun rotate(
        space: String,
        peers: List<Peer>,
        members: List<JsonObject>,
    ): Boolean {
        // The server can retire unfinished joins after a day. Never omit an unreadable card.
        if (peers.size != members.count { it.textOrNull("card") != null }) return false
        val next = ring(space) + newSecret()
        val text = Json.encodeToString(next).toByteArray()
        val sent =
            try {
                api.rpc(
                    "rotate",
                    buildJsonObject {
                        put("room", space)
                        put("known_epoch", next.size - 1)
                        put(
                            "envelopes",
                            JsonObject(
                                peers.associate {
                                    it.user to
                                        JsonPrimitive(sealFor(it.key, "ring/$space", text))
                                },
                            ),
                        )
                    },
                )
                true
            } catch (_: IOException) {
                // If only the answer was lost, the envelope brings the new key back.
                false
            }
        if (sent) storeRing(space, next)
        return sent
    }

    suspend fun setAdmin(
        space: String,
        user: String,
        admin: Boolean,
    ) = change(space, user, if (admin) "admin" else "member")

    /** The member's phone is refused from now on, and the next exchange replaces the key. */
    suspend fun removeMember(
        space: String,
        user: String,
    ) = change(space, user, "remove")

    private suspend fun change(
        space: String,
        user: String,
        change: String,
    ) {
        call(
            "member",
            buildJsonObject {
                put("room", space)
                put("target", user)
                put("change", change)
            },
        )
    }

    /** Leaves [space], or with [destroy] deletes it for everyone. */
    suspend fun depart(
        space: String,
        destroy: Boolean,
    ) {
        locked {
            api.rpc(
                "depart",
                buildJsonObject {
                    put("room", space)
                    put("destroy", destroy)
                },
            )
            vault[ringName(space)] = null
            vault[cardName(space)] = null
        }
    }

    /** Drops the keys of a space this phone no longer belongs to. */
    suspend fun forget(space: String) =
        locked {
            vault[ringName(space)] = null
            vault[cardName(space)] = null
        }

    internal suspend fun call(
        name: String,
        body: JsonObject,
    ): JsonElement = locked { api.rpc(name, body) }

    /** Opens what [sealFor] sealed for this phone. */
    internal suspend fun openMine(
        purpose: String,
        sealed: String,
    ): ByteArray = locked { vault.openMine(purpose, sealed) }

    internal suspend fun <T> withVault(action: (SecretStore, SupabaseApi) -> T): T = locked { action(vault, api) }

    private suspend fun <T> locked(block: () -> T): T =
        withContext(Dispatchers.IO) {
            check(configured)
            mutex.withLock { block() }
        }

    private fun ring(space: String): List<String> = Json.decodeFromString(checkNotNull(vault[ringName(space)]))

    private fun openRing(
        space: String,
        envelope: String,
    ): List<String> = Json.decodeFromString(vault.openMine("ring/$space", envelope).decodeToString())

    /** Keys are only ever added: a shorter or different ring would strand what is already sealed. */
    private fun storeRing(
        space: String,
        ring: List<String>,
    ) {
        ring.forEach(::secret)
        val known = vault[ringName(space)]?.let { Json.decodeFromString<List<String>>(it) }.orEmpty()
        require(ring.isNotEmpty() && ring.take(known.size) == known.take(ring.size))
        if (ring.size > known.size) vault[ringName(space)] = Json.encodeToString(ring)
    }

    /** This phone's public key and participant, which only someone holding the space's key can read. */
    private fun cardFor(
        person: String,
        cipher: SharedCipher,
    ): String {
        val card = Json.encodeToString(Card(person, vault.device().public))
        return cipher.seal("card/${api.userId()}", card.toByteArray())
    }
}

internal const val RING = "ring/"

private fun ringName(space: String) = RING + space

private fun cardName(space: String) = "card/$space"

internal fun codeCipher(code: String): CodeCipher =
    try {
        CodeCipher(code.trim().substringAfterLast('#').trim())
    } catch (_: IllegalArgumentException) {
        throw InvalidCode()
    }

internal fun JsonObject.text(name: String): String = getValue(name).text()

internal fun JsonObject.textOrNull(name: String): String? = this[name]?.jsonPrimitive?.contentOrNull

internal fun JsonElement.text(): String = jsonPrimitive.content

private val JsonObject.isAdmin get() = getValue("admin").jsonPrimitive.boolean
