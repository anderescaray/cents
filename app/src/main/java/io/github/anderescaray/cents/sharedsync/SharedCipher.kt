package io.github.anderescaray.cents.sharedsync

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private const val KEY_BYTES = 32
private const val NONCE_BYTES = 12
private const val AUTH_BITS = 128
private const val MAX_RECORD_BYTES = 131072
private const val MAX_ID_LENGTH = 256
private const val MAX_ID_BYTES = 1024
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val HMAC = "HmacSHA256"
private val random = SecureRandom()

internal fun ByteArray.encoded(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(this)

internal fun String.decoded(): ByteArray = Base64.getUrlDecoder().decode(this)

internal fun newSecret(): String = ByteArray(KEY_BYTES).also(random::nextBytes).encoded()

internal fun secret(text: String): ByteArray =
    text.decoded().also { require(it.size == KEY_BYTES && it.encoded() == text) }

internal fun seal(
    key: SecretKey,
    purpose: String,
    data: ByteArray,
): String =
    Cipher.getInstance(TRANSFORMATION).run {
        init(Cipher.ENCRYPT_MODE, key)
        check(iv.size == NONCE_BYTES)
        updateAAD(purpose.toByteArray())
        (iv + doFinal(data)).encoded()
    }

internal fun openEnvelope(
    key: SecretKey,
    purpose: String,
    sealed: String,
): ByteArray =
    Cipher.getInstance(TRANSFORMATION).run {
        val bytes = sealed.decoded()
        require(bytes.size > NONCE_BYTES)
        init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(AUTH_BITS, bytes, 0, NONCE_BYTES))
        updateAAD(purpose.toByteArray())
        doFinal(bytes, NONCE_BYTES, bytes.size - NONCE_BYTES)
    }

// Independent purpose-specific keys. The service sees opaque row tags and no invite secret.
internal class SharedCipher(
    private val room: String,
    token: String,
) {
    private val material = SecretKeySpec(secret(token), HMAC)
    private val aes = SecretKeySpec(derive("v1/aes"), "AES")

    private fun derive(label: String): ByteArray =
        Mac.getInstance(HMAC).run {
            init(material)
            doFinal(label.toByteArray())
        }

    fun proof(): String = derive("v1/redeem").encoded()

    fun backup(snapshot: String): String = seal(aes, "recovery/v1", snapshot.toByteArray())

    fun restore(envelope: String): String = openEnvelope(aes, "recovery/v1", envelope).decodeToString()

    fun wrap(spaceKey: String): String = seal(aes, "invite/$room", secret(spaceKey))

    fun unwrap(envelope: String): String = openEnvelope(aes, "invite/$room", envelope).encoded()

    fun encrypt(
        id: String,
        value: String,
    ): Pair<String, String> {
        require(id.isNotEmpty() && id.length <= MAX_ID_LENGTH && '\u0000' !in id)
        require(value.toByteArray().size <= MAX_RECORD_BYTES)
        val tag = derive("v1/tag/$id").encoded()
        return tag to seal(aes, "row/$room/$tag", "$id\u0000$value".toByteArray())
    }

    fun decrypt(
        tag: String,
        sealed: String,
    ): Pair<String, String> {
        val bytes = openEnvelope(aes, "row/$room/$tag", sealed)
        val split = bytes.indexOf(0)
        require(split in 1..MAX_ID_BYTES && bytes.size - split - 1 <= MAX_RECORD_BYTES)
        val id = bytes.decodeToString(0, split)
        require(id.length <= MAX_ID_LENGTH && derive("v1/tag/$id").encoded() == tag)
        return id to bytes.decodeToString(split + 1)
    }
}
