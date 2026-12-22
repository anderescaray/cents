package io.github.anderescaray.cents.sharedsync

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.anderescaray.cents.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SharedSync
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        internal val vault by lazy { SyncVault(context) }
        internal val api by lazy { SupabaseApi(vault) }
        private val mutex = Mutex()
        val configured: Boolean = BuildConfig.SYNC_PROJECT.isNotBlank() && BuildConfig.SYNC_PUBLISHABLE.isNotBlank()

        suspend fun userId(): String = runLocked { api.userId() }

        suspend fun invite(spaceId: String): String =
            runLocked {
                require(UUID.fromString(spaceId).toString() == spaceId)
                val roomKey = vault["key/$spaceId"] ?: newSecret().also { vault["key/$spaceId"] = it }
                val code = newSecret()
                val ticket = SharedCipher(spaceId, code)
                api.rpc(
                    "invite",
                    buildJsonObject {
                        put("room", spaceId)
                        put("proof", ticket.proof())
                        put("wrapped", ticket.wrap(roomKey))
                    },
                )
                code
            }

        internal suspend fun call(
            name: String,
            body: JsonObject,
        ): JsonElement = runLocked { api.rpc(name, body) }

        suspend fun revokeInvite(spaceId: String) {
            call(
                "invite",
                buildJsonObject {
                    put("room", spaceId)
                    put("proof", JsonNull)
                    put("wrapped", JsonNull)
                },
            )
        }

        suspend fun join(code: String): String =
            runLocked {
                val token = code.trim().substringAfterLast('#')
                val result =
                    api
                        .rpc(
                            "join",
                            buildJsonObject { put("proof", SharedCipher("", token).proof()) },
                        ).jsonObject
                val room = result.getValue("room").jsonPrimitive.content
                require(UUID.fromString(room).toString() == room)
                val key = SharedCipher(room, token).unwrap(result.getValue("wrapped").jsonPrimitive.content)
                val previous = vault["key/$room"]
                check(previous == null || previous == key)
                vault["key/$room"] = key
                room
            }

        suspend fun exchange(
            spaceId: String,
            pending: Map<String, String>,
        ): Map<String, String> =
            runLocked {
                val cipher = SharedCipher(spaceId, checkNotNull(vault["key/$spaceId"]))
                val updates = pending.entries.associate { cipher.encrypt(it.key, it.value) }
                val snapshot = api.exchangeRows(spaceId, JsonObject(updates.mapValues { JsonPrimitive(it.value) }))
                snapshot.getValue("records").jsonObject.entries.associate {
                    cipher.decrypt(it.key, it.value.jsonPrimitive.content)
                }
            }

        suspend fun owner(spaceId: String): String =
            runLocked {
                api
                    .exchangeRows(spaceId, buildJsonObject {})
                    .getValue("owner")
                    .jsonPrimitive.content
            }

        suspend fun leave(spaceId: String) = depart(spaceId, false)

        suspend fun delete(spaceId: String) = depart(spaceId, true)

        private suspend fun depart(
            spaceId: String,
            destroy: Boolean,
        ) = runLocked {
            api.rpc(
                "depart",
                buildJsonObject {
                    put("room", spaceId)
                    put("destroy", destroy)
                },
            )
            vault["key/$spaceId"] = null
        }

        internal suspend fun <T> runLocked(block: () -> T): T =
            withContext(Dispatchers.IO) {
                check(configured)
                mutex.withLock { block() }
            }
    }

private fun SupabaseApi.exchangeRows(
    spaceId: String,
    updates: JsonObject,
): JsonObject =
    rpc(
        "exchange",
        buildJsonObject {
            put("room", spaceId)
            put("changes", updates)
        },
    ).jsonObject
