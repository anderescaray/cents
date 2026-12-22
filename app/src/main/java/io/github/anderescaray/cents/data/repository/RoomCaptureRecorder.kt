package io.github.anderescaray.cents.data.repository

import io.github.anderescaray.cents.data.local.dao.AccountDao
import io.github.anderescaray.cents.data.local.dao.TransactionDao
import io.github.anderescaray.cents.data.local.entity.AccountEntity
import io.github.anderescaray.cents.domain.model.CaptureOutcome
import io.github.anderescaray.cents.domain.model.CaptureOutcome.IgnoreReason
import io.github.anderescaray.cents.domain.model.CaptureSettings
import io.github.anderescaray.cents.domain.model.CaptureSource
import io.github.anderescaray.cents.domain.model.JointTarget
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.domain.repository.CaptureRecorder
import io.github.anderescaray.cents.domain.repository.CaptureSettingsRepository
import io.github.anderescaray.cents.domain.repository.JointAccounts
import io.github.anderescaray.cents.domain.repository.JointPayment
import io.github.anderescaray.cents.domain.usecase.CaptureParser
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One notification in, one movement or nothing out (PRD §4.6, `DECISIONS.md` D29).
 *
 * In order: capture is on, the app is one the owner chose, its account still exists, the text
 * has a word and an amount, the amount is in the account's currency, the same payment was not
 * already captured in the same minute, and it is not a subscription's charge ([CaptureMatcher],
 * D35). Only then is anything kept, and it is an ordinary movement with **no category**, which puts
 * it under *To categorize* (`docs/PRD.md`). The text is only read once the first three pass: most
 * notifications are from apps nobody chose.
 *
 * **"The same minute" is remembered here, in memory, and only for captured notifications.** It
 * is not asked of the ledger, because a movement restored from a backup, written by a
 * subscription or typed by hand in that minute is not a notification, and would otherwise swallow
 * a real payment of the same amount. The memory lasts as long as the process, which is far longer
 * than a minute; a duplicate that arrives across a restart of the app is the one it can miss.
 */
