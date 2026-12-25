package io.github.anderescaray.cents.shared

import androidx.compose.runtime.Composable

/** One expense or payment of [space], and what can be done with it. */
@Suppress("UnusedParameter")
@Composable
internal fun RecordDetailSheet(
    space: Space,
    expense: SharedExpense,
    book: SharedBook,
    vm: SharedViewModel,
    close: () -> Unit,
) = Unit
