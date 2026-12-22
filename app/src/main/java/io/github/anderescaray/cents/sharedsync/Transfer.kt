package io.github.anderescaray.cents.sharedsync

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

@Serializable
internal data class Transfer(
    val selfId: String,
    val keys: Map<String, String>,
)

internal suspend fun SharedSync.backup(
    selfId: String,
    spaces: Set<String>,
): String =
    runLocked {
        require(spaces.isNotEmpty())
        val payload = Transfer(selfId, spaces.associateWith { checkNotNull(vault["key/$it"]) })
        val code = newSecret()
        val cipher = SharedCipher("", code)
        api.rpc(
            "backup",
            buildJsonObject {
                put("proof", cipher.proof())
                put("rooms", JsonArray(spaces.map { JsonPrimitive(it) }))
                put("wrapped", cipher.backup(Json.encodeToString(payload)))
            },
        )
        code
    }

internal suspend fun SharedSync.restore(code: String): Transfer =
    runLocked {
        val cipher = SharedCipher("", code.trim())
        val result = api.rpc("restore", buildJsonObject { put("proof", cipher.proof()) }).jsonObject
        val bundle = Json.decodeFromString<Transfer>(cipher.restore(result.getValue("wrapped").jsonPrimitive.content))
        val spaces =
            result
                .getValue("rooms")
                .jsonArray
                .map { it.jsonPrimitive.content }
                .toSet()
        val active = bundle.keys.filterKeys { it in spaces }
        require(active.isNotEmpty() && active.keys == spaces)
        active.forEach { (id, key) ->
            secret(key)
            vault["key/$id"] = key
        }
        bundle.copy(keys = active)
    }
