package io.github.anderescaray.cents.sharedsync

import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.KeyAgreement
import javax.crypto.spec.SecretKeySpec

private const val CURVE = "secp256r1"

private fun newPair(): KeyPair =
    KeyPairGenerator.getInstance("EC").run {
        initialize(ECGenParameterSpec(CURVE))
        generateKeyPair()
    }

/** What a sealed message is bound to: both public keys and what it is for. */
private fun sealingKey(
    mine: PrivateKey,
    theirs: PublicKey,
    context: String,
): SecretKeySpec {
    val agreed =
        KeyAgreement.getInstance("ECDH").run {
            init(mine)
            doPhase(theirs, true)
            generateSecret()
        }
    return SecretKeySpec(derive(agreed, "v1/device/$context"), "AES")
}

private fun publicKey(encoded: String): PublicKey =
    KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(encoded.decoded()))

/** Seals [data] so that only the phone holding [reader]'s private key can open it. */
internal fun sealFor(
    reader: String,
    purpose: String,
    data: ByteArray,
): String {
    val once = newPair()
    val sender = once.public.encoded.encoded()
    return sender + "." + seal(sealingKey(once.private, publicKey(reader), "$sender/$reader/$purpose"), purpose, data)
}

/** This phone's own key pair. It leaves the phone only inside a recovery snapshot, sealed. */
internal class DeviceKey private constructor(
    private val private: PrivateKey,
    val public: String,
) {
    fun open(
        purpose: String,
        sealed: String,
    ): ByteArray {
        val sender = sealed.substringBefore('.')
        val key = sealingKey(private, publicKey(sender), "$sender/$public/$purpose")
        return openEnvelope(key, purpose, sealed.substringAfter('.'))
    }

    fun export(): String = private.encoded.encoded() + "." + public

    companion object {
        fun create(): DeviceKey = newPair().let { DeviceKey(it.private, it.public.encoded.encoded()) }

        fun import(text: String): DeviceKey {
            val encoded = PKCS8EncodedKeySpec(text.substringBefore('.').decoded())
            return DeviceKey(KeyFactory.getInstance("EC").generatePrivate(encoded), text.substringAfter('.'))
        }
    }
}

private const val DEVICE = "device"
private const val PREVIOUS = "device.previous"

internal fun SecretStore.device(): DeviceKey =
    this[DEVICE]?.let(DeviceKey::import) ?: DeviceKey.create().also { this[DEVICE] = it.export() }

/** What was sealed just before this phone took a new key is still for it. */
internal fun SecretStore.openMine(
    purpose: String,
    sealed: String,
): ByteArray =
    try {
        device().open(purpose, sealed)
    } catch (error: GeneralSecurityException) {
        val previous = this[PREVIOUS] ?: throw error
        DeviceKey.import(previous).open(purpose, sealed)
    }

/** A recovered phone reads with the lost one's key, and is written to with a key of its own. */
internal fun SecretStore.succeed(lost: String) {
    this[PREVIOUS] = lost
    this[DEVICE] = DeviceKey.create().export()
}
