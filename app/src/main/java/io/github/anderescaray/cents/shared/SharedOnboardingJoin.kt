package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.sharedsync.InvalidCode
import io.github.anderescaray.cents.sharedsync.createRecoveryCode
import io.github.anderescaray.cents.sharedsync.recoveryCode
import io.github.anderescaray.cents.sharedsync.withdrawRecoveryCode
import io.github.anderescaray.cents.ui.components.ButtonStyle
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.screenMargin
import kotlinx.coroutines.flow.first

internal const val JOIN_CODE_TAG = "sharedJoinCode"

/**
 * Spends a code. One that does not work is said by [refused], next to where it was typed; anything
 * else that fails is the view model's to explain. Codes are never kept outside this composition.
 */
private fun SharedViewModel.redeem(
    refused: (Boolean) -> Unit,
    open: (String) -> Unit,
    action: suspend SharedStore.() -> String,
) {
    var invalid = false
    refused(false)
    perform({ if (invalid) refused(true) else open(it) }) {
        try {
            action()
        } catch (_: InvalidCode) {
            invalid = true
            ""
        }
    }
}

@Composable
internal fun Join(
    vm: SharedViewModel,
    initial: String,
    draft: SharedOnboardingDraft,
    create: () -> Unit,
    open: (String) -> Unit,
) {
    if (!vm.configured) {
        Explanation(stringResource(R.string.sh_createflow_local))
        CentsButton(stringResource(R.string.sh_createflow_local_start), create, Modifier.screenMargin())
        return
    }
    val busy by vm.busy.collectAsStateWithLifecycle()
    var code by remember(initial) { mutableStateOf(initial) }
    var refused by remember(initial) { mutableStateOf(false) }

    fun type(text: String) {
        code = text
        refused = false
    }
    SelfField(draft)
    LabelledField(
        stringResource(R.string.sh_createflow_code),
        code,
        ::type,
        Modifier.screenMargin(),
        Modifier.testTag(JOIN_CODE_TAG),
    )
    if (refused) FieldProblem(stringResource(R.string.sh_createflow_bad_code))
    Column(Modifier.screenMargin()) { ScanInvite(::type) }
    Explanation(stringResource(R.string.sh_createflow_join_seen))
    CentsButton(stringResource(R.string.sh_join), {
        vm.redeem({ refused = it }, open) { join(inviteCode(code), draft.self) }
    }, Modifier.screenMargin(), enabled = !busy && draft.self.isNotBlank() && code.isNotBlank())
}

@Composable
internal fun Recover(
    vm: SharedViewModel,
    book: SharedBook,
    open: (String) -> Unit,
) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    var code by remember { mutableStateOf("") }
    var refused by remember { mutableStateOf(false) }
    if (book.spaces.values.any { it.linked && !it.local.lost }) {
        Explanation(stringResource(R.string.sh_restore_taken))
        return
    }
    Explanation(stringResource(R.string.sh_restore_note))
    LabelledField(
        stringResource(R.string.sh_recovery_code),
        code,
        {
            code = it
            refused = false
        },
        Modifier.screenMargin(),
        multiline = true,
    )
    if (refused) FieldProblem(stringResource(R.string.sh_createflow_bad_recovery))
    CentsButton(stringResource(R.string.sh_restore), {
        vm.redeem({ refused = it }, open) { recover(code.trim()) }
    }, Modifier.screenMargin(), enabled = !busy && code.isNotBlank())
}

@Composable
internal fun RecoveryChip(
    vm: SharedViewModel,
    book: SharedBook,
) {
    var visible by remember { mutableStateOf(false) }
    CentsChip(stringResource(R.string.sh_recovery), { visible = true })
    if (visible) RecoverySheet(vm, book) { visible = false }
}

/** The code that brings every space back on another phone. Kept by the owner, never by the service. */
@Composable
internal fun RecoverySheet(
    vm: SharedViewModel,
    book: SharedBook,
    close: () -> Unit,
) {
    var code by remember { mutableStateOf("") }
    // Until the phone has answered, *Create* would replace a code the owner already wrote down.
    var read by remember { mutableStateOf(false) }
    val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        vm.busy.first { !it }
        vm.perform({
            code = it
            read = true
        }) { transport.recoveryCode().orEmpty() }
    }
    val make: () -> Unit = { vm.perform({ code = it }) { transport.createRecoveryCode(book.selfId) } }
    OnboardingSheet(stringResource(R.string.sh_recovery), close) {
        Explanation(stringResource(R.string.sh_recovery_note))
        if (code.isBlank()) {
            CentsButton(stringResource(R.string.sh_recovery_make), make, Modifier.screenMargin(), read && !busy)
        } else {
            SelectionContainer { Heading(code, Modifier.screenMargin()) }
            CentsButton(
                stringResource(R.string.sh_recovery_new),
                make,
                Modifier.screenMargin(),
                enabled = !busy,
                style = ButtonStyle.TINTED,
            )
            TextLink(stringResource(R.string.sh_recovery_off), {
                vm.perform({ code = "" }) { transport.withdrawRecoveryCode().let { "" } }
            }, enabled = !busy, destructive = true)
        }
    }
}
