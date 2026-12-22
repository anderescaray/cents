package io.github.anderescaray.cents.sharedsync

import io.github.anderescaray.cents.BuildConfig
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

internal class SupabaseApi(
    private val vault: SyncVault,
) {
    private val client =
        OkHttpClient
            .Builder()
            .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()

    fun userId(): String =
        session()
            .getValue("user")
            .jsonObject
            .getValue("id")
            .jsonPrimitive.content

    fun rpc(
        name: String,
        body: JsonObject,
    ): JsonElement {
        val token = session().getValue("access_token").jsonPrimitive.content
        return post("rest/v1/rpc/cents_$name", body, token)
    }

    private fun session(): JsonObject {
        val previous = vault["session"]?.let { Json.parseToJsonElement(it).jsonObject }
        val expiresAt = previous?.get("expires_at")?.jsonPrimitive?.long ?: 0L
        if (previous != null && expiresAt > Instant.now().epochSecond + REFRESH_MARGIN_SECONDS) return previous
        val result =
            if (previous == null) {
                post("auth/v1/signup", buildJsonObject { put("data", buildJsonObject {}) })
            } else {
                post(
                    "auth/v1/token?grant_type=refresh_token",
                    buildJsonObject { put("refresh_token", previous.getValue("refresh_token")) },
                )
            }.jsonObject
        check(!result["access_token"]?.jsonPrimitive?.contentOrNull.isNullOrBlank())
        check(!result["refresh_token"]?.jsonPrimitive?.contentOrNull.isNullOrBlank())
        vault["session"] = result.toString()
        return result
    }

    private fun post(
        path: String,
        body: JsonObject,
        token: String? = null,
    ): JsonElement {
        val request =
            Request
                .Builder()
                .url("https://${BuildConfig.SYNC_PROJECT}.supabase.co/$path")
                .header("apikey", BuildConfig.SYNC_PUBLISHABLE)
                .header("Content-Type", "application/json")
                .apply { if (token != null) header("Authorization", "Bearer $token") }
                .post(body.toString().toRequestBody())
                .build()
        return client.newCall(request).execute().use {
            if (!it.isSuccessful) throw IOException("Sync HTTP ${it.code}")
            Json.parseToJsonElement(it.body.string())
        }
    }
}
