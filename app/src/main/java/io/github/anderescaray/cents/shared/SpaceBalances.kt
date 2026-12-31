package io.github.anderescaray.cents.shared

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsCard
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.LocalHideAmounts
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.AmountEntry
import kotlinx.coroutines.launch

/** What the owner has to pay or be paid, what the others have among them, and where everybody stands. */
@Composable
internal fun Balances(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
) {
    val self = book.selfId
    val mine = remember(book, space.id) { book.totals.dues.filter { it.spaceId == space.id } }
    val others = remember(space, self) { space.payments().filter { it.from != self && it.to != self } }
    var paying by rememberSaveable(space.id) { mutableStateOf<String?>(null) }
    var reminding by rememberSaveable(space.id) { mutableStateOf<String?>(null) }
    // Held as it was: the sheet itself finds out what became of it.
    var between by remember(space.id) { mutableStateOf<Payment?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.sectionSpacing)) {
        if (mine.isEmpty()) {
            NothingToPay(space, settled = others.isEmpty(), vm)
        } else {
            MyPayments(space, mine, { paying = it.key }) { reminding = it.key }
        }
        if (others.isNotEmpty()) OtherPayments(space, others) { between = it }
        EverybodysBalance(space, self)
    }
    paying?.let { key ->
        // A copy, so that a due that goes while the sheet is open is said to be gone.
        val due = remember(key) { mine.find { it.key == key } }
        PaymentSheet(book, listOfNotNull(due), vm, { paying = null }, start = due)
    }
    mine.find { it.key == reminding }?.let { ReminderSheet(space, it) { reminding = null } }
    between?.let { GroupPaymentSheet(space, it, vm) { between = null } }
}

/** The arrow form, for the places with no room for a sentence. */
@Composable
internal fun Space.direction(payment: Payment) =
    stringResource(R.string.sh_direction, members[payment.from].orEmpty(), members[payment.to].orEmpty())

@Composable
private fun MyPayments(
    space: Space,
    dues: List<Due>,
    pay: (Due) -> Unit,
    remind: (Due) -> Unit,
) {
    CentsListSection(header = stringResource(R.string.sh_payments_yours)) {
        dues.forEachIndexed { index, due ->
            key(due.key) {
                SharedRow(
                    title = duePayment(space, due),
                    amount = displayEuros(due.cents),
                    amountColor = pendingColor(due.signed),
                    leading = { PersonBadge(space.members[due.other], due.other) },
                    showSeparator = false,
                )
                DueActions(due, { pay(due) }) { remind(due) }
                if (index != dues.lastIndex) RowLine()
            }
        }
    }
}

/** Under the payment it is about, wrapped and never hidden past an edge. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DueActions(
    due: Due,
    pay: () -> Unit,
    remind: () -> Unit,
) {
    FlowRow(
        Modifier.padding(
            start = CentsDimens.rowHorizontalPadding,
            end = CentsDimens.rowHorizontalPadding,
            bottom = CentsDimens.spacingS,
        ),
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingS),
    ) {
        if (due.incoming) {
            CentsChip(
                stringResource(R.string.sh_payments_register_in),
                pay,
                iconRes = R.drawable.ic_shared_collect,
            )
            CentsChip(stringResource(R.string.sh_payments_remind), remind)
        } else {
            CentsChip(
                stringResource(R.string.sh_payments_register_out),
                pay,
                iconRes = R.drawable.ic_shared_pay,
            )
            CopyAmount(due.cents)
        }
    }
}

/** The bare figure, as a bank's own form takes it. Not while amounts are hidden. */
@Composable
private fun CopyAmount(cents: Long) {
    if (LocalHideAmounts.current) return
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val label = stringResource(R.string.sh_payments_copy)
    var copied by remember(cents) { mutableStateOf(false) }
    CentsChip(if (copied) stringResource(R.string.sh_payments_copied) else label, {
        val figure = AmountEntry.toTypedText(AmountEntry.fromMinorUnits(cents))
        scope.launch {
            clipboard.setClipEntry(ClipData.newPlainText(label, figure).toClipEntry())
            copied = true
        }
    })
}

