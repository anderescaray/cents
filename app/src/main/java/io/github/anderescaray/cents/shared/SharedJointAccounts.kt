package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.domain.model.JointTarget
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.domain.repository.JointAccounts
import io.github.anderescaray.cents.domain.repository.JointOption
import io.github.anderescaray.cents.domain.repository.JointPayment
import io.github.anderescaray.cents.domain.usecase.CaptureParser
import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Clock
import javax.inject.Inject

/** How many notifications this phone keeps the words of. */
private const val HEARD = 200

/**
 * Capture's way into the spaces. What everyone gets is the amount, the day and a fingerprint that
 * only matches the same notification on another member's phone; the text stays on this one.
 */
class SharedJointAccounts
    @Inject
    constructor(
        private val store: SharedStore,
        private val clock: Clock,
    ) : JointAccounts {
        override fun observe(): Flow<List<JointOption>> =
            store.data
                .map { book ->
                    book.ordered.filter { !it.archived && !it.local.lost }.flatMap { space ->
                        space.household.accounts.map { account ->
                            JointOption(JointTarget(space.id, account.id), "${account.name} · ${space.name}")
                        }
                    }
                }.distinctUntilChanged()

        override suspend fun capture(payment: JointPayment): String {
            val target = payment.target
            val entry =
                HouseEntry(
                    kind = if (payment.kind == TransactionKind.EXPENSE) HouseKind.EXPENSE else HouseKind.INCOME,
                    accountId = target.accountId,
                    cents = payment.cents,
                    date =
                        payment.at
                            .atZone(clock.zone)
                            .toLocalDate()
                            .toString(),
                    by = store.load().selfId,
                    source = stableId("${target.spaceId}/heard/${CaptureParser.fold(payment.text)}"),
                    capturedAt = payment.at.toEpochMilli(),
                )
            store.update(target.spaceId) { space ->
                space.save(entry).local {
                    copy(
                        heard =
                            (heard + (entry.id to payment.text))
                                .entries
                                .toList()
                                .takeLast(
                                    HEARD,
                                ).associate { it.toPair() },
                    )
                }
            }
            return entry.id
        }
    }
