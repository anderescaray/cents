package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.screenMargin

/** A payment between two others, written down for them. It has nothing to do with the owner's books. */
@Composable
internal fun GroupPaymentSheet(
    space: Space,
    payment: Payment,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    val saving by vm.saving.collectAsStateWithLifecycle()
    val book by vm.book.collectAsStateWithLifecycle()
    val live = heldWhile(saving, book?.spaces?.get(space.id) ?: space)
    val now = live.payments().find { it.from == payment.from && it.to == payment.to }
    val draft =
        rememberSaveable(saver = PaymentDraft.Saver) {
            PaymentDraft("${payment.from}/${payment.to}", payment.cents)
        }
    val block = draft.block(now?.cents)
    PanelSheet(stringResource(R.string.sh_payments_pay), close, dirty = draft.touched) {
        CentsListSection {
            SharedRow(
                title = live.paymentWords(payment),
                subtitle = live.name,
                amount = now?.let { displayEuros(it.cents) },
                leading = { PersonBadge(live.members[payment.from], payment.from) },
                showSeparator = false,
            )
        }
        PaymentNotice(block, now?.cents ?: 0L, null, draft)
        if (now == null) return@PanelSheet
        CentsListSection { PaymentAmount(draft, now.cents, last = true) }
        Column(Modifier.screenMargin()) { DateChip(draft.date) { draft.date = it } }
        CentsButton(
            stringResource(R.string.sh_payments_register_out),
            { vm.settle(close) { settlePayment(space.id, now, draft.cents, draft.date) } },
            Modifier.screenMargin().testTag(PAYMENT_CONFIRM_TAG),
            enabled = block == null && !saving,
        )
        when (block) {
            null -> {
                Note(stringResource(R.string.sh_payments_for_others, live.name), Modifier.screenMargin())
            }

            PaymentBlock.EXCESS -> {
                Note(
                    stringResource(R.string.sh_payments_group_excess, displayEuros(now.cents)),
                    Modifier.screenMargin(),
                )
            }

            else -> {
                BlockReason(block)
            }
        }
    }
}

@Composable
internal fun Space.paymentWords(payment: Payment): String =
    stringResource(R.string.sh_payments_pays, members[payment.from].orEmpty(), members[payment.to].orEmpty())
