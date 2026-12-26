package io.github.anderescaray.cents.shared

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import io.github.anderescaray.cents.ui.util.AmountEntry
import java.time.LocalDate

/** Why a payment cannot be confirmed as it stands. */
internal enum class PaymentBlock {
    /** Nothing says yet which payment it is. */
    CHOOSE,

    /** It was paid, or deleted, while the form was open. */
    GONE,

    /** It is another amount now than when the owner last looked at it. */
    CHANGED,

    /** The bank's movement is for more than is pending, and a movement is one record. */
    TOO_SMALL,
    NO_AMOUNT,

    /** More than is pending, and nobody has said what the rest is. */
    EXCESS,

    /** More than is pending, under a movement of the owner's, which cannot be both things. */
    EXCESS_BOOKED,
}

/** A payment while it is being written, whoever it is between. */
internal class PaymentDraft(
    key: String?,
    cents: Long,
) {
    /** The [Due.key] of the one it pays. */
    var key by mutableStateOf(key)
        private set
    var amount by mutableStateOf(AmountEntry.fromMinorUnits(cents))
        private set

    /** What was pending when the owner last looked at it. */
    var seen by mutableLongStateOf(cents)
        private set
    var date by mutableStateOf(LocalDate.now())
    var booking by mutableStateOf<Booking>(Booking.None)
    var title by mutableStateOf("")

    /** What is paid over what is pending is a debt the other way. Only ever because it was asked for. */
    var keepExcess by mutableStateOf(false)

    /** The bank's movement is left alone, and this is written down without it. */
    var byHand by mutableStateOf(false)

    val cents: Long get() = AmountEntry.toMinorUnits(amount)

    /** True once something was typed that closing would lose. */
    val touched: Boolean
        get() = title.isNotBlank() || (key != null && cents != seen) || booking != Booking.None

    fun choose(
        key: String,
        cents: Long,
    ) {
        if (key == this.key) return
        this.key = key
        amount = AmountEntry.fromMinorUnits(cents)
        seen = cents
        keepExcess = false
        // What one space may read was not written for another.
        title = ""
    }

    fun type(
        text: String,
        pending: Long,
    ) {
        amount = AmountEntry.sanitize(text)
        // Typing over the new figure is having seen it.
        seen = pending
        if (cents <= pending) keepExcess = false
    }

    /** Goes on with what was typed, knowing what is pending now. */
    fun accept(pending: Long) {
        seen = pending
    }

    companion object {
        val Saver =
            listSaver<PaymentDraft, Any?>(
                save = {
                    val record = it.booking as? Booking.Record
                    listOf(
                        it.key,
                        it.amount,
                        it.seen,
                        it.date.toString(),
                        it.title,
                        it.keepExcess,
                        it.byHand,
                        record?.accountId,
                        record?.categoryId,
                        (it.booking as? Booking.Existing)?.transactionId,
                    )
                },
                restore = { saved ->
                    val values = saved.iterator()
                    PaymentDraft(values.next() as String?, 0L).apply {
                        amount = values.next() as String
                        seen = values.next() as Long
                        date = LocalDate.parse(values.next() as String)
                        title = values.next() as String
                        keepExcess = values.next() as Boolean
                        byHand = values.next() as Boolean
                        val account = values.next() as Long?
                        val category = values.next() as Long?
                        val movement = values.next() as Long?
                        booking =
                            when {
                                account != null -> Booking.Record(account, category)
                                movement != null -> Booking.Existing(movement)
                                else -> Booking.None
                            }
                    }
                },
            )
    }
}

/**
 * What stops [PaymentDraft] from being confirmed when [pending] is what it would pay down, null once
 * that is gone. [linked] is the amount of the bank's movement it is being tied to, when there is one.
 */
internal fun PaymentDraft.block(
    pending: Long?,
    linked: Long? = null,
): PaymentBlock? {
    val paying = linked ?: cents
    return when {
        key == null -> PaymentBlock.CHOOSE
        pending == null -> PaymentBlock.GONE
        linked != null && linked > pending -> PaymentBlock.TOO_SMALL
        pending != seen -> PaymentBlock.CHANGED
        paying <= 0L -> PaymentBlock.NO_AMOUNT
        paying <= pending -> null
        booking != Booking.None -> PaymentBlock.EXCESS_BOOKED
        !keepExcess -> PaymentBlock.EXCESS
        else -> null
    }
}
