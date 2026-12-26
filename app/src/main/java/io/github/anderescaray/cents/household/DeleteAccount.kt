package io.github.anderescaray.cents.household

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.shared.SharedViewModel
import io.github.anderescaray.cents.shared.Space
import io.github.anderescaray.cents.shared.canDeleteAccount
import io.github.anderescaray.cents.ui.components.CentsActionRow
import io.github.anderescaray.cents.ui.components.CentsAlert

/** Takes a joint account away, for everyone, once what goes with it has been said. */
@Composable
internal fun DeleteAccountRow(
    space: Space,
    accountId: String,
    vm: SharedViewModel,
    onDeleted: () -> Unit = {},
) {
    if (!space.canDeleteAccount(accountId)) return
    var asking by rememberSaveable { mutableStateOf(false) }
    CentsActionRow(stringResource(R.string.hh_delete_account), { asking = true }, destructive = true)
    if (asking) {
        CentsAlert(
            title = stringResource(R.string.hh_delete_account),
            message = stringResource(R.string.hh_delete_account_warning),
            confirmLabel = stringResource(R.string.hh_delete_account),
            onConfirm = {
                asking = false
                vm.eraseAccount(space, accountId)
                onDeleted()
            },
            onDismiss = { asking = false },
            dismissLabel = stringResource(R.string.hh_cancel),
            destructive = true,
        )
    }
}
