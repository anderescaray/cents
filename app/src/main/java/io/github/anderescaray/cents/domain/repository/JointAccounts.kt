package io.github.anderescaray.cents.domain.repository

import io.github.anderescaray.cents.domain.model.JointTarget
import io.github.anderescaray.cents.domain.model.TransactionKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.time.Instant

/** A joint account capture can write to, by the name it is told apart with. */
data class JointOption(
    val target: JointTarget,
    val name: String,
)

/** What a bank announced about a joint account. All of it in euros. */
data class JointPayment(
    val target: JointTarget,
    val kind: TransactionKind,
    val cents: Long,
    val at: Instant,
    /** The notification, for this phone alone: nobody else in the space is sent it. */
    val text: String,
)

/** The joint accounts of the owner's shared spaces, as far as capture has to know them. */
interface JointAccounts {
    fun observe(): Flow<List<JointOption>>

    /** Writes [payment] into its joint account, waiting for a category, and gives its id. */
    suspend fun capture(payment: JointPayment): String

    /** An app in which nothing is shared. */
    object None : JointAccounts {
        override fun observe(): Flow<List<JointOption>> = flowOf(emptyList())

        override suspend fun capture(payment: JointPayment): String = error("There is no joint account")
    }
}
