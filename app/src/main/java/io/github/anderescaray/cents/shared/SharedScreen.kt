package io.github.anderescaray.cents.shared

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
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
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.household.OpeningForm
import io.github.anderescaray.cents.ui.LocalSharingNavigation
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsLargeTitleScaffold
import io.github.anderescaray.cents.ui.components.SettingsButton
import io.github.anderescaray.cents.ui.components.UndoBanner
import io.github.anderescaray.cents.ui.theme.CentsDimens
import java.time.LocalDate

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
    SharedContent(data, vm, onActivated, onOpenSettings, request, onRequestRead)
}

/** Shared over a [book] already read. Without one it is a title: no zeros that nobody has added up. */
@Composable
internal fun SharedContent(
    book: SharedBook?,
    vm: SharedViewModel,
    onActivated: () -> Unit,
    onOpenSettings: () -> Unit,
    request: SharedRequest? = null,
    onRequestRead: () -> Unit = {},
) {
    SharedProblem(vm)
    if (book == null) {
        CentsLargeTitleScaffold(
            title = stringResource(R.string.sh_shared),
            trailing = { SettingsButton(onClick = onOpenSettings) },
        ) {}
        return
    }
    val at = rememberSharedPlace()
    // A space that is not here, or not here yet, leaves the list on screen.
    val space = book.spaces[at.space]
    val place = rememberSpacePlace(at.space.orEmpty())
    LaunchedEffect(request) {
        request?.space?.let { at.space = it }
        request?.code?.let(at::create)
        if (request?.add == true) at.adding = true
        if (request != null) onRequestRead()
    }
    BackHandler(space != null) { at.space = null }
    Box {
        if (space != null) {
            key(space.id) { SpaceScreen(space, book, vm, place) { at.space = null } }
        } else {
            SharedHome(book, vm, at, onOpenSettings)
        }
        SharedUndo(vm, Modifier.align(Alignment.BottomCenter))
    }
    if (at.creating) {
        CreateForm(vm, book, at.code, { at.creating = false }, {
            at.creating = false
            at.space = it
            if (book.spaces.values.none { space -> !space.direct }) onActivated()
        }, joining = at.joining)
    }
    Adding(book, space, at, vm, place) { space?.let { place.turn(it, SpacePage.ACCOUNT) } }
}

/** Where the owner is in Shared and what is open over it. Outlives the list and each space. */
@Stable
internal class SharedPlace(
    space: MutableState<String?>,
    people: MutableState<Boolean>,
    adding: MutableState<Boolean>,
    creating: MutableState<Boolean>,
    expenseIn: MutableState<String?>,
    debt: MutableState<Boolean>,
    joint: MutableState<String?>,
    joining: MutableState<Boolean>,
    /** Whose sheet is open among the people. */
    val person: MutableState<String?>,
    val list: LazyListState,
) {
    var space by space
    var people by people
    var adding by adding
    var creating by creating

    /** The space an expense is being typed for. */
    var expenseIn by expenseIn
    var debt by debt

    /** What is being written on the joint account of the space on screen. */
    var joint by joint

    /** Creating starts at the code of an invitation. */
    var joining by joining
        private set

    /** An invitation is a secret, so it is never written down with the rest of the screen's state. */
    var code by mutableStateOf("")
        private set

    fun create(code: String = "") {
        this.code = code
        joining = false
        creating = true
    }

    fun join() {
        create()
        joining = true
    }

    fun show(someone: String) {
        people = true
        person.value = someone
    }
}

@Composable
private fun rememberSharedPlace(): SharedPlace {
    val space = rememberSaveable { mutableStateOf<String?>(null) }
    val people = rememberSaveable { mutableStateOf(false) }
    val adding = rememberSaveable { mutableStateOf(false) }
    val creating = rememberSaveable { mutableStateOf(false) }
    val expenseIn = rememberSaveable { mutableStateOf<String?>(null) }
    val debt = rememberSaveable { mutableStateOf(false) }
    val joint = rememberSaveable { mutableStateOf<String?>(null) }
    val joining = rememberSaveable { mutableStateOf(false) }
    val person = rememberSaveable { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    return remember { SharedPlace(space, people, adding, creating, expenseIn, debt, joint, joining, person, list) }
}

/** The capsule's add button, asked while Shared is on screen, and the form it ends in. */
@Composable
private fun Adding(
    book: SharedBook,
    space: Space?,
    at: SharedPlace,
    vm: SharedViewModel,
    place: SpacePlace,
    /** Something was written on a joint account of the space on screen. */
    onJoint: () -> Unit,
) {
    val nav = LocalSharingNavigation.current
    if (at.adding) {
        val actions =
            remember(nav) {
                object : AddActions {
                    override fun expense(space: Space) = leaving { at.expenseIn = space.id }

                    override fun joint(kind: HouseKind) = leaving { at.joint = kind.name }

                    override fun join() = leaving(at::join)

                    override fun createSpace() = leaving { at.create() }

                    override fun debt() = leaving { at.debt = true }

                    override fun movement() = leaving(nav.newMovement)

                    private fun leaving(next: () -> Unit) {
                        at.adding = false
                        next()
                    }
                }
            }
        val spaces = remember(book) { book.spaceList().active }
        AddSheet(space, at.people, spaces, vm.configured, actions) { at.adding = false }
    }
    book.spaces[at.expenseIn]?.let {
        val fund =
            if (space == null) {
                it.household.accounts
                    .firstOrNull()
                    ?.id
            } else {
                place.fund(it)
            }
        NewExpense(it, book, vm, onJoint, fund) { at.expenseIn = null }
    }
    val joint = at.joint?.let(HouseKind::valueOf)
    if (joint == HouseKind.OPEN && space != null) {
        OpeningForm(LocalDate.now(), { at.joint = null }) { opened ->
            vm.change(space) { it.save(opened) }
            onJoint()
        }
    } else if (joint != null && space != null && space.household.accounts.isNotEmpty()) {
        JointEntry(space, book.selfId, joint, vm, account = place.selected(space)?.id) { at.joint = null }
    }
    if (at.debt) DebtForSomeone(book, vm) { at.debt = false }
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

/** What was just deleted or paid, while it can still be taken back. */
@Composable
internal fun SharedUndo(
    vm: SharedViewModel,
    modifier: Modifier = Modifier,
) {
    val erased by vm.erased.collectAsStateWithLifecycle()
    val recorded by vm.recorded.collectAsStateWithLifecycle()
    if (erased == null && recorded == null) return
    Column(
        modifier.padding(CentsDimens.screenMargin),
        verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingS),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (recorded != null) UndoBanner(stringResource(R.string.sh_overview_paid), vm::undoRecorded)
        if (erased != null) UndoBanner(stringResource(R.string.sh_removed), vm::undo)
    }
}
