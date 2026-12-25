package io.github.anderescaray.cents.shared

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.ButtonStyle
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsSwitch
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.notifications.notificationsAllowed
import io.github.anderescaray.cents.ui.theme.CentsDimens

/** What the space is, who is in it, how this phone shows it, and the ways out of it. */
@Composable
internal fun SpaceSettings(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
    close: () -> Unit,
    back: () -> Unit,
) {
    var ending by rememberSaveable { mutableStateOf<Ending?>(null) }
    OnboardingSheet(stringResource(R.string.sh_manage), close) {
        Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingXl)) {
            if (space.admin && !space.direct) Identity(space, vm)
            People(space, book, vm)
            if (!space.direct) OnThisPhone(space, vm)
            Organise(space, book, vm, close)
            if (space.linked) Alerts(space, vm)
            Endings(space, vm) { ending = it }
        }
    }
    ending?.let { how -> EndingSheet(space, book, how, vm, { ending = null }, back) }
}

@Composable
private fun Identity(
    space: Space,
    vm: SharedViewModel,
) {
    var name by rememberSaveable(space.name) { mutableStateOf(space.name) }
    val busy by vm.busy.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingM)) {
        NameAndIcon(space.id, name, { name = it }, space.icon, { icon -> vm.change(space) { it.copy(icon = icon) } })
        if (name.isNotBlank() && name.trim() != space.name) {
            CentsButton(stringResource(R.string.sh_save), {
                vm.perform {
                    update(space.id) { it.copy(name = name.trim()) }
                    space.id
                }
            }, Modifier.screenMargin(), enabled = !busy, style = ButtonStyle.TINTED)
        }
    }
}

@Composable
private fun People(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
) {
    var members by rememberSaveable { mutableStateOf(false) }
    var inviting by rememberSaveable { mutableStateOf(false) }
    val invites = vm.configured && !space.local.lost && !space.direct
    SheetSection(stringResource(R.string.sh_members)) {
        OpenRow(
            space.listed(book.selfId).joinToString { it.second },
            last = !invites && space.members.size < 2,
        ) { members = true }
        if (invites) InviteRow(last = space.members.size < 2) { inviting = true }
        if (!space.direct && space.members.size > 1) AgainRow(space, book, vm)
    }
    if (!space.direct) {
        if (!vm.configured) Explanation(stringResource(R.string.sh_createflow_local))
        if (space.local.lost) Explanation(stringResource(R.string.sh_sync_lost))
    }
    if (members) MembersSheet(space, book, vm) { members = false }
    if (inviting) InviteSheet(space, vm) { inviting = false }
}

/** Two places it can be kept at hand, which have nothing to do with each other or with anybody else. */
@Composable
private fun OnThisPhone(
    space: Space,
    vm: SharedViewModel,
) {
    SheetSection(stringResource(R.string.sh_createflow_here)) {
        SwitchRow(
            stringResource(R.string.sh_createflow_favorite),
            space.local.favorite,
            stringResource(R.string.sh_createflow_favorite_note),
        ) { on -> vm.change(space) { it.local { copy(favorite = on) } } }
        SwitchRow(
            stringResource(R.string.sh_createflow_home),
            space.local.pinned,
            stringResource(R.string.sh_createflow_home_note),
            showSeparator = false,
        ) { on -> vm.change(space) { it.local { copy(pinned = on) } } }
    }
}

@Composable
private fun Organise(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    var categories by rememberSaveable { mutableStateOf(false) }
    var recovery by rememberSaveable { mutableStateOf(false) }
    val export = rememberSpaceExport(space, vm)
    SheetSection(stringResource(R.string.sh_createflow_organise)) {
        OpenRow(stringResource(R.string.categories_title)) { categories = true }
        if (space.admin && !space.isHouse && !space.direct) {
            CentsListRow(
                stringResource(R.string.sh_add_account),
                subtitle = stringResource(R.string.sh_createflow_account_note),
                onClick = {
                    vm.perform({ close() }) {
                        update(space.id) { it.copy(isHouse = true) }
                        space.id
                    }
                },
            )
        }
        if (space.linked) OpenRow(stringResource(R.string.sh_recovery)) { recovery = true }
        OpenRow(stringResource(R.string.sh_export), last = true, onClick = export)
    }
    if (categories) SpaceCategories(space, vm) { categories = false }
    if (recovery) RecoverySheet(vm, book) { recovery = false }
}

@Composable
private fun Endings(
    space: Space,
    vm: SharedViewModel,
    choose: (Ending) -> Unit,
) {
    SheetSection(stringResource(R.string.sh_createflow_end)) {
        if (space.archived) {
            CentsListRow(
                stringResource(R.string.sh_createflow_unarchive),
                subtitle = stringResource(R.string.sh_createflow_unarchive_note),
                showSeparator = space.linked || space.admin,
                onClick = { vm.change(space) { it.local { copy(archived = false) } } },
            )
        } else {
            OpenRow(
                stringResource(R.string.sh_createflow_archive),
                stringResource(R.string.sh_createflow_archive_note),
                last = !space.linked && !space.admin,
            ) { choose(Ending.ARCHIVE) }
        }
        if (space.linked) {
            OpenRow(
                stringResource(R.string.sh_createflow_leave),
                stringResource(R.string.sh_createflow_leave_note),
                last = !space.admin,
            ) { choose(Ending.LEAVE) }
        }
        if (space.admin) {
            val linked = space.linked
            val note = if (linked) R.string.sh_createflow_delete_note else R.string.sh_createflow_delete_local_note
            OpenRow(stringResource(Ending.DELETE.title(space)), stringResource(note), last = true) {
                choose(Ending.DELETE)
            }
        }
    }
}

/** The whole row is the switch: one target to the thumb, and one phrase with its state to TalkBack. */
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
        modifier =
            Modifier.toggleable(
                value = checked,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Switch,
                onValueChange = onChange,
            ),
        subtitle = subtitle,
        trailing = { CentsSwitch(checked, onChange, Modifier.clearAndSetSemantics {}) },
        showSeparator = showSeparator,
    )
}

@Composable
private fun Alerts(
    space: Space,
    vm: SharedViewModel,
) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(notificationsAllowed(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    SheetSection(stringResource(R.string.sh_alerts)) {
        if (!allowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            CentsListRow(
                stringResource(R.string.rule_reminders_blocked),
                showSeparator = false,
                showChevron = true,
                onClick = {
                    launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                },
            )
        } else {
            SpaceAlert.entries.forEach { alert ->
                SwitchRow(
                    stringResource(alert.label),
                    alert in space.local.alerts,
                    showSeparator = alert != SpaceAlert.entries.last(),
                ) { on ->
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
