package io.github.anderescaray.cents.shared

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsBackButton
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsCard
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsLargeTitleScaffold
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsSegmentedControl
import io.github.anderescaray.cents.ui.components.CentsSheet
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.components.RoundIconButton
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.AmountEntry

@Composable
fun SharedScreen(
    onActivated: () -> Unit,
    modifier: Modifier = Modifier,
    initialCode: String? = null,
) {
    val vm: SharedViewModel = hiltViewModel()
    val data by vm.book.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, vm) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.poll() }
    }
    error?.let { problem ->
        CentsAlert(
            stringResource(R.string.sh_shared),
            stringResource(problem),
            stringResource(R.string.sh_close),
            { vm.error.value = null },
            { vm.error.value = null },
        )
    }
    val book = data ?: return
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var creating by remember(initialCode) { mutableStateOf(initialCode != null) }
    val space = book.spaces[selected]
    BackHandler(space != null) { selected = null }
    if (space != null) {
        key(space.id) {
            SpaceScreen(space, book, vm, modifier) { selected = null }
        }
    } else {
        SharedHome(book, vm, modifier, { creating = true }, { selected = it })
    }
    if (creating) {
        CreateForm(vm, book, initialCode, { creating = false }) {
            creating = false
            selected = it
            if (book.spaces.isEmpty()) onActivated()
        }
    }
}

@Composable
private fun SharedHome(
    book: SharedBook,
    vm: SharedViewModel,
    modifier: Modifier,
    create: () -> Unit,
    open: (String) -> Unit,
) {
    var page by rememberSaveable { mutableStateOf(0) }
    var archived by rememberSaveable { mutableStateOf(false) }
    val pending by vm.pending.collectAsStateWithLifecycle()
    CentsLargeTitleScaffold(
        title = stringResource(R.string.sh_shared),
        modifier = modifier,
        bottomPadding = 96.dp,
        trailing = { RoundIconButton(R.drawable.ic_plus, stringResource(R.string.sh_create), create) },
    ) {
        item("chooser") {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Options(listOf(R.string.sh_spaces, R.string.sh_people), page) { page = it }
            }
        }
        if (page == 1) {
            item("contacts") { Contacts(book, vm, open) }
        } else {
            val spaces = book.spaces.values.filterNot { it.direct }
            if (spaces.isEmpty()) {
                item("start") {
                    CentsCard(Modifier.padding(horizontal = 16.dp)) {
                        Note(stringResource(R.string.sh_start))
                        CentsButton(stringResource(R.string.sh_create), create, Modifier.padding(top = 16.dp))
                    }
                }
            }
            spaces.filter { it.archived == archived }.forEach { space ->
                item(space.id) {
                    CentsCard(Modifier.padding(horizontal = 16.dp), onClick = { open(space.id) }) {
                        Heading(space.name)
                        Note(space.members.values.joinToString())
                        val balance =
                            if (space.isHouse) {
                                stringResource(R.string.sh_joint, euros(space.household.balanceCents))
                            } else {
                                personalBalance(space.balances()[book.selfId] ?: 0L)
                            }
                        Heading(balance)
                        if (space.dirty.isNotEmpty() || space.id in pending) Note(stringResource(R.string.sh_pending))
                    }
                }
            }
            if (spaces.any { it.archived }) {
                item("archives") {
                    CentsChip(
                        stringResource(if (archived) R.string.sh_active else R.string.sh_archived),
                        { archived = !archived },
                        Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun personalBalance(cents: Long) =
    when {
        cents == 0L -> stringResource(R.string.sh_square)
        cents > 0L -> stringResource(R.string.sh_owed, euros(cents))
        else -> stringResource(R.string.sh_owe, euros(-cents))
    }

@Composable
private fun CreateForm(
    vm: SharedViewModel,
    book: SharedBook,
    initialCode: String?,
    close: () -> Unit,
    open: (String) -> Unit,
) {
    var mode by remember { mutableStateOf(if (initialCode == null) 0 else 1) }
    var type by remember { mutableStateOf(0) }
    var name by remember { mutableStateOf("") }
    var code by remember { mutableStateOf(initialCode.orEmpty()) }
    var self by remember {
        mutableStateOf(
            book.spaces.values
                .firstNotNullOfOrNull { it.members[book.selfId] }
                .orEmpty(),
        )
    }
    val busy by vm.busy.collectAsStateWithLifecycle()
    Form(R.string.sh_shared, close) {
        Options(listOf(R.string.sh_create, R.string.sh_join), mode) { mode = it }
        CentsTextField(self, { self = it }, stringResource(R.string.sh_your_name))
        if (mode == 0) {
            CentsTextField(name, { name = it }, stringResource(R.string.sh_space_name))
            Options(listOf(R.string.sh_trip, R.string.sh_house), type) { type = it }
            Note(stringResource(if (type == 0) R.string.sh_trip_info else R.string.sh_house_info))
            CentsButton(stringResource(R.string.sh_create), {
                val space = Space(newId(), name.trim(), mapOf(book.selfId to self.trim()), isHouse = type == 1)
                vm.perform(open) {
                    add(space)
                    space.id
                }
            }, enabled = !busy && self.isNotBlank() && name.isNotBlank())
        } else if (vm.configured) {
            CentsTextField(code, { code = it }, stringResource(R.string.sh_code))
            ScanInvite { code = it }
            CentsButton(stringResource(R.string.sh_join), {
                vm.perform(open) { join(code, self.trim()) }
            }, enabled = !busy && self.isNotBlank() && code.isNotBlank())
        } else {
            Note(stringResource(R.string.sh_local))
        }
    }
}