@Composable
private fun RowLine() {
    Box(
        Modifier
            .padding(horizontal = CentsDimens.rowHorizontalPadding)
            .fillMaxWidth()
            .height(CentsDimens.separatorThickness)
            .background(CentsTheme.colors.separator),
    )
}

/** The owner is even. Whether everybody is, is another thing, and is said apart. */
@Composable
private fun NothingToPay(
    space: Space,
    settled: Boolean,
    vm: SharedViewModel,
) {
    // Kept from when the page was opened: the tick lands for what was paid here, once.
    var wasSettled by rememberSaveable(space.id) { mutableStateOf(settled) }
    var archiving by remember { mutableStateOf(false) }
    CentsCard(Modifier.screenMargin(), contentPadding = NoPadding) {
        Column(Modifier.padding(CentsDimens.spacingL)) {
            key(settled) {
                Settled(
                    stringResource(if (settled) R.string.sh_visual_all_settled else R.string.sh_payments_you_settled),
                    stringResource(
                        if (settled) R.string.sh_payments_settled_note else R.string.sh_payments_others_left,
                    ),
                    animate = settled && !wasSettled,
                )
            }
        }
        if (settled && space.mayBeOver) {
            RowLine()
            SharedRow(
                title = stringResource(R.string.sh_payments_archive),
                subtitle = stringResource(R.string.sh_payments_archive_note),
                showSeparator = false,
                onClick = { archiving = true },
            )
        }
    }
    if (archiving) {
        CentsAlert(
            title = stringResource(R.string.sh_payments_archive),
            message = stringResource(R.string.sh_confirm_archive),
            confirmLabel = stringResource(R.string.sh_archive),
            onConfirm = {
                archiving = false
                vm.change(space) { it.local { copy(archived = true) } }
            },
            onDismiss = { archiving = false },
            dismissLabel = stringResource(R.string.action_cancel),
        )
    }
}

@Composable
private fun OtherPayments(
    space: Space,
    payments: List<Payment>,
    choose: (Payment) -> Unit,
) {
    CentsListSection(header = stringResource(R.string.sh_payments_others)) {
        payments.forEachIndexed { index, payment ->
            SharedRow(
                title = space.paymentWords(payment),
                amount = displayEuros(payment.cents),
                leading = { PersonBadge(space.members[payment.from], payment.from) },
                showChevron = true,
                showSeparator = index != payments.lastIndex,
                onClick = { choose(payment) },
            )
        }
    }
}

/** In words and without a sign: whose way a minus goes is not something to work out. */
@Composable
private fun EverybodysBalance(
    space: Space,
    self: String,
) {
    val balances =
        remember(space) {
            space.balances().entries.filter { (id, cents) -> cents != 0L || id in space.present }
        }
    val simplified = space.members.size > 2 && space.payments().isNotEmpty()
    CentsListSection(
        header = stringResource(R.string.sh_payments_everybody),
        footer = stringResource(R.string.sh_payments_simplified).takeIf { simplified },
    ) {
        balances.forEachIndexed { index, (id, cents) ->
            val own = id == self
            SharedRow(
                title = if (own) stringResource(R.string.sh_payments_you) else space.members[id].orEmpty(),
                amount = if (cents == 0L) null else displayEuros(if (cents < 0L) -cents else cents),
                amountLabel =
                    stringResource(
                        when {
                            cents == 0L -> R.string.sh_visual_settled
                            cents > 0L -> if (own) R.string.sh_visual_owed else R.string.sh_payments_is_owed
                            else -> if (own) R.string.sh_visual_owe else R.string.sh_payments_owes
                        },
                    ),
                amountColor = pendingColor(cents),
                leading = { PersonBadge(space.members[id], id) },
                showSeparator = index != balances.lastIndex,
            )
        }
    }
}

/** A home goes on after a month is settled. A trip that is even is usually over. */
private val Space.mayBeOver: Boolean get() = !joint && !archived && expenses.isNotEmpty()
