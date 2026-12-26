package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsPickerSheet
import io.github.anderescaray.cents.ui.components.PickerChoice
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.util.medium
import java.time.LocalDate

/**
 * Where a payment of the owner's shows in their own books: nowhere, as a movement that is already
 * there, or as a new one. The bank may already have told the app about it, so what looks like it is
 * offered before anything is written a second time.
 */
@Composable
internal fun BookingPicker(
    vm: SharedViewModel,
    cents: Long,
    paying: Boolean,
    date: LocalDate,
    value: Booking,
    withCategory: Boolean = false,
    /** What it goes back to when the movement picked is not the one any more. */
    otherwise: Booking = Booking.None,
    /** Nothing was chosen yet: a new movement is only written when none there already looks like it. */
    untouched: Boolean = false,
    /** What it is now, and whether the owner chose it. */
    onChange: (Booking, Boolean) -> Unit,
) {
    val choose = { booking: Booking -> onChange(booking, true) }
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    var alike by remember { mutableStateOf(emptyList<Alike>()) }
    LaunchedEffect(cents, paying, date) {
        alike = vm.alike(cents, paying, date)
        // The amount or the day changed under it: it is not that movement any more.
        when {
            untouched -> onChange(if (alike.isEmpty()) otherwise else Booking.None, false)
            value is Booking.Existing && alike.none { it.id == value.transactionId } -> onChange(otherwise, false)
        }
    }
    if (accounts.isEmpty() && alike.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingS)) {
        Note(stringResource(R.string.sh_book))
        Choices {
            CentsChip(
                stringResource(R.string.sh_book_none),
                { choose(Booking.None) },
                selected =
                    value == Booking.None,
            )
            alike.forEach { movement ->
                CentsChip(
                    listOf(movement.note, movement.date.medium()).filter { it.isNotBlank() }.joinToString(" · "),
                    { choose(Booking.Existing(movement.id)) },
                    selected = (value as? Booking.Existing)?.transactionId == movement.id,
                    iconRes = R.drawable.ic_tab_transactions,
                )
            }
            accounts.forEach { account ->
                CentsChip(
                    account.name,
                    { choose(Booking.Record(account.id, (value as? Booking.Record)?.categoryId)) },
                    selected = (value as? Booking.Record)?.accountId == account.id,
                    iconRes = R.drawable.ic_wallet,
                )
            }
        }
        if (withCategory && value is Booking.Record) PersonalCategory(vm, value, choose)
    }
}

/** What it is to the owner, which no space is told. */
@Composable
private fun PersonalCategory(
    vm: SharedViewModel,
    value: Booking.Record,
    onChange: (Booking) -> Unit,
) {
    val categories by vm.categories.collectAsStateWithLifecycle()
    var filing by remember { mutableStateOf(false) }
    val chosen = categories.find { it.id == value.categoryId }
    CentsChip(
        chosen?.name ?: stringResource(R.string.sh_book_category),
        { filing = true },
        selected = chosen != null,
        colorArgb = chosen?.colorArgb,
        emoji = chosen?.emoji,
    )
    if (filing) {
        CentsPickerSheet(
            title = stringResource(R.string.sh_book_category),
            choices = categories.map { PickerChoice(it.id, it.name, it.colorArgb, emoji = it.emoji) },
            selectedId = value.categoryId,
            onChoose = {
                onChange(value.copy(categoryId = it))
                filing = false
            },
            onDismiss = { filing = false },
            grid = true,
        )
    }
}
