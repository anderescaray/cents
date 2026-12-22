package io.github.anderescaray.cents.sharedsync

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put

private const val PURPOSE = "recovery"
private const val CODE = "recovery"
private const val SAVED = "recovery.saved"

/** What a new phone needs to be the old one: who it was, its key, and its spaces' keys. */
@Serializable
private data class Snapshot(
    val person: String,
    val device: String,
    val rings: Map<String, List<String>>,
)

internal data class Recovered(
    val person: String,
    val spaces: Set<String>,
)

/** The code already in force, so it can be shown again, or null. */
suspend fun SharedSync.recoveryCode(): String? = withVault { vault, _ -> vault[CODE] }

/** Makes a recovery code for every shared space, replacing the previous one. */
suspend fun SharedSync.createRecoveryCode(person: String): String =
    withVault { vault, api ->
        val code = newSecret()
        save(vault, api, person, code)
        vault[CODE] = code
        code
    }

/** Keeps the snapshot behind the code current as spaces and keys come and go. */
internal suspend fun SharedSync.refreshRecovery(person: String) =
    withVault { vault, api ->
        val code = vault[CODE]
        if (code != null && vault[SAVED] != vault.snapshot(person).state()) save(vault, api, person, code)
    }

suspend fun SharedSync.withdrawRecoveryCode() =
    withVault { vault, api ->
        withdraw(api)
        vault[CODE] = null
        vault[SAVED] = null
    }

private fun SecretStore.snapshot(person: String): Snapshot {
    val rings = names.filter { it.startsWith(RING) }.sorted()
    return Snapshot(
        person,
        device().export(),
        rings.associate { it.removePrefix(RING) to Json.decodeFromString(checkNotNull(this[it])) },
    )
}

private fun Snapshot.state() = derive(device.toByteArray(), Json.encodeToString(this)).encoded()

private fun withdraw(api: SupabaseApi) {
    api.rpc(
        "backup",
        buildJsonObject {
            put("proof", JsonNull)
            put("rooms", JsonArray(emptyList()))
            put("wrapped", JsonNull)
        },
    )
}

private fun save(
    vault: SecretStore,
    api: SupabaseApi,
    person: String,
    code: String,
) {
    val snapshot = vault.snapshot(person)
    if (snapshot.rings.isEmpty()) {
        withdraw(api)
    } else {
        val cipher = CodeCipher(code)
        api.rpc(
            "backup",
            buildJsonObject {
                put("proof", cipher.proof)
                put("rooms", JsonArray(snapshot.rings.keys.map(::JsonPrimitive)))
                put("wrapped", cipher.seal(PURPOSE, Json.encodeToString(snapshot)))
            },
        )
    }
    vault[SAVED] = snapshot.state()
}

/**
 * Takes over the lost phone's spaces. Only for a phone that shares nothing yet, because it becomes
 * the person the lost phone was. Repeating it after a lost answer is safe.
 */
internal suspend fun SharedSync.recover(code: String): Recovered =
    withVault { vault, api ->
        val cipher = codeCipher(code)
        val answer = api.rpc("restore", buildJsonObject { put("proof", cipher.proof) }) as? JsonObject
        val snapshot =
            Json.decodeFromString<Snapshot>(cipher.open(PURPOSE, answer?.text("wrapped") ?: throw InvalidCode()))
        val spaces = answer.getValue("rooms").jsonArray.mapTo(mutableSetOf()) { it.text() }
        val rings = snapshot.rings.filterKeys { it in spaces }
        require(rings.keys == spaces)
        rings.values.flatten().forEach(::secret)
        vault.succeed(snapshot.device)
        rings.forEach { (space, ring) -> vault[RING + space] = Json.encodeToString(ring) }
        // The code is spent. The owner is asked to make another one.
        vault[CODE] = null
        vault[SAVED] = null
        Recovered(snapshot.person, spaces)
    }
