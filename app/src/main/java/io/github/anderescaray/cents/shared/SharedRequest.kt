package io.github.anderescaray.cents.shared

import java.time.LocalDate

/** Where a notification, a link or another screen wants Shared to open. Read once, then cleared. */
internal data class SharedRequest(
    val space: String? = null,
    val code: String? = null,
    /** The capsule's add button was tapped while Shared was on screen. */
    val add: Boolean = false,
)

/** What the owner's own form had when a joint account was chosen in it. */
internal data class JointStart(
    val account: String,
    val raw: String,
    val date: LocalDate,
    val name: String,
)