@Singleton
class RoomCaptureRecorder
    @Inject
    constructor(
        private val settings: CaptureSettingsRepository,
        private val accountDao: AccountDao,
        private val transactionDao: TransactionDao,
        private val matcher: CaptureMatcher,
        private val clock: Clock,
        private val joint: JointAccounts = JointAccounts.None,
    ) : CaptureRecorder {
        /**
         * One notification at a time. Wallet and the bank can announce the same payment in the
         * same instant, and without this both could check for the other before either is written.
         */
        private val oneAtATime = Mutex()

        /** What was captured lately, to recognise the same payment a second time. */
        private val recent = ArrayDeque<Seen>()

        override suspend fun record(
            packageName: String,
            text: String,
            postedAt: Instant,
            announced: Boolean,
        ): CaptureOutcome =
            when (val plan = plan(settings.observe().first(), packageName, text)) {
                is Plan.Skip -> CaptureOutcome.Ignored(plan.reason)
                is Plan.Write -> write(plan, text, postedAt, announced)
            }

        /** Whether it is on, the app is chosen and its account is still there, before any reading. */
        private suspend fun plan(
            setup: CaptureSettings,
            packageName: String,
            text: String,
        ): Plan {
            val source = setup.sourceFor(packageName)?.takeIf { setup.enabled }
            val account = source?.let { destination(it) }
            return when {
                !setup.enabled -> {
                    Plan.Skip(IgnoreReason.OFF)
                }

                source == null -> {
                    Plan.Skip(IgnoreReason.NOT_CHOSEN)
                }

                account == null -> {
                    Plan.Skip(IgnoreReason.NO_ACCOUNT)
                }

                else -> {
                    read(
                        CaptureParser.read(
                            text,
                            setup.wordsFor(packageName, TransactionKind.EXPENSE),
                            setup.wordsFor(packageName, TransactionKind.INCOME),
                            setup.ignoreWords,
                        ),
                        account,
                    )
                }
            }
        }

        /** Where [source]'s movements go, or null once that is gone or archived. */
        private suspend fun destination(source: CaptureSource): Destination? =
            if (source.joint == null) {
                accountDao.findById(source.accountId)?.takeUnless { it.archived }?.let {
                    Destination(it.name, it.currency, it.id)
                }
            } else {
                joint.observe().first().find { it.target == source.joint }?.let {
                    Destination(it.name, JOINT_CURRENCY, joint = it.target)
                }
            }

        /**
         * What the parser read, then its currency against the account's. The reading is
         * `CaptureParser.read`, the same one Settings › Capture's *Try a notification* shows.
         */
        private fun read(
            reading: CaptureParser.Reading,
            account: Destination,
        ): Plan =
            when (reading) {
                CaptureParser.Reading.NoWord -> {
                    Plan.Skip(IgnoreReason.NO_WORD)
                }

                is CaptureParser.Reading.NoAmount -> {
                    Plan.Skip(IgnoreReason.NO_AMOUNT)
                }

                is CaptureParser.Reading.SeveralAmounts -> {
                    Plan.Skip(IgnoreReason.SEVERAL_AMOUNTS)
                }

                is CaptureParser.Reading.Movement -> {
                    if (reading.amount.currency != account.currency) {
                        Plan.Skip(IgnoreReason.OTHER_CURRENCY)
                    } else {
                        Plan.Write(account, reading.word.kind, reading.amount.minorUnits)
                    }
                }
            }

        private suspend fun write(
            plan: Plan.Write,
            text: String,
            postedAt: Instant,
            announced: Boolean,
        ): CaptureOutcome =
            oneAtATime.withLock {
                val seen = Seen(plan.kind, plan.amountMinor, plan.account.currency, postedAt)
                recent.removeAll { Duration.between(it.at, postedAt).abs() > FORGET_AFTER }
                if (recent.any { it.isSamePaymentAs(seen) }) {
                    CaptureOutcome.Duplicate
                } else {
                    recent.addLast(seen)
                    if (plan.account.joint == null) {
                        writeOwn(plan, text, postedAt, announced)
                    } else {
                        writeJoint(plan, plan.account.joint, text, postedAt)
                    }
                }
            }

        private suspend fun writeJoint(
            plan: Plan.Write,
            target: JointTarget,
            text: String,
            postedAt: Instant,
        ) = CaptureOutcome.RecordedJoint(
            entryId = joint.capture(JointPayment(target, plan.kind, plan.amountMinor, postedAt, noteFrom(text))),
            spaceId = target.spaceId,
            amount = Money(plan.amountMinor, plan.account.currency),
            kind = plan.kind,
            accountName = plan.account.name,
        )

        private suspend fun writeOwn(
            plan: Plan.Write,
            text: String,
            postedAt: Instant,
            announced: Boolean,
        ): CaptureOutcome {
            val payment =
                CapturedPayment(
                    accountId = plan.account.id,
                    kind = plan.kind,
                    amountMinor = plan.amountMinor,
                    currency = plan.account.currency,
                    date = postedAt.atZone(clock.zone).toLocalDate(),
                    note = noteFrom(text),
                )
            // A matched payment counts as seen too: the bank and Wallet announcing the same charge
            // in the same minute is still one payment.
            val match = if (announced) matcher.match(payment) else null
            return match?.let { matched(it, payment, plan.account.name) }
                ?: recorded(transactionDao.insert(payment.toMovement(clock.instant())), payment, plan.account.name)
        }

        /** The whole text, so the merchant or the sender is in it (D29). */
        private fun noteFrom(text: String): String =
            CaptureParser
                .readable(text)
                .trim()
                .replace(WHITESPACE, " ")
                .clippedTo(MAX_NOTE_LENGTH)

        override suspend fun undoMatch(matchId: Long): CaptureOutcome.Recorded? =
            oneAtATime.withLock {
                matcher.undo(matchId)?.let { undone ->
                    val account = accountDao.findById(undone.payment.accountId)
                    recorded(undone.transactionId, undone.payment, account?.name.orEmpty())
                }
            }

        private fun recorded(
            transactionId: Long,
            payment: CapturedPayment,
            accountName: String,
        ) = CaptureOutcome.Recorded(
            transactionId = transactionId,
            amount = Money(payment.amountMinor, payment.currency),
            kind = payment.kind,
            accountName = accountName,
        )

        private fun matched(
            match: CaptureMatcher.Match,
            payment: CapturedPayment,
            accountName: String,
        ) = CaptureOutcome.Matched(
            matchId = match.matchId,
            subscription = match.subscription,
            amount = Money(payment.amountMinor, payment.currency),
            kind = payment.kind,
            accountName = accountName,
            filledBill = match.filledBill,
            chargeTransactionId = match.chargeTransactionId,
        )

        /** One captured payment, as much of it as "the same one again" needs. */
        private data class Seen(
            val kind: TransactionKind,
            val amountMinor: Long,
            val currency: String,
            val at: Instant,
        ) {
            /**
             * "The same minute" as the owner said it: within a minute of each other, either way,
             * so 10:00:59 and 10:01:02 are one payment rather than two clock minutes.
             */
            fun isSamePaymentAs(other: Seen): Boolean =
                kind == other.kind &&
                    amountMinor == other.amountMinor &&
                    currency == other.currency &&
                    Duration.between(at, other.at).abs() < SAME_MINUTE
        }

        /** An account of the owner's, or a joint one, which has no id among them. */
        private data class Destination(
            val name: String,
            val currency: String,
            val id: Long = 0L,
            val joint: JointTarget? = null,
        )

        private sealed interface Plan {
            data class Skip(
                val reason: IgnoreReason,
            ) : Plan

            data class Write(
                val account: Destination,
                val kind: TransactionKind,
                val amountMinor: Long,
            ) : Plan
        }

        private companion object {
            /** Shared spaces are in euros (`docs/shared-finances.md`). */
            const val JOINT_CURRENCY = "EUR"
            val SAME_MINUTE: Duration = Duration.ofMinutes(1)

            /** Long after any duplicate could arrive, so the memory stays a handful of entries. */
            val FORGET_AFTER: Duration = Duration.ofMinutes(10)

            /** Long enough for any bank's sentence, short enough for a list row. */
            const val MAX_NOTE_LENGTH = 200
            val WHITESPACE = Regex("\\s+")

            /** Cut to [max] characters, never between the two halves of an emoji. */
            fun String.clippedTo(max: Int): String =
                when {
                    length <= max -> this
                    this[max - 1].isHighSurrogate() -> take(max - 1)
                    else -> take(max)
                }
        }
    }
