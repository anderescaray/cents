package io.github.anderescaray.cents.ui.feature.transactionform

import androidx.compose.runtime.Composable
import io.github.anderescaray.cents.domain.repository.JointOption

/**
 * What a new expense can be to the owner's shared spaces, for an app that has any. The form knows
 * nothing about a space: it offers this and hands over what was typed.
 */
class FormSharing(
    /** The joint accounts an expense can come out of, beside the owner's own. */
    val accounts: List<JointOption>,
    /** Opens what the movement just saved, by its id, is to a space. */
    val onShare: (Long) -> Unit,
    /** The form of an expense of a joint account, starting from what is typed in this one. */
    val spend: @Composable (JointOption, TransactionFormUiState, close: () -> Unit, done: () -> Unit) -> Unit,
)
