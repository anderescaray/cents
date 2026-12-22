package io.github.anderescaray.cents.sharedsync

/** What the phone's keystore holds, for a test that has none. */
internal class MemorySecrets : SecretStore {
    private val values = mutableMapOf<String, String>()
    override val names: Set<String> get() = values.keys.toSet()

    override fun get(name: String): String? = values[name]

    override fun set(
        name: String,
        value: String?,
    ) {
        if (value == null) values.remove(name) else values[name] = value
    }
}
