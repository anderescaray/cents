package io.github.anderescaray.cents.shared

/** Where a notification, a link or another screen wants Shared to open. Read once, then cleared. */
internal data class SharedRequest(
    val space: String? = null,
    val code: String? = null,
)
