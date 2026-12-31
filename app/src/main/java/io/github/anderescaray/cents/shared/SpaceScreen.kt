package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.family.FamilyPanel
import io.github.anderescaray.cents.household.HouseholdPanel
import io.github.anderescaray.cents.household.ReportRows
import io.github.anderescaray.cents.ui.LocalSharingNavigation
import io.github.anderescaray.cents.ui.components.ButtonStyle
import io.github.anderescaray.cents.ui.components.CentsBackButton
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsLargeTitleScaffold
import io.github.anderescaray.cents.ui.components.RoundIconButton
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.theme.CentsDimens
import java.time.LocalDate
import java.time.YearMonth

/** The local way to add an expense, only where the capsule has none. */
internal const val SPACE_ADD_TAG = "spaceAddExpense"

/** One space: what is pending in it, and its pages. */
@Composable
internal fun SpaceScreen(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
    place: SpacePlace = rememberSpacePlace(space.id),
    back: () -> Unit,
) {
    val page = place.page(space)
    var settings by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var filtering by rememberSaveable { mutableStateOf(false) }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    val unreachable by vm.unreachable.collectAsStateWithLifecycle()
    val fade = rememberPageAlpha(page)
    val lines = remember(space, place.filter, book.selfId) { space.lines(place.filter, book.selfId) }
    val local = !LocalSharingNavigation.current.available
    CentsLargeTitleScaffold(
        title = space.name.ifBlank { stringResource(R.string.sh_loading) },
        listState = place.list,
        bottomPadding = CentsDimens.sectionSpacing,
        leading = { CentsBackButton(stringResource(R.string.sh_shared), back) },
        trailing = {
            RoundIconButton(R.drawable.ic_gear, stringResource(R.string.sh_manage), { settings = true })
        },
    ) {
        item("header") { SpaceHeader(space, book, vm, space.id in unreachable, place) }
        item("pages") { PageSelector(space, page) { place.turn(space, it) } }
        val faded = Modifier.graphicsLayer { alpha = fade.value }
        when (page) {
            SpacePage.ACCOUNT -> {
                item("household") {
                    Column(faded) {
                        HouseholdPanel(space, book.selfId, vm, place.account) { place.account = it }
                    }
                }
                if (space.linked &&
                    space.joint
                ) {
                    item("family") { Column(faded) { FamilyPanel(space, book.selfId, vm) } }
                }
            }

            SpacePage.EXPENSES -> {
                val tools = ExpenseTools(local, { adding = true }, { filtering = true }) { opened = it.id }
                expenses(space, book, vm, place, lines, tools, faded)
            }

            SpacePage.BALANCES -> {
                item("balances") { Column(faded) { Balances(space, book, vm) } }
            }

            SpacePage.REPORTS -> {
                item("report") {
                    Column(faded, verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingM)) {
                        Reports(space, book, vm, place)
                    }
                }
            }
        }
    }
    NamesakeQuestions(space, book, vm, shown = !settings && !adding)
    if (settings) SpaceSettings(space, book, vm, { settings = false }, back)
    if (filtering) FilterSheet(space, place.filter, { place.filter = it }) { filtering = false }
    if (adding) NewExpense(space, book, vm, { place.turn(space, SpacePage.ACCOUNT) }) { adding = false }
    opened?.let { id ->
        val record = space.expenses[id]
        if (record == null) opened = null else RecordDetailSheet(space, record, book, vm) { opened = null }
    }
}

@Composable
private fun Reports(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
    place: SpacePlace,
) {
    val account = place.selected(space)
    if (account != null) {
        Column(Modifier.screenMargin()) {
            Options(listOf(R.string.sh_account, R.string.sh_detail_page_split), if (place.jointReport) 0 else 1) {
                place.jointReport = it == 0
            }
        }
        if (place.jointReport) {
            ReportRows(space, YearMonth.now(), account)
            return
        }
    }
    SpaceReport(space, book.selfId, vm, openExpenses = {
        place.filter = it
        place.turn(space, SpacePage.EXPENSES)
    })
}

/** The form for one more expense in [space]. It closes once it is written, and not before. */
@Composable
internal fun NewExpense(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
    /** It came out of a joint account, whose page is where it is listed. */
    onJoint: () -> Unit,
    fund: String? = null,
    close: () -> Unit,
) = ExpenseForm(space, book.selfId, vm, close, fund = fund) { draft ->
    vm.save(space, draft) {
        if (draft.joint != null) onJoint()
        close()
    }
}

/** What the page of expenses can open. */
private class ExpenseTools(
    val local: Boolean,
    val add: () -> Unit,
    val filter: () -> Unit,
    val open: (SharedExpense) -> Unit,
)

@Composable
private fun SpaceHeader(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
    unreachable: Boolean,
    place: SpacePlace,
) {
    val pending = book.totals.inSpace(space.id)
    val account = place.page(space) == SpacePage.ACCOUNT
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingM)) {
        SpacePeople(space, book, vm, unreachable)
        // Nothing has happened yet, and saying it is all settled would suggest otherwise.
        if (!account && space.expenses.isNotEmpty()) {
            PendingSummary(pending, Modifier.screenMargin()) { place.turn(space, SpacePage.BALANCES) }
            SpaceSoFar(space, book.selfId)
        }
    }
}

@Suppress("LongParameterList")
private fun LazyListScope.expenses(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
    place: SpacePlace,
    lines: List<RecordLine>,
    tools: ExpenseTools,
    modifier: Modifier,
) {
    val recurring = space.recurring() > 0
    val tag = Modifier.testTag(SPACE_ADD_TAG)
    if (space.expenses.isEmpty()) {
        item("empty") { Column(modifier) { EmptySpace(space, book, vm, tag, tools.add) } }
        if (recurring) item("rules") { Column(modifier) { RecurringRow(space, vm) } }
        return
    }
    if (tools.local) {
        item("add") {
            CentsButton(
                stringResource(R.string.sh_expense),
                tools.add,
                modifier.screenMargin().then(tag),
                style = ButtonStyle.TINTED,
            )
        }
    }
    if (recurring) item("rules") { Column(modifier) { RecurringRow(space, vm) } }
    item("search") {
        Column(modifier) { SearchAndFilter(place.filter, { place.filter = it }, tools.filter) }
    }
    if (place.filter.active) {
        item("filtered") {
            Column(modifier) { Filtered(lines) { place.filter = ExpenseFilter() } }
        }
    }
    recordLines(lines, space, LocalDate.now(), modifier, tools.open)
}
