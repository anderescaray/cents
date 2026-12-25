package io.github.anderescaray.cents.shared

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.ButtonStyle
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsCard
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsLargeTitleScaffold
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.ReorderState
import io.github.anderescaray.cents.ui.components.RoundIconButton
import io.github.anderescaray.cents.ui.components.SettingsButton
import io.github.anderescaray.cents.ui.components.UndoBanner
import io.github.anderescaray.cents.ui.components.reorderHandle
import io.github.anderescaray.cents.ui.components.reorderableRow
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme

@Composable
internal fun SharedScreen(
    onActivated: () -> Unit,
    onOpenSettings: () -> Unit,
    request: SharedRequest? = null,
    onRequestRead: () -> Unit = {},
) {
    val vm: SharedViewModel = hiltViewModel()
    val data by vm.book.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, vm) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.poll() }
    }
    SharedProblem(vm)
    val book = data ?: return
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var creating by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(request) {
        request?.space?.let { selected = it }
        request?.code?.let { creating = it }
        if (request != null) onRequestRead()
    }
    val space = book.spaces[selected]
    BackHandler(space != null) { selected = null }
    Box {
        if (space != null) {
            key(space.id) { SpaceScreen(space, book, vm) { selected = null } }
        } else {
            SharedHome(book, vm, onOpenSettings, { creating = "" }) { selected = it }
        }
        val erased by vm.erased.collectAsStateWithLifecycle()
        if (erased != null) {
            UndoBanner(
                stringResource(R.string.sh_removed),
                vm::undo,
                Modifier.align(Alignment.BottomCenter).padding(CentsDimens.screenMargin),
            )
        }
    }
    creating?.let { code ->
        CreateForm(vm, book, code, { creating = null }) {
            creating = null
            selected = it
            if (book.spaces.isEmpty()) onActivated()
        }
    }
}

@Composable
internal fun SharedProblem(vm: SharedViewModel) {
    val error by vm.error.collectAsStateWithLifecycle()
    error?.let { problem ->
        CentsAlert(
            stringResource(R.string.sh_shared),
            stringResource(problem),
            stringResource(R.string.sh_close),
            { vm.error.value = null },
            { vm.error.value = null },
        )
    }
}

@Composable
private fun SharedHome(
    book: SharedBook,
    vm: SharedViewModel,
    settings: () -> Unit,
    create: () -> Unit,
    open: (String) -> Unit,
) {
    var page by rememberSaveable { mutableStateOf(0) }
    var archived by rememberSaveable { mutableStateOf(false) }
    var ordering by remember { mutableStateOf(false) }
    var addingPerson by rememberSaveable { mutableStateOf(false) }
    val unreachable by vm.unreachable.collectAsStateWithLifecycle()
    val spaces = book.ordered.filterNot { it.direct }
    CentsLargeTitleScaffold(
        title = stringResource(R.string.sh_shared),
        bottomPadding = CentsDimens.sectionSpacing,
        trailing = {
            RoundIconButton(R.drawable.ic_plus, stringResource(R.string.sh_create), create)
            SettingsButton(onClick = settings)
        },
    ) {
        item("chooser") {
            Column(Modifier.padding(horizontal = CentsDimens.screenMargin)) {
                Options(listOf(R.string.sh_spaces, R.string.sh_people), page) { page = it }
            }
        }
        if (page == 1) {
            item("contacts") { Contacts(book, vm, addingPerson, { addingPerson = it }, open) }
        } else {
            spaceCards(
                spaces.filter { it.archived == archived },
                book,
                unreachable,
                create.takeIf { spaces.isEmpty() },
                open,
            )
            item("more") {
                Row(
                    Modifier.padding(horizontal = CentsDimens.screenMargin),
                    horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingS),
                ) {
                    if (spaces.any { it.archived }) {
                        val label = if (archived) R.string.sh_active else R.string.sh_archived
                        CentsChip(stringResource(label), { archived = !archived })
                    }
                    if (spaces.size > 1) CentsChip(stringResource(R.string.sh_order), { ordering = true })
                    if (spaces.any { it.linked }) RecoveryChip(vm, book)
                }
            }
        }
    }
    if (ordering) OrderSheet(spaces, vm) { ordering = false }
}

private fun LazyListScope.spaceCards(
    spaces: List<Space>,
    book: SharedBook,
    unreachable: Set<String>,
    start: (() -> Unit)?,
    open: (String) -> Unit,
) {
    if (start != null) {
        item("start") {
            CentsCard(Modifier.padding(horizontal = CentsDimens.screenMargin)) {
                Heading(stringResource(R.string.sh_start_title))
                Note(stringResource(R.string.sh_start), Modifier.padding(vertical = CentsDimens.spacingM))
                CentsButton(stringResource(R.string.sh_create), start)
            }
        }
    }
    spaces.forEach { space ->
        item(space.id) {
            SpaceCard(space, book.selfId, space.id in unreachable) { open(space.id) }
        }
    }
}

/** One space: what it is, who is in it, and the one number that matters there. */
@Composable
internal fun SpaceCard(
    space: Space,
    self: String,
    unreachable: Boolean,
    open: () -> Unit,
) {
    val owed = remember(space) { space.balances()[self] ?: 0L }
    val joint = space.household.accounts.isNotEmpty()
    CentsCard(Modifier.padding(horizontal = CentsDimens.screenMargin), onClick = open) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingM),
        ) {
            space.Mark()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingXs)) {
                Heading(space.name.ifBlank { stringResource(R.string.sh_loading) })
                Avatars(space.members)
            }
            SyncMark(space, unreachable)
        }
        if (joint) {
            Text(
                displayEuros(space.household.balanceCents),
                Modifier.padding(top = CentsDimens.spacingM),
                style = CentsTheme.typography.title2,
                color = CentsTheme.colors.label,
            )
        }
        if (!joint || owed != 0L) {
            Text(
                balanceLabel(owed),
                Modifier.padding(top = CentsDimens.spacingS),
                style = if (joint) CentsTheme.typography.footnote else CentsTheme.typography.headline,
                color = balanceColor(owed),
            )
        }
    }
}

@Composable
private fun OrderSheet(
    spaces: List<Space>,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    val state = remember { ReorderState() }
    Form(stringResource(R.string.sh_order), close) {
        spaces.forEachIndexed { index, space ->
            key(space.id) {
                CentsListRow(
                    title = space.name,
                    modifier = Modifier.reorderableRow(state, index, spaces.size),
                    leading = { space.Mark() },
                    trailing = {
                        RoundIconButton(
                            R.drawable.ic_reorder_handle,
                            stringResource(R.string.sh_order),
                            {},
                            Modifier.reorderHandle(state, index, spaces.size) { from, to ->
                                val ids = spaces.map { it.id }.toMutableList().apply { add(to, removeAt(from)) }
                                vm.perform { configure { it.copy(order = ids) }.let { "" } }
                            },
                        )
                    },
                )
            }
        }
        CentsButton(stringResource(R.string.sh_close), close, style = ButtonStyle.TINTED)
    }
}
