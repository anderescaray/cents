package io.github.anderescaray.cents.sharedsync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import io.github.anderescaray.cents.BuildConfig
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** Small secrets by name. Access is serialized by whoever owns one. */
internal interface SecretStore {
    val names: Set<String>

    operator fun get(name: String): String?

    operator fun set(
        name: String,
        value: String?,
    )
}

/**
 * Secrets in one file under a key the phone's keystore holds, outside every backup. Each project
 * has its own, so changing the project never sends one's tokens to another.
 */
internal class SyncVault(
    context: Context,
    suffix: String = "",
) : SecretStore {
    private val alias = "cents-sync-${BuildConfig.SYNC_PROJECT}$suffix"
    private val file = AtomicFile(context.noBackupFilesDir.resolve(alias))
    private val key by lazy {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec
                    .Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }
    }

    private val values by lazy {
        if (file.baseFile.exists()) {
            val plain = openEnvelope(key, alias, file.readFully().decodeToString())
            Json.decodeFromString<Map<String, String>>(plain.decodeToString()).toMutableMap()
        } else {
            mutableMapOf<String, String>()
        }
    }

    override val names: Set<String> get() = values.keys.toSet()

    override operator fun get(name: String): String? = values[name]

    override operator fun set(
        name: String,
        value: String?,
    ) {
        val next = values.toMutableMap()
        if (value == null) next.remove(name) else next[name] = value
        val data = seal(key, alias, Json.encodeToString(next).toByteArray()).toByteArray()
        val out = file.startWrite()
        try {
            out.write(data)
            file.finishWrite(out)
        } catch (error: IOException) {
            file.failWrite(out)
            throw error
        }
        values.clear()
        values.putAll(next)
    }
}
