package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Transaction
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.ui.components.ButtonStyle
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsCard
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.util.AmountEntry
import io.github.anderescaray.cents.ui.util.medium

internal const val PAYMENT_AMOUNT_TAG = "sharedPaymentAmount"
internal const val PAYMENT_CONCEPT_TAG = "sharedPaymentConcept"
internal const val PAYMENT_CONFIRM_TAG = "sharedPaymentConfirm"

/**
 * What a form keeps showing while its own payment is being written: the book loses the debt before
 * the form closes, and it would look for a moment as if somebody else had paid it.
 */
private class Held<T>(
    var value: T,
)

@Composable
internal fun <T> heldWhile(
    saving: Boolean,
    current: T,
): T {
    val held = remember { Held(current) }
    if (!saving) held.value = current
    return held.value
}

/** Records the paying of one of [dues], in whole or in part, from the bank's [movement] when there is one. */
@Composable
internal fun PaymentSheet(
    book: SharedBook,
    dues: List<Due>,
    vm: SharedViewModel,
    close: () -> Unit,
    movement: Transaction? = null,
    start: Due? = null,
) {
    val latest by vm.book.collectAsStateWithLifecycle()
    val saving by vm.saving.collectAsStateWithLifecycle()
    // Always what the books say now, and not what they said when this was opened.
    val live = heldWhile(saving, latest ?: book)
    val keys = remember(dues) { dues.mapTo(mutableSetOf()) { it.key } }
    val options =
        remember(live, keys, movement) {
            live.totals.dues.filter { due -> due.key in keys && (movement == null || due.incoming == movement.comesIn) }
        }
    val draft =
        rememberSaveable(saver = PaymentDraft.Saver) {
            val first = options.find { it.key == start?.key } ?: options.singleOrNull()
            PaymentDraft(first?.key, first?.cents ?: 0L)
        }
    val linked = movement?.takeIf { !draft.byHand }
    val due = remember(live, draft.key) { live.totals.dues.find { it.key == draft.key } }
    val block = draft.block(due?.cents, linked?.amount?.minorUnits)

    PanelSheet(stringResource(R.string.sh_payments_pay), close, dirty = draft.touched) {
        if (movement != null) BankMovement(movement, draft.byHand)
        if (options.isEmpty() && draft.key == null) {
            val nothing = if (movement == null) R.string.sh_payments_gone else R.string.sh_payments_none_fits
            Note(stringResource(nothing), Modifier.screenMargin())
            return@PanelSheet
        }
        DueOptions(live, options, draft)
        PaymentNotice(block, due?.cents ?: 0L, linked, draft)
        if (due == null || block == PaymentBlock.TOO_SMALL) {
            BlockReason(block)
            return@PanelSheet
        }
        PaymentFields(draft, live.spaces.getValue(due.spaceId), due, linked)
        if (movement == null) {
            Column(Modifier.screenMargin()) {
                val paying = !due.incoming
                BookingPicker(vm, draft.cents, paying, draft.date, draft.booking, withCategory = paying) {
                    draft.booking = it
                }
            }
        }
        ConfirmDue(live, due, draft, linked, vm, close)
    }
}

private val Transaction.comesIn: Boolean get() = kind == TransactionKind.INCOME

/** Which debt it pays. One of several is never picked for the owner. */
@Composable
private fun DueOptions(
    book: SharedBook,
    options: List<Due>,
    draft: PaymentDraft,
) {
    if (options.isEmpty()) return
    val choosing = options.size > 1 || options.single().key != draft.key
    CentsListSection(header = if (choosing) stringResource(R.string.sh_payments_which) else null) {
        options.forEachIndexed { index, due ->
            val space = book.spaces.getValue(due.spaceId)
            key(due.key) {
                SharedRow(
                    title = duePayment(space, due),
                    subtitle = origin(space),
                    amount = displayEuros(due.cents),
                    amountColor = pendingColor(due.signed),
                    leading = { PersonBadge(space.members[due.other], due.other) },
                    showSeparator = index != options.lastIndex,
                    selected = if (choosing) due.key == draft.key else null,
                    onClick = if (choosing) ({ draft.choose(due.key, due.cents) }) else null,
                )
            }
        }
    }
}

/** Who pays whom, in words and from the owner's side. */
@Composable
internal fun duePayment(
    space: Space,
    due: Due,
): String =
    stringResource(
        if (due.incoming) R.string.sh_payments_pays_you else R.string.sh_payments_you_pay,
        space.members[due.other].orEmpty(),
    )

@Composable
private fun PaymentFields(
    draft: PaymentDraft,
    space: Space,
    due: Due,
    linked: Transaction?,
) {
    CentsListSection(
        // Said in the place where it is written, and not after it was sent.
        footer = if (space.direct) null else stringResource(R.string.sh_payments_public, space.name),
    ) {
        if (linked == null) PaymentAmount(draft, due.cents)
        CentsTextField(
            draft.title,
            { draft.title = it },
            stringResource(R.string.people_debt_concept_optional),
            Modifier.testTag(PAYMENT_CONCEPT_TAG),
        )
    }
    if (linked == null) {
        Column(Modifier.screenMargin()) { DateChip(draft.date) { draft.date = it } }
    }
}

@Composable
internal fun PaymentAmount(
    draft: PaymentDraft,
    pending: Long,
    last: Boolean = false,
) {
    AmountRow(
        draft.amount,
        stringResource(R.string.sh_amount),
        separated = !last,
        Modifier.testTag(PAYMENT_AMOUNT_TAG),
        always = true,
    ) { draft.type(it, pending) }
}

