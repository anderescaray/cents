package io.github.anderescaray.cents.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.domain.model.JointTarget
import io.github.anderescaray.cents.domain.repository.JointOption
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.ui.feature.transactionform.FormSharing

/** The owner's spaces, as the form of their own movements offers them. Null while there are none. */
@Composable
internal fun rememberFormSharing(onShare: (Long) -> Unit): FormSharing? {
    val vm: SharedViewModel = hiltViewModel()
    val book by vm.book.collectAsStateWithLifecycle()
    return formSharing(book, vm, onShare)
}

@Composable
internal fun formSharing(
    book: SharedBook?,
    vm: SharedViewModel,
    onShare: (Long) -> Unit,
): FormSharing? {
    val share by rememberUpdatedState(onShare)
    return remember(book, vm) {
        book?.takeIf { it.spaces.isNotEmpty() }?.let { known ->
            FormSharing(known.jointOptions(), { share(it) }) { option, typed, close, done ->
                SharedProblem(vm)
                val space = known.spaces[option.target.spaceId]
                if (space != null && space.household.accounts.any { it.id == option.target.accountId }) {
                    val start = JointStart(option.target.accountId, typed.amountInput, typed.date, typed.note)
                    JointEntry(space, known.selfId, HouseKind.EXPENSE, vm, start, done = done, close = close)
                }
            }
        }
    }
}

/** The joint accounts money can still come out of, each told apart by its space. */
internal fun SharedBook.jointOptions(): List<JointOption> =
    ordered.filter { !it.archived && !it.local.lost }.flatMap { space ->
        space.household.accounts.map { JointOption(JointTarget(space.id, it.id), "${it.name} · ${space.name}") }
    }
