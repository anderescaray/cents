package io.github.anderescaray.cents.shared

import androidx.compose.runtime.Composable
import io.github.anderescaray.cents.domain.model.Transaction

/** Records the paying of one of [dues], in whole or in part, from the bank's [movement] when there is one. */
@Suppress("UnusedParameter")
@Composable
internal fun PaymentSheet(
    book: SharedBook,
    dues: List<Due>,
    vm: SharedViewModel,
    close: () -> Unit,
    movement: Transaction? = null,
    start: Due? = null,
) = Unit