/** What will be left, and the button. When it cannot be pressed, why is said under it. */
@Composable
private fun ConfirmDue(
    book: SharedBook,
    due: Due,
    draft: PaymentDraft,
    linked: Transaction?,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    val saving by vm.saving.collectAsStateWithLifecycle()
    val space = book.spaces.getValue(due.spaceId)
    val cents = linked?.amount?.minorUnits ?: draft.cents
    val block = draft.block(due.cents, linked?.amount?.minorUnits)
    val name = space.members[due.other].orEmpty()
    val excess = ExcessDebt(name, stringResource(R.string.sh_payments_overpaid), stringResource(R.string.sh_you))
    val note = "${duePayment(space, due)} · ${origin(space)}"
    val preview = remember(due, cents) { due.preview(cents) }
    if (cents > 0L) PreviewCard(due, preview, name, draft)
    CentsButton(
        stringResource(if (due.incoming) R.string.sh_payments_register_in else R.string.sh_payments_register_out),
        {
            val booking = draft.bookingFor(linked, note)
            val date = linked?.date ?: draft.date
            val extra = excess.takeIf { preview.excess > 0L }
            vm.settle(close) { settleDue(due, cents, date, booking, draft.title, extra) }
        },
        Modifier.screenMargin().testTag(PAYMENT_CONFIRM_TAG),
        enabled = block == null && !saving,
    )
    if (block == null) {
        if (linked == null) Note(stringResource(R.string.sh_settle_note), Modifier.screenMargin())
    } else {
        BlockReason(block)
    }
}

private fun PaymentDraft.bookingFor(
    linked: Transaction?,
    note: String,
): Booking {
    if (linked != null) return Booking.Existing(linked.id)
    // Only the owner reads this one: it is their own movement.
    return (booking as? Booking.Record)?.copy(note = note) ?: booking
}

@Composable
private fun PreviewCard(
    due: Due,
    preview: PaymentPreview,
    name: String,
    draft: PaymentDraft,
) {
    val over = displayEuros(preview.excess)
    CentsCard(Modifier.screenMargin(), contentPadding = NoPadding) {
        Column(
            Modifier.fillMaxWidth().padding(CentsDimens.spacingL),
            verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
        ) {
            StepLine(preview.before, preview.after)
            if (preview.excess > 0L) {
                Note(stringResource(R.string.sh_payments_excess, displayEuros(preview.settled), over))
            }
        }
        if (preview.excess > 0L && draft.booking == Booking.None) KeepExcess(due, preview, name, draft)
    }
}

/** A button until it is asked for, and then a tick that can be taken off. */
@Composable
private fun KeepExcess(
    due: Due,
    preview: PaymentPreview,
    name: String,
    draft: PaymentDraft,
) {
    val over = displayEuros(preview.excess)
    val keep = stringResource(R.string.sh_payments_excess_keep, over)
    val means = if (due.incoming) R.string.sh_payments_excess_owe else R.string.sh_payments_excess_owed
    if (draft.keepExcess) {
        SharedRow(
            title = keep,
            subtitle = stringResource(means, name, over),
            showSeparator = false,
            selected = true,
            role = Role.Checkbox,
            onClick = { draft.keepExcess = false },
        )
    } else {
        Column(
            Modifier.padding(start = CentsDimens.spacingL, end = CentsDimens.spacingL, bottom = CentsDimens.spacingL),
        ) {
            CentsButton(keep, { draft.keepExcess = true }, style = ButtonStyle.TINTED)
        }
    }
}

/** Something about the payment that has to be looked at before going on, and the ways on. */
@Composable
internal fun PaymentNotice(
    block: PaymentBlock?,
    pending: Long,
    linked: Transaction?,
    draft: PaymentDraft,
) {
    when (block) {
        PaymentBlock.CHANGED -> {
            NoticeCard(
                stringResource(R.string.sh_payments_changed, displayEuros(draft.seen), displayEuros(pending)),
            ) {
                val paying = linked?.amount?.minorUnits ?: draft.cents
                if (linked == null) {
                    CentsButton(
                        stringResource(R.string.sh_payments_use, displayEuros(pending)),
                        { draft.type(AmountEntry.fromMinorUnits(pending), pending) },
                        style = ButtonStyle.TINTED,
                    )
                }
                // The bank's can be exactly what is pending now; a typed one would be the button above.
                if (paying in 1..<pending || (linked != null && paying == pending)) {
                    CentsButton(
                        stringResource(R.string.sh_payments_keep, displayEuros(paying)),
                        { draft.accept(pending) },
                        style = ButtonStyle.PLAIN,
                    )
                }
            }
        }

        PaymentBlock.TOO_SMALL -> {
            val whole = displayEuros(linked?.amount?.minorUnits ?: 0L)
            NoticeCard(stringResource(R.string.sh_payments_too_small, whole, displayEuros(pending))) {
                Note(stringResource(R.string.sh_payments_too_small_ways))
                CentsButton(
                    stringResource(R.string.sh_payments_by_hand),
                    { draft.byHand = true },
                    style = ButtonStyle.TINTED,
                )
            }
        }

        PaymentBlock.GONE -> {
            NoticeCard(stringResource(R.string.sh_payments_gone)) {}
        }

        else -> {
            Unit
        }
    }
}
