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
private const val MAX_ID_LENGTH = 256
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val HMAC = "HmacSHA256"
private val random = SecureRandom()

/** What one record may weigh, so that it fits in the 16 KiB the service takes once sealed. */
internal const val MAX_RECORD_BYTES = 11_000

internal fun ByteArray.encoded(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(this)

internal fun String.decoded(): ByteArray = Base64.getUrlDecoder().decode(this)

internal fun newSecret(): String = ByteArray(KEY_BYTES).also(random::nextBytes).encoded()

internal fun secret(text: String): ByteArray =
    text.decoded().also { require(it.size == KEY_BYTES && it.encoded() == text) }

internal fun derive(
    material: ByteArray,
    label: String,
): ByteArray =
    Mac.getInstance(HMAC).run {
        init(SecretKeySpec(material, HMAC))
        doFinal(label.toByteArray())
    }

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

/** A code passed between people: what redeems it on the service, and what it unlocks here. */
internal class CodeCipher(
    code: String,
) {
    private val material = secret(code)
    private val aes = SecretKeySpec(derive(material, "v1/aes"), "AES")

    /** Derived one way, so the service can recognise the code without learning it. */
    val proof: String = derive(material, "v1/redeem").encoded()

    fun seal(
        purpose: String,
        text: String,
    ): String = seal(aes, purpose, text.toByteArray())

    fun open(
        purpose: String,
        sealed: String,
    ): String = openEnvelope(aes, purpose, sealed).decodeToString()
}

/**
 * A space's records, sealed. [ring] holds every key the space has had, oldest first: the last one
 * seals, and the older ones still open what they sealed. A record's tag comes from the first key
 * for good, so replacing the key never leaves two rows for one record.
 */
internal class SharedCipher(
    private val room: String,
    private val ring: List<String>,
) {
    private val tags = derive(secret(ring.first()), "v1/tags")
    private val keys = ring.map { SecretKeySpec(derive(secret(it), "v1/aes"), "AES") }

    fun tag(id: String): String = derive(tags, id).encoded()

    fun encrypt(
        id: String,
        value: String,
    ): Pair<String, String> {
        require(id.isNotEmpty() && id.length <= MAX_ID_LENGTH && '\u0000' !in id)
        val bytes = "$id\u0000$value".toByteArray()
        require(bytes.size <= MAX_RECORD_BYTES)
        val tag = tag(id)
        return tag to seal("row/$tag", bytes)
    }

    fun decrypt(
        tag: String,
        sealed: String,
    ): Pair<String, String> {
        val text = open("row/$tag", sealed).decodeToString()
        val id = text.substringBefore('\u0000', "")
        require(id.isNotEmpty() && tag(id) == tag)
        return id to text.substring(id.length + 1)
    }

    /** Anything else of the space's, for one stated [purpose]. */
    fun seal(
        purpose: String,
        data: ByteArray,
    ): String = "${ring.size}:" + seal(keys.last(), "$room/${ring.size}/$purpose", data)

    fun open(
        purpose: String,
        sealed: String,
    ): ByteArray {
        val epoch = sealed.substringBefore(':').toInt()
        return openEnvelope(keys[epoch - 1], "$room/$epoch/$purpose", sealed.substringAfter(':'))
    }
}
