package io.github.anderescaray.cents.shared

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsCard
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsSegmentedControl
import io.github.anderescaray.cents.ui.components.CentsSheet
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.AmountEntry

@Composable
internal fun SpaceSettings(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
    close: () -> Unit,
    back: () -> Unit,
) {
    var removing by remember { mutableStateOf(false) }
    val busy by vm.busy.collectAsStateWithLifecycle()
    Form(R.string.sh_manage, close) {
        Heading(space.name)
        space.members.values.forEach { Note(it) }
        if (!space.direct) {
            MemberEditor(space, book, vm)
            if (space.owner && vm.configured) Invitation(space, vm)
            if (!vm.configured) Note(stringResource(R.string.sh_local))
            if (space.linked) {
                CentsChip(stringResource(R.string.sh_refresh), {
                    vm.perform {
                        refresh(space.id)
                        space.id
                    }
                })
            }
        }
        CentsListRow(
            title = stringResource(if (space.archived) R.string.sh_unarchive else R.string.sh_archive),
            onClick = {
                vm.change(space) { it.copy(archived = !it.archived) }
                back()
            },
        )
        CentsListRow(stringResource(if (space.owner) R.string.sh_delete else R.string.sh_leave), onClick = {
            removing =
                true
        })
    }
    if (removing && !busy) {
        val action = stringResource(if (space.owner) R.string.sh_delete else R.string.sh_leave)
        CentsAlert(
            action,
            stringResource(if (space.owner) R.string.sh_confirm_delete else R.string.sh_confirm_leave),
            action,
            {
                removing = false
                vm.perform({ back() }) {
                    remove(space)
                    space.id
                }
            },
            { removing = false },
            destructive = true,
        )
    }
}

@Composable
private fun Invitation(
    space: Space,
    vm: SharedViewModel,
) {
    var code by remember { mutableStateOf("") }
    val context = LocalContext.current
    CentsChip(stringResource(R.string.sh_invite), {
        vm.perform({ code = it }) { invite(space.id) }
    })
    if (code.isNotBlank()) {
        Note(stringResource(R.string.sh_access))
        InviteQr(code)
        SelectionContainer { Note(code) }
        CentsChip(stringResource(R.string.sh_send), {
            val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, code)
            context.startActivity(Intent.createChooser(intent, null))
        })
    }
    if (space.linked) {
        CentsChip(stringResource(R.string.sh_revoke), {
            vm.perform({ code = "" }) {
                revoke(space.id)
                space.id
            }
        })
    }
}

@Composable
internal fun Recovery(
    book: SharedBook,
    vm: SharedViewModel,
    open: (String) -> Unit,
) {
    var token by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val restoring = book.spaces.isEmpty()
    val title = if (restoring) R.string.sh_restore else R.string.sh_recovery
    CentsChip(stringResource(title), { visible = true }, Modifier.padding(horizontal = 16.dp))
    if (visible) {
        Form(title, {
            token = ""
            visible = false
        }) {
            Note(stringResource(R.string.sh_recovery_note))
            if (restoring) {
                CentsTextField(token, { token = it }, stringResource(R.string.sh_code), multiline = true)
                CentsButton(stringResource(title), {
                    vm.perform({
                        token = ""
                        visible = false
                        open(it)
                    }) { recover(token.trim()) }
                }, enabled = token.isNotBlank())
            } else if (token.isEmpty()) {
                CentsButton(stringResource(title), {
                    vm.perform({ token = it }) { recoveryCode() }
                })
            } else {
                SelectionContainer { Note(token) }
            }
        }
    }
}

@Composable
private fun MemberEditor(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
) {
    var member by remember { mutableStateOf("") }
    CentsTextField(member, { member = it }, stringResource(R.string.sh_member_name))
    CentsChip(stringResource(R.string.sh_add_member), {
        val name = member.trim()
        if (name.isNotBlank()) {
            vm.change(space) { it.copy(members = it.members + (newId() to name)) }
            member = ""
        }
    })
    Choices {
        book.people().filterKeys { it !in space.members }.forEach { (id, name) ->
            CentsChip(name, { vm.change(space) { it.copy(members = it.members + (id to name)) } })
        }
    }
}
