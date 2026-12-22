package io.github.anderescaray.cents.sharedsync

import io.github.anderescaray.cents.BuildConfig
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit

private const val REFRESH_MARGIN_SECONDS = 60L
private const val TIMEOUT_SECONDS = 30L
private const val UNAUTHORIZED = 401
private const val SESSION = "session"

/** The service answered, and the answer was no. Never carries what was sent. */
class SyncRefused(
    val status: Int,
) : IOException("Sync HTTP $status") {
    /** Not a member any more, or never one. */
    val denied get() = status == DENIED

    /** Someone else changed the space first: read it again and retry. */
    val conflict get() = status == CONFLICT

    val limited get() = status == LIMITED

    private companion object {
        const val DENIED = 403
        const val CONFLICT = 409
        const val LIMITED = 429
    }
}

internal data class SyncServer(
    val url: String,
    val key: String,
) {
    companion object {
        /** Null in a build with no project, where every space stays on the phone. */
        val built: SyncServer? =
            if (BuildConfig.SYNC_PROJECT.isBlank() || BuildConfig.SYNC_PUBLISHABLE.isBlank()) {
                null
            } else {
                SyncServer("https://${BuildConfig.SYNC_PROJECT}.supabase.co", BuildConfig.SYNC_PUBLISHABLE)
            }
    }
}

internal class SupabaseApi(
    private val vault: SecretStore,
    private val server: SyncServer,
) {
    private val client =
        OkHttpClient
            .Builder()
            .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()

    /** Who this phone is to the service: a random id, tied to nothing. */
    fun userId(): String {
        token(renew = false)
        val session = Json.parseToJsonElement(checkNotNull(vault[SESSION])).jsonObject
        return session.getValue("user").jsonObject.text("id")
    }

    fun rpc(
        name: String,
        body: JsonObject,
    ): JsonElement {
        val path = "rest/v1/rpc/cents_$name"
        return try {
            post(path, body, token(renew = false))
        } catch (refused: SyncRefused) {
            // The phone's clock can be wrong about when a token ends. The service's word wins, once.
            if (refused.status != UNAUTHORIZED) throw refused
            post(path, body, token(renew = true))
        }
    }

    /**
     * The anonymous session, created the first time it is needed. One that cannot be renewed is an
     * error and never a new identity, which would silently drop every membership of the old one.
     */
    private fun token(renew: Boolean): String {
        val previous = vault[SESSION]?.let { Json.parseToJsonElement(it).jsonObject }
        val expiresAt = previous?.get("expires_at")?.jsonPrimitive?.long ?: 0L
        val usable = !renew && expiresAt > Instant.now().epochSecond + REFRESH_MARGIN_SECONDS
        if (previous != null && usable) return previous.getValue("access_token").jsonPrimitive.content
        val result =
            if (previous == null) {
                post("auth/v1/signup", buildJsonObject { put("data", buildJsonObject {}) })
            } else {
                post(
                    "auth/v1/token?grant_type=refresh_token",
                    buildJsonObject { put("refresh_token", previous.getValue("refresh_token")) },
                )
            }.jsonObject
        check(!result["refresh_token"]?.jsonPrimitive?.contentOrNull.isNullOrBlank())
        vault[SESSION] = result.toString()
        return result.getValue("access_token").jsonPrimitive.content
    }

    private fun post(
        path: String,
        body: JsonObject,
        token: String? = null,
    ): JsonElement {
        val request =
            Request
                .Builder()
                .url("${server.url}/$path")
                .header("apikey", server.key)
                .header("Content-Type", "application/json")
                .apply { if (token != null) header("Authorization", "Bearer $token") }
                .post(body.toString().toRequestBody())
                .build()
        return client.newCall(request).execute().use {
            if (!it.isSuccessful) throw SyncRefused(it.code)
            try {
                Json.parseToJsonElement(it.body.string())
            } catch (malformed: SerializationException) {
                throw IOException("Sync answer unreadable", malformed)
            }
        }
    }
}
