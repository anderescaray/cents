package io.github.anderescaray.cents.shared

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.sharedsync.createRecoveryCode
import io.github.anderescaray.cents.sharedsync.recoveryCode
import io.github.anderescaray.cents.sharedsync.withdrawRecoveryCode
import io.github.anderescaray.cents.ui.components.ButtonStyle
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.feature.categories.EmojiPickerSheet

private const val INVITE_LINK = "cents://join#"

/** The part after the hash never leaves the phone that opens the link, whatever opens it. */
internal fun inviteLink(code: String) = INVITE_LINK + code

/** A code as it was typed, scanned, or carried by a link. */
internal fun inviteCode(text: String) = text.trim().substringAfter(INVITE_LINK)

/** A new space, one somebody else made, or the ones a lost phone had. [code] opens it on joining. */
@Composable
internal fun CreateForm(
    vm: SharedViewModel,
    book: SharedBook,
    code: String,
    close: () -> Unit,
    open: (String) -> Unit,
) {
    var mode by remember { mutableStateOf(if (code.isBlank()) 0 else 1) }
    var self by remember {
        mutableStateOf(
            book.settings.name.ifBlank {
                book.spaces.values
                    .firstNotNullOfOrNull { it.members[book.selfId] }
                    .orEmpty()
            },
        )
    }
    Form(stringResource(R.string.sh_shared), close) {
        Options(listOf(R.string.sh_create, R.string.sh_join, R.string.sh_restore), mode) { mode = it }
        when {
            mode == 0 -> NewSpace(vm, book, self, { self = it }, open)
            !vm.configured -> Note(stringResource(R.string.sh_local))
            mode == 1 -> Join(vm, code, self, { self = it }, open)
            else -> Restore(vm, book, open)
        }
    }
}

@Composable
private fun NewSpace(
    vm: SharedViewModel,
    book: SharedBook,
    self: String,
    onSelf: (String) -> Unit,
    open: (String) -> Unit,
) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    var icon by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(0) }
    var like by remember { mutableStateOf<Space?>(null) }
    CentsTextField(name, { name = it }, stringResource(R.string.sh_space_name))
    CentsTextField(self, onSelf, stringResource(R.string.sh_your_name))
    Options(listOf(R.string.sh_trip, R.string.sh_house), type) { type = it }
    Note(stringResource(if (type == 0) R.string.sh_trip_info else R.string.sh_house_info))
    IconChip(icon) { icon = it }
    val known = book.ordered.filter { !it.direct && it.members.size > 1 }
    if (known.isNotEmpty()) {
        Note(stringResource(R.string.sh_same_people))
        Choices {
            known.forEach { CentsChip(it.name, { like = if (like == it) null else it }, selected = like == it) }
        }
    }
    CentsButton(stringResource(R.string.sh_create), {
        val people = like?.members.orEmpty() - book.selfId
        val space =
            Space(newId(), name.trim(), mapOf(book.selfId to self.trim()) + people, isHouse = type == 1, icon = icon)
        vm.perform(open) {
            add(space)
            space.id
        }
    }, enabled = !busy && self.isNotBlank() && name.isNotBlank())
}

@Composable
internal fun IconChip(
    icon: String,
    onChange: (String) -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    CentsChip(stringResource(R.string.sh_icon), { picking = true }, emoji = icon.ifBlank { null })
    if (picking) {
        EmojiPickerSheet({
            onChange(it)
            picking = false
        }, { picking = false })
    }
}

@Composable
private fun Join(
    vm: SharedViewModel,
    initial: String,
    self: String,
    onSelf: (String) -> Unit,
    open: (String) -> Unit,
) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    var code by remember { mutableStateOf(initial) }
    CentsTextField(self, onSelf, stringResource(R.string.sh_your_name))
    CentsTextField(code, { code = it }, stringResource(R.string.sh_code))
    ScanInvite { code = it }
    CentsButton(stringResource(R.string.sh_join), {
        vm.perform(open) { join(inviteCode(code), self) }
    }, enabled = !busy && self.isNotBlank() && code.isNotBlank())
}

@Composable
private fun Restore(
    vm: SharedViewModel,
    book: SharedBook,
    open: (String) -> Unit,
) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    var code by remember { mutableStateOf("") }
    if (book.spaces.values.any { it.linked && !it.local.lost }) {
        Note(stringResource(R.string.sh_restore_taken))
        return
    }
    Note(stringResource(R.string.sh_restore_note))
    CentsTextField(code, { code = it }, stringResource(R.string.sh_recovery_code), multiline = true)
    CentsButton(stringResource(R.string.sh_restore), {
        vm.perform(open) { recover(code.trim()) }
    }, enabled = !busy && code.isNotBlank())
}

/** The code that brings every space back on another phone. Kept by the owner, never by the service. */
@Composable
internal fun RecoveryChip(
    vm: SharedViewModel,
    book: SharedBook,
) {
    var visible by remember { mutableStateOf(false) }
    CentsChip(stringResource(R.string.sh_recovery), { visible = true })
    if (!visible) return
    var code by remember { mutableStateOf("") }
    val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.perform({ code = it }) { transport.recoveryCode().orEmpty() } }
    Form(stringResource(R.string.sh_recovery), { visible = false }) {
        Note(stringResource(R.string.sh_recovery_note))
        if (code.isBlank()) {
            CentsButton(stringResource(R.string.sh_recovery_make), {
                vm.perform({ code = it }) { transport.createRecoveryCode(book.selfId) }
            }, enabled = !busy)
        } else {
            SelectionContainer { Heading(code) }
            CentsButton(stringResource(R.string.sh_recovery_new), {
                vm.perform({ code = it }) { transport.createRecoveryCode(book.selfId) }
            }, enabled = !busy, style = ButtonStyle.TINTED)
            CentsListRow(stringResource(R.string.sh_recovery_off), showSeparator = false, onClick = {
                vm.perform({ code = "" }) { transport.withdrawRecoveryCode().let { "" } }
            })
        }
    }
}
