package io.github.anderescaray.cents.shared

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsActionRow
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.CentsSwitch
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.notifications.notificationsAllowed

private enum class Ending { ARCHIVE, LEAVE, DELETE }

@Composable
internal fun SpaceSettings(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
    close: () -> Unit,
    back: () -> Unit,
) {
    var ending by remember { mutableStateOf<Ending?>(null) }
    val export = rememberSpaceExport(space, vm)
    Form(stringResource(R.string.sh_manage), close) {
        if (space.admin && !space.direct) Identity(space, vm)
        Members(space, book, vm)
        if (!space.direct) {
            when {
                !vm.configured -> Note(stringResource(R.string.sh_local))
                space.local.lost -> Note(stringResource(R.string.sh_sync_lost))
                space.admin -> Invitation(space, vm)
            }
        }
        Extras(space, vm, export, close)
        if (space.linked) Alerts(space, vm)
        Endings(space, vm) { ending = it }
    }
    ending?.let { how -> EndingAlert(space, how, vm, { ending = null }, back) }
}

@Composable
private fun Extras(
    space: Space,
    vm: SharedViewModel,
    export: () -> Unit,
    close: () -> Unit,
) {
    var categories by remember { mutableStateOf(false) }
    if (categories) SpaceCategories(space, vm) { categories = false }
    CentsListSection {
        CentsListRow(stringResource(R.string.categories_title), showChevron = true, onClick = { categories = true })
        if (!space.direct) {
            SwitchRow(stringResource(R.string.sh_pin), space.local.pinned) { on ->
                vm.change(space) { it.local { copy(pinned = on) } }
            }
            if (space.admin && !space.isHouse) {
                CentsListRow(stringResource(R.string.sh_add_account), showChevron = true, onClick = {
                    vm.change(space) { it.copy(isHouse = true) }
                    close()
                })
            }
        }
        CentsListRow(stringResource(R.string.sh_export), showChevron = true, showSeparator = false, onClick = export)
    }
}

@Composable
private fun Endings(
    space: Space,
    vm: SharedViewModel,
    choose: (Ending) -> Unit,
) {
    val archive = if (space.archived) R.string.sh_unarchive else R.string.sh_archive
    CentsListSection {
        CentsListRow(
            stringResource(archive),
            showSeparator = space.linked || space.admin,
            onClick = {
                if (space.archived) vm.archive(space, false) else choose(Ending.ARCHIVE)
            },
        )
        if (space.linked) {
            CentsListRow(stringResource(R.string.sh_leave), showSeparator = space.admin, onClick = {
                choose(Ending.LEAVE)
            })
        }
        if (space.admin) {
            CentsActionRow(
                label = stringResource(R.string.sh_delete),
                onClick = { choose(Ending.DELETE) },
                modifier = Modifier.minimumInteractiveComponentSize(),
                destructive = true,
            )
        }
    }
}

private fun SharedViewModel.archive(
    space: Space,
    archived: Boolean,
) = change(space) { it.local { copy(archived = archived) } }

/** Says what is still owed before anything is put away or left behind. */
@Composable
private fun EndingAlert(
    space: Space,
    how: Ending,
    vm: SharedViewModel,
    close: () -> Unit,
    back: () -> Unit,
) {
    val label =
        stringResource(
            when (how) {
                Ending.ARCHIVE -> R.string.sh_archive
                Ending.LEAVE -> R.string.sh_leave
                Ending.DELETE -> R.string.sh_delete
            },
        )
    val warning =
        stringResource(
            when (how) {
                Ending.ARCHIVE -> R.string.sh_confirm_archive
                Ending.LEAVE -> R.string.sh_confirm_leave
                Ending.DELETE -> R.string.sh_confirm_delete
            },
        )
    val owed = space.payments().map { "${space.direction(it)}: ${displayEuros(it.cents)}" }
    val pending = if (owed.isEmpty()) emptyList() else listOf(stringResource(R.string.sh_outstanding)) + owed
    CentsAlert(
        title = label,
        message = (listOf(warning) + pending).joinToString("\n"),
        confirmLabel = label,
        onConfirm = {
            close()
            if (how == Ending.ARCHIVE) {
                vm.archive(space, true)
                back()
            } else {
                vm.perform({ back() }) {
                    remove(space, destroy = how == Ending.DELETE)
                    vm.family.forget(space.id)
                    space.id
                }
            }
        },
        onDismiss = close,
        dismissLabel = stringResource(R.string.sh_close),
        destructive = how != Ending.ARCHIVE,
    )
}

@Composable
internal fun SwitchRow(
    title: String,
    checked: Boolean,
    subtitle: String? = null,
    showSeparator: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    CentsListRow(
        title,
        subtitle = subtitle,
        trailing = { CentsSwitch(checked, onChange) },
        showSeparator = showSeparator,
    )
}

@Composable
private fun Identity(
    space: Space,
    vm: SharedViewModel,
) {
    var name by remember { mutableStateOf(space.name) }
    CentsTextField(name, { name = it }, stringResource(R.string.sh_space_name))
    Choices {
        IconChip(space.icon) { icon -> vm.change(space) { it.copy(icon = icon) } }
        if (name.isNotBlank() && name.trim() != space.name) {
            CentsChip(
                stringResource(R.string.sh_save),
                { vm.change(space) { it.copy(name = name.trim()) } },
                selected = true,
            )
        }
    }
}

@Composable
private fun Alerts(
    space: Space,
    vm: SharedViewModel,
) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(notificationsAllowed(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    CentsListSection(header = stringResource(R.string.sh_alerts)) {
        if (!allowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            CentsListRow(
                stringResource(
                    R.string.rule_reminders_blocked,
                ),
                showSeparator = false,
                showChevron = true,
                onClick = {
                    launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                },
            )
        } else {
            SpaceAlert.entries.forEach { alert ->
                SwitchRow(stringResource(alert.label), alert in space.local.alerts) { on ->
                    vm.change(space) { it.local { copy(alerts = if (on) alerts + alert else alerts - alert) } }
                }
            }
        }
    }
}

private val SpaceAlert.label: Int get() =
    when (this) {
        SpaceAlert.EXPENSE -> R.string.sh_alert_expense
        SpaceAlert.PAYMENT -> R.string.sh_alert_payment
        SpaceAlert.MEMBER -> R.string.sh_alert_member
    }

@Composable
private fun Invitation(
    space: Space,
    vm: SharedViewModel,
) {
    var code by remember { mutableStateOf("") }
    val busy by vm.busy.collectAsStateWithLifecycle()
    val context = LocalContext.current
    if (code.isBlank()) {
        CentsButton(
            stringResource(R.string.sh_invite),
            { vm.perform({ code = it }) { invite(space.id) } },
            enabled = !busy,
        )
        return
    }
    Note(stringResource(R.string.sh_access))
    InviteQr(inviteLink(code))
    SelectionContainer { Note(code) }
    CentsButton(stringResource(R.string.sh_send), {
        val text = context.getString(R.string.sh_invite_text, space.name, inviteLink(code), code)
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(intent, null))
    })
    CentsChip(stringResource(R.string.sh_revoke), {
        vm.perform({ code = "" }) {
            revoke(space.id)
            space.id
        }
    })
}
