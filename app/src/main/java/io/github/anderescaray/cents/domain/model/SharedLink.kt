package io.github.anderescaray.cents.domain.model

/** What a personal movement is to a shared space. */
enum class LinkRole {
    /** The owner paid it for the group. What the others pay back comes off it. */
    EXPENSE,

    /** The owner paid it for the household, out of their own pocket. */
    ADVANCE,

    /** Money put into a joint account. */
    CONTRIBUTION,

    /** What the owner paid somebody back: their own spending, on the day they paid it. */
    PAID,

    /** What somebody paid the owner back. Never income. */
    RECEIVED,
}

/** What ties a personal movement to one record of a space. */
data class SharedLink(
    val spaceId: String,
    val recordId: String,
    val role: LinkRole,
    /** By the movement on the other side: the repayments of an expense, or the expenses a repayment pays for. */
    val refunds: Map<Long, Long> = emptyMap(),
    /** The category the movement had before it was linked. */
    val categoryId: Long? = null,
)
